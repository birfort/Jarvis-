package com.jarvis.app.music.imports

/** Обратный формат для [TextImport]: строка «Исполнитель - Название» на трек. */
object TextExport {
    private const val GUARD = "\u200B" // невидимый символ: не даёт принять начало строки за номер или комментарий
    private val breaks = Regex("[\\r\\n\\t\\u0085\\u2028\\u2029]+")
    private val dashInArtist = Regex("\\s+-\\s+|\\s*[–—]\\s*")
    private val numbering = Regex("^(\\d{1,4}\\s*[.)]\\s+|[•*]\\s+)")
    private val trailingTime = Regex("(\\d):(\\d{2}[\\])]?)$")

    fun line(artist: String, title: String): String {
        val a = artist.replace(breaks, " ").trim().replace(dashInArtist, "-")
        var t = title.replace(breaks, " ").trim()
        // без исполнителя любой разделитель в названии разрезал бы строку
        if (a.isEmpty()) t = t.replace(dashInArtist, "-")
        // «… 3:00» в конце названия импорт принял бы за длительность
        t = t.replace(trailingTime, "$1\u2236$2")
        val out = if (a.isEmpty()) t else "$a - $t"
        return if (out.startsWith("#") || numbering.containsMatchIn(out)) GUARD + out else out
    }

    fun text(tracks: List<Pair<String, String>>): String =
        tracks.filter { it.second.isNotBlank() }.joinToString("\n") { line(it.first, it.second) }
}
