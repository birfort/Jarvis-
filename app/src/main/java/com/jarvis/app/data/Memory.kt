package com.jarvis.app.data

object Memory {
    private const val KEY = "memory_facts"

    fun list(prefs: UserPrefs): List<String> =
        prefs.rawString(KEY, "").split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    private fun save(prefs: UserPrefs, items: List<String>) {
        prefs.setRawString(KEY, items.joinToString("\n"))
    }

    fun add(prefs: UserPrefs, fact: String): Boolean {
        val f = fact.replace("\n", " ").trim().take(300)
        if (f.length < 3) return false
        val items = list(prefs).filter { !it.equals(f, ignoreCase = true) }.toMutableList()
        items.add(f)
        while (items.size > 60) items.removeAt(0)
        save(prefs, items)
        return true
    }

    fun remove(prefs: UserPrefs, index: Int) {
        val items = list(prefs).toMutableList()
        if (index in items.indices) {
            items.removeAt(index)
            save(prefs, items)
        }
    }

    fun forget(prefs: UserPrefs, query: String): Int {
        val q = query.trim().lowercase()
        if (q.length < 2) return 0
        val items = list(prefs)
        val kept = items.filter { !it.lowercase().contains(q) }
        save(prefs, kept)
        return items.size - kept.size
    }

    fun enabled(prefs: UserPrefs): Boolean = prefs.rawString("memory_on", "1") == "1"

    fun setEnabled(prefs: UserPrefs, on: Boolean) = prefs.setRawString("memory_on", if (on) "1" else "0")

    fun promptNote(prefs: UserPrefs): String {
        if (!enabled(prefs)) return ""
        val items = list(prefs)
        if (items.isEmpty()) return ""
        return "\n\nФакты о пользователе (используй, когда это уместно, не пересказывай без нужды): " + items.joinToString("; ") + "."
    }
}
