package io.github.michaelgomeh.hyprlauncher

import android.Manifest
import android.app.Activity
import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Lets the phone choose this app as its digital assistant, which is what a long press on the side button opens. */
class AssistService : VoiceInteractionService()

class AssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = object : VoiceInteractionSession(this) {
        override fun onPrepareShow(args: Bundle?, flags: Int) { super.onPrepareShow(args, flags); setUiEnabled(false) }
        override fun onShow(args: Bundle?, flags: Int) {
            super.onShow(args, flags)
            val action = Store(this@AssistSessionService).gestures["sb"] ?: "assist"
            startAssistantActivity((if (action == "assist") Intent(this@AssistSessionService, AssistActivity::class.java) else Intent(this@AssistSessionService, HomeActivity::class.java).putExtra("run", action)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            hide()
        }
    }
}

/** The phone's real speech service. As the assistant this app is also named as a recognizer, so it must never pick itself. */
object Speech {
    /** Best first: what the phone used before, then Google's. */
    fun all(c: Context): List<ComponentName> {
        val before = ComponentName.unflattenFromString(Store(c).recognizer)
        return c.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).map { ComponentName(it.serviceInfo.packageName, it.serviceInfo.name) }.filter { it.packageName != c.packageName }
            .sortedBy { when { it == before -> 0; it.packageName == "com.google.android.tts" -> 1; it.packageName == "com.google.android.googlequicksearchbox" -> 2; it.packageName == "com.google.android.as" -> 3; else -> 4 } }
    }
    fun create(c: Context, n: Int = 0): SpeechRecognizer? = all(c).getOrNull(n)?.let { SpeechRecognizer.createSpeechRecognizer(c, it) }
    fun remember(c: Context, store: Store) {
        val now = runCatching { android.provider.Settings.Secure.getString(c.contentResolver, "voice_recognition_service") }.getOrNull().orEmpty()
        if (now.isNotEmpty() && !now.startsWith(c.packageName + "/")) store.recognizer = now
    }
}

