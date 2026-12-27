package io.github.michaelgomeh.hyprlauncher

/** A first layout that suits any phone: the calendar tiles, and a dock with the phone's own everyday apps. */
object Seed {
    fun run(store: Store, apps: Apps) {
        store.items = List(MAX_WORKSPACES) { n -> when (n) {
            0 -> listOf(Item("agenda", Kind.AGENDA, 0, 0, minOf(6, store.cols), minOf(5, store.rows)))
            1 -> listOf(Item("month", Kind.MONTH, 0, 0, store.cols, store.rows))
            else -> emptyList()
        } }
        store.dock = listOf("phone", "messages", "browser", "camera", "settings").mapNotNull { apps.byRole(it)?.key }.distinct().ifEmpty { apps.all.take(5).map { it.key } }
        store.seeded = true
    }
}
