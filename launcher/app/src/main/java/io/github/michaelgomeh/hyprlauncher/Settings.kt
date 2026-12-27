package io.github.michaelgomeh.hyprlauncher

/** One thing the person can change. The settings screens are drawn from this list, so a new setting needs one line here. */
sealed class Setting(val key: String, val name: String, val hint: String?)
class Toggle(key: String, name: String, val default: Boolean, hint: String? = null) : Setting(key, name, hint)
class Range(key: String, name: String, val min: Int, val max: Int, val default: Int, val unit: String = "", val step: Int = 1, /** Added to what is shown: workspaces are counted from 1. */ val plus: Int = 0, hint: String? = null) : Setting(key, name, hint)
class Choice(key: String, name: String, val options: List<Pair<String, String>>, hint: String? = null) : Setting(key, name, hint) { val default get() = options[0].first }
/** Opens another screen. */
class Link(name: String, val panel: String, hint: String? = null) : Setting("", name, hint)

class Section(val name: String, val about: String, val icon: Int, val items: List<Setting>)

const val MAX_WORKSPACES = 9

val LANGS = listOf("" to "Phone language", "en-US" to "English", "he-IL" to "עברית", "ar" to "العربية", "ru-RU" to "Русский", "es-ES" to "Español", "fr-FR" to "Français", "de-DE" to "Deutsch", "pt-BR" to "Português", "it-IT" to "Italiano", "hi-IN" to "हिन्दी")