/** Android asks an assistant to name a recognizer. This one passes each request on to the phone's own. */
class RecognitionProxy : RecognitionService() {
    private var real: SpeechRecognizer? = null
    override fun onStartListening(i: Intent, cb: Callback) {
        real?.destroy(); val r = Speech.create(this) ?: return cb.error(SpeechRecognizer.ERROR_CLIENT); real = r
        r.setRecognitionListener(object : RecognitionListener {
            private fun go(f: () -> Unit) { runCatching(f) }
            override fun onReadyForSpeech(p: Bundle?) = go { cb.readyForSpeech(p) }; override fun onBeginningOfSpeech() = go { cb.beginningOfSpeech() }; override fun onRmsChanged(v: Float) = go { cb.rmsChanged(v) }
            override fun onBufferReceived(b: ByteArray?) = go { cb.bufferReceived(b) }; override fun onEndOfSpeech() = go { cb.endOfSpeech() }; override fun onError(e: Int) = go { cb.error(e) }
            override fun onResults(b: Bundle?) = go { cb.results(b) }; override fun onPartialResults(b: Bundle?) = go { cb.partialResults(b) }; override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(i)
    }
    override fun onStopListening(cb: Callback) { real?.stopListening() }
    override fun onCancel(cb: Callback) { real?.cancel() }
    override fun onDestroy() { real?.destroy(); real = null; super.onDestroy() }
}

/** Listens, works out which app or action was meant, and opens it. */
class AssistActivity : Activity() {
    private lateinit var store: Store; private lateinit var apps: Apps
    private lateinit var heard: TextView; private lateinit var reply: TextView; private lateinit var mic: ImageView; private lateinit var web: TextView; private lateinit var agree: View; private lateinit var picks: LinearLayout; private var want: String? = null
    private var rec: SpeechRecognizer? = null; private val ui = Handler(Looper.getMainLooper()); private var said = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); store = Store(this); C.load(this, store); apps = Apps(this, store); apps.reload(); window.setDecorFitsSystemWindows(false)
        heard = text("", 18, C.text, true, 3).apply { gravity = Gravity.CENTER; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }; reply = text("", 13, C.muted, lines = 3).apply { gravity = Gravity.CENTER }
        mic = icon(R.drawable.u_mic, "Listen again", 32, C.surface) { listen() }.apply { background = press(C.accent); val p = dp(16); setPadding(p, p, p, p) }
        web = button("Search the web") { runCatching { startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, said)); finish() } }.apply { visibility = View.GONE }
        agree = row(button("Not now") { again = null; if (want == "mic") show("Type what you want", "The microphone is off for this app.") else show("All right", "Say or type something else.") }, button("Agree", C.accent, C.surface) { show("One moment…", ""); requestPermissions(arrayOf(needs.getValue(want ?: "mic")), 1) }).apply { visibility = View.GONE }
        picks = column()
        val type = EditText(this).apply { hint = "Or type it"; setHintTextColor(C.muted); setTextColor(C.text); textSize = 16f; typeface = Fonts.regular(context); background = box(C.deep, C.line); pad(12, 0); isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_GO
            setOnFocusChangeListener { _, on -> if (on) { stop(); show("Type what you want", "Tap the microphone to speak instead.") } }; onEnter { if (text.isNotBlank()) act(listOf(text.toString())) } }
        val tongue = button(LANGS.first { it.first == store.speech }.second) {}
        tongue.setOnClickListener { val next = LANGS[(LANGS.indexOfFirst { it.first == store.speech } + 1) % LANGS.size]; store.speech = next.first; tongue.text = next.second; listen() }
        val card = column(FrameLayout(this).apply { addView(mic, frame(dp(64), dp(64), Gravity.CENTER)); addView(tongue.apply { textSize = 11f; contentDescription = "Listening language" }, frame(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.TOP)) }, heard.top(14), reply.top(6), picks.top(4), web.top(12), agree.top(12), row(type.sized(0, dp(46), 1f), button("Close") { finish() }.sized(WRAP_CONTENT, WRAP_CONTENT)).top(14)).apply { background = box(C.alpha(C.surface, .98f), C.accent); pad(14, 18, 14, 14); isClickable = true }
        val root = FrameLayout(this).apply { addView(card, frame(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(4), 0, dp(4), dp(6)) }); setOnClickListener { finish() }
            setOnApplyWindowInsetsListener { v, i -> v.setPadding(0, 0, 0, maxOf(i.getInsets(WindowInsets.Type.ime()).bottom, i.getInsets(WindowInsets.Type.systemBars()).bottom)); WindowInsets.CONSUMED } }
        setContentView(root); show("One moment…", "")
    }
    private fun show(a: String, b: String) { heard.text = a; reply.text = b; reply.visibility = if (b.isEmpty()) View.GONE else View.VISIBLE; web.visibility = View.GONE; agree.visibility = View.GONE; picks.removeAllViews(); reply.maxLines = 12 }
    override fun onResume() { super.onResume(); if (rec == null) if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen() else if (!asked) { asked = true; explain() } }
    /** Says what the microphone is for before Android asks. Typing works without it. */
    private fun explain(what: String = "mic") { stop(); want = what; show(if (what == "mic") "May the assistant listen?" else "May it read ${WHY.getValue(what).first.lowercase()}?", WHY.getValue(what).second); reply.maxLines = 14; agree.visibility = View.VISIBLE }
    private val needs = mapOf("mic" to Manifest.permission.RECORD_AUDIO, "contacts" to Manifest.permission.READ_CONTACTS, "calendar" to Manifest.permission.READ_CALENDAR)
    private var again: (() -> Unit)? = null
    /** Runs at once when the phone allows it, or after the person has been told why and agreed. */
    private fun with(what: String, run: () -> Unit) { if (checkSelfPermission(needs.getValue(what)) == PackageManager.PERMISSION_GRANTED) run() else { again = run; explain(what) } }
    private var asked = false
    override fun onRequestPermissionsResult(q: Int, p: Array<out String>, g: IntArray) { val next = again; again = null; if (want != "mic" && want != null) { if (g.firstOrNull() == PackageManager.PERMISSION_GRANTED && next != null) next() else show("That needs your permission", "Turn it on under Permissions in this app's info.") } else if (g.firstOrNull() == PackageManager.PERMISSION_GRANTED) listen() else show("Type what you want", "The microphone is off for this app.") }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); listen() }
    override fun onStop() { super.onStop(); stop(); if (!isChangingConfigurations) finish() }
    private fun stop() { rec?.destroy(); rec = null; ui.removeCallbacksAndMessages(null) }

    private fun listen(n: Int = 0) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return explain()
        stop(); val r = Speech.create(this, n) ?: return show("Type what you want", "This phone has no speech service. Install Google's Speech Services from the Play Store."); rec = r
        show("Listening…", HINTS.random())
        r.setRecognitionListener(object : RecognitionListener {
            private fun words(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
            override fun onPartialResults(b: Bundle?) { words(b).firstOrNull()?.let { heard.text = it } }
            override fun onResults(b: Bundle?) { val w = words(b); if (w.isEmpty()) onError(SpeechRecognizer.ERROR_NO_MATCH) else act(w) }
            override fun onError(e: Int) = when (e) {
                // This service can't serve us. Try the next one the phone has.
                SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    if (n + 1 < Speech.all(this@AssistActivity).size) { ui.post { listen(n + 1) }; Unit } else show("Speech isn't available", "Type it instead, or choose another language. (code $e)")
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> show("I didn't catch that", "Tap the microphone to try again.")
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> show("No connection for speech", "Type it, or try again when you're online.")
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> show("The speech service has no microphone", "Allow the microphone for the Google app in Settings.")
                else -> show("Speech stopped", "Tap the microphone to try again. (code $e)")
            }
            override fun onReadyForSpeech(p: Bundle?) {}; override fun onBeginningOfSpeech() {}; override fun onRmsChanged(v: Float) {}; override fun onBufferReceived(b: ByteArray?) {}; override fun onEndOfSpeech() {}; override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5).apply { if (store.speech.isNotEmpty()) putExtra(RecognizerIntent.EXTRA_LANGUAGE, store.speech) })
    }
    /** The first of the recognizer's guesses that means something here wins. */
    fun act(guesses: List<String>) {
        said = guesses.first(); val names = apps.names(); val called = names.flatMap { n -> n.names.map(Commands::clean) }.toSet()
        guesses.firstNotNullOfOrNull { g -> Requests.parse(g) { Commands.clean(it) in called } }?.let { return ask(it, guesses) }
        plain(guesses, names)
    }
    /** An app or one of the launcher's own actions. */
    private fun plain(guesses: List<String>, names: List<Commands.Name> = apps.names(), jobs: Boolean = true) {
        val a = guesses.firstNotNullOfOrNull { Commands.match(it, names, store.count, store.wsNames) { id -> if (jobs) apps.byRole(id)?.key else null } }
        if (a == null) { show("“$said”", "No app or action matches that."); web.visibility = View.VISIBLE; return }
        val app = if (a.startsWith("app:")) apps[a.drop(4)] else null
        show("“$said”", if (app != null) "Opening " + app.label else if (a[0] == 'w') store.wsName(a[1] - '1') else Store.ACTIONS[a] ?: a)
        later { if (app != null) apps.open(app.key) else startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("run", a)); finish() }
    }
    private fun later(run: () -> Unit) { ui.postDelayed({ run() }, store.num("wait").toLong()) }
    private fun ask(q: Ask, guesses: List<String>) {
        when (q) {
            is Ask.Answer -> show(q.value, q.sum)
            is Ask.Day -> with("calendar") {
                Work.run({ Calendars.events(this, q.day, q.day, store.hiddenCalendars).filter { q.day in it.from..it.to } }) { l ->
                    val left = l.filter { !it.over() }.ifEmpty { l }; show(Doing.day(q.day).replaceFirstChar(Char::uppercase), if (left.isEmpty()) "Nothing in your calendar." else "")
                    left.take(6).forEach { e -> picks.addView(choice(e.title, e.span(q.day)) { Calendars.open(this, e); finish() }) }
                }
            }
            is Ask.Call -> if (number(q.who)) open("Call ${q.who}", Doing.dial(q.who)) else find(q.who, guesses) { p, _ -> open("Call ${p.name}", Doing.dial(p.number)) }
            is Ask.Message -> find(q.rest, guesses) { p, words -> open("Message to ${p.name}", Doing.write(p.number, words)) }
            else -> { show("“$said”", Doing.label(q)); later { if (Doing.start(this, q)) finish() else show("“$said”", Doing.sorry(q)) } }
        }
    }
    private fun number(s: String) = s.count(Char::isDigit) >= 3 && s.none(Char::isLetter)
    /** The app opens with everything filled in. Calling or sending is one more tap, so a misheard name does no harm. */
    private fun open(what: String, i: Intent) { show("“$said”", what); later { if (Doing.go(this, i)) finish() else show("“$said”", "No app can do that") } }
    private fun find(rest: String, guesses: List<String>, then: (Person, String) -> Unit) = with("contacts") {
        Work.run({ People.load(this) }) { all ->
            val (hit, words) = Requests.who(rest, all) { it.name }
            when (hit.size) { 0 -> { plain(guesses, jobs = false); if (web.visibility == View.VISIBLE) reply.text = "No contact or app matches that." }; 1 -> then(hit[0], words); else -> { show("Which one?", ""); hit.take(6).forEach { p -> picks.addView(choice(p.name, p.number) { then(p, words) }) } } }
        }
    }
    private fun choice(n: String, sub: String, run: () -> Unit) = column(text(n, 14), text(sub, 11.5f, C.muted).top(2)).apply { background = press(C.container, C.line); pad(12, 9); contentDescription = "$n, $sub"; setOnClickListener { run() }; layoutParams = lin(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) } }
    private companion object { val HINTS = listOf("Say an app or an action", "Try “timer for 10 minutes”", "Try “call” and a name", "Try “what's on my calendar tomorrow”", "Try “wake me at 7”", "Try “add dentist tomorrow at 3”") }
}