val SECTIONS = listOf(
    Section("Look", "Theme, colours, corners, font, motion", R.drawable.u_look, listOf(
        Choice("theme", "Theme", THEMES.map { it.id to it.name }),
        Choice("accent", "Accent", listOf("" to "Theme's own", "red" to "Red", "orange" to "Orange", "yellow" to "Yellow", "green" to "Green", "cyan" to "Cyan", "blue" to "Blue", "purple" to "Purple", "magenta" to "Magenta")),
        Range("tileAlpha", "Tile opacity", 0, 100, 90, "%", 5), Range("barAlpha", "Bar opacity", 0, 100, 92, "%", 5), Range("statusAlpha", "Status bar tint", 0, 100, 86, "%", 2),
        Range("radius", "Corner radius", 0, 24, 6), Range("border", "Border width", 0, 4, 1),
        Choice("font", "Font", listOf("mono" to "JetBrains Mono", "system" to "Phone's font", "condensed" to "Condensed", "serif" to "Serif")),
        Range("textScale", "Text size", 80, 140, 100, "%", 5),
        Choice("motion", "Animations", listOf("normal" to "Normal", "fast" to "Fast", "slow" to "Slow", "off" to "Off")),
        Toggle("noStatus", "Hide the status bar", false),
        Link("Wallpaper", "wallpaper"))),
    Section("Home screen", "Grid, workspaces, app names", R.drawable.u_house, listOf(
        Range("cols", "Columns", 3, 8, 6), Range("rows", "Rows", 4, 12, 11), Range("gap", "Gap", 0, 24, 6), Range("margin", "Side margin", 0, 32, 8), Range("icon", "Icon size", 28, 80, 46),
        Toggle("labels", "App names", false), Range("labelSize", "Name size", 8, 16, 11),
        Range("workspaces", "Workspaces", 1, MAX_WORKSPACES, 5, hint = "Taking one away hides its tiles. They come back with it."), Link("Workspace names", "wsname"),
        Range("start", "Home workspace", 0, MAX_WORKSPACES - 1, 0, plus = 1), Toggle("loop", "Go round from last to first", false),
        Toggle("feedEdge", "Google feed before the first workspace", true, "Going back from the first workspace opens Discover in the Google app."),
        Toggle("locked", "Lock the layout", false, "Stops tiles from being moved by accident."))),
    Section("Icons", "Style, shape, icon packs", R.drawable.u_shapes, listOf(
        Choice("iconStyle", "Style", listOf("original" to "Original", "themed" to "Theme colours", "muted" to "Muted", "accent" to "Accent only")),
        Choice("iconShape", "Shape", listOf("system" to "Phone's own", "circle" to "Circle", "squircle" to "Squircle", "rounded" to "Rounded", "square" to "Square")),
        Toggle("plate", "Tile behind each icon", false), Link("Icon pack", "packs", "Uses the packs installed on this phone."),
        Toggle("dots", "Notification dots", true, "A dot on each app with a waiting notification. Needs notification access, under Phone access."))),
    Section("Bar and dock", "What the bar shows, and where", R.drawable.u_bar, listOf(
        Choice("barSide", "Bar position", listOf("bottom" to "Bottom", "top" to "Top")),
        Toggle("info", "Info row", true), Choice("infoRight", "Info row shows", listOf("event" to "Next event", "date" to "Date", "battery" to "Battery", "none" to "Nothing")),
        Toggle("dockOn", "Dock", true), Range("dockMax", "Dock size", 3, 9, 7), Range("dockIcon", "Dock icon size", 20, 40, 32), Link("Dock apps", "dock"),
        Toggle("pills", "Workspace buttons", true),
        Toggle("btnApps", "App search button", true), Toggle("btnMic", "Assistant button", true))),
    Section("App search", "Layout, groups, what it looks through", R.drawable.u_find, listOf(
        Choice("drawer", "Layout", listOf("list" to "List", "grid" to "Grid")), Range("drawerCols", "Grid columns", 3, 7, 4),
        Choice("sort", "Order", listOf("name" to "By name", "recent" to "Recent first")), Toggle("autoKeys", "Open the keyboard", false),
        Toggle("autoOpen", "Open the only match", true, "Opens an app as soon as it is the last one left."),
        Choice("groups", "Group apps by kind", listOf("tabs" to "Tabs", "heads" to "Headings", "off" to "Off"), "Sorted for you. To move an app, hold it and choose its group."),
        Toggle("most", "Most used on top", true), Toggle("strip", "Letter strip", true, "Slide along it to jump to a letter. Needs the order by name."),
        Toggle("inContacts", "Search contacts", true), Toggle("inShortcuts", "Search app shortcuts", true), Toggle("inPhone", "Search phone settings", true), Toggle("inEvents", "Search the calendar", true), Toggle("inWidgets", "Search widgets", true), Toggle("inLauncher", "Search launcher settings and actions", true), Toggle("inWeb", "Offer the web and Play Store", true), Toggle("inAsks", "Understand requests", true, "Type “timer 10 minutes” or “add dentist tomorrow at 3”."), Toggle("inSums", "Do sums", true), Link("Hidden apps", "hidden"))),
    Section("Gestures", "What each one does, and how it feels", R.drawable.u_g_1u, listOf(
        Link("Choose actions", "gest", "Every gesture can run an action or open an app."),
        Range("swipe", "Swipe length", 16, 100, 36, " dp", 4), Range("hold", "Hold time", 250, 900, 420, " ms", 10), Toggle("haptics", "Vibrate on hold", true))),
    Section("Calendar", "Time format, week, which calendars", R.drawable.u_cal, listOf(
        Choice("clock", "Time", listOf("24" to "24-hour", "12" to "12-hour")), Choice("week", "Week starts", listOf("" to "As in my region", "7" to "Sunday", "1" to "Monday", "6" to "Saturday")),
        Range("agendaDays", "Agenda covers", 1, 60, 30, " days"), Link("Choose calendars", "calendars"))),
    Section("Assistant", "Language and speed", R.drawable.u_mic, listOf(
        Choice("speech", "Listens in", LANGS), Range("wait", "Wait before opening", 0, 1500, 450, " ms", 50, hint = "Time to read what it heard."))),
    Section("Rules", "Do something when headphones connect, while charging, at night", R.drawable.u_bolt, listOf(Link("Rules", "rules"))),
    Section("Phone access", "Home app, assistant, permissions", R.drawable.u_key, listOf(Link("Phone access", "setup"))),
    Section("Backup and reset", "Save, bring back or start over", R.drawable.u_box, listOf(Link("Backup and reset", "backup"))),
    Section("Privacy policy", "What is read, why, and where it stays", R.drawable.u_shield, listOf(Link("Privacy policy", "privacy"))),
)


val SETTINGS: Map<String, Setting> = SECTIONS.flatMap { it.items }.filter { it.key.isNotEmpty() }.associateBy { it.key }
