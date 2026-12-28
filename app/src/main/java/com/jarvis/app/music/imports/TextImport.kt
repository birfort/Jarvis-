package com.jarvis.app.music.imports

import java.nio.ByteBuffer
import java.nio.charset.Charset

/** Разбор вставленного списка, .txt и .csv. */
object TextImport {
    private val separator = Regex("\\s+[-–—]\\s+|\\s*[–—]\\s*|\\t")
    private val numbering = Regex("^\\s*(\\d{1,4}\\s*[.)]\\s+|[•*]\\s+)")
    private val trailingTime = Regex("\\s*[\\[(]?\\b(?:(\\d):)?(\\d{1,2}):(\\d{2})[\\])]?\\s*$")

    /** UTF-8, а если файл не в нём (старые CSV из Excel) — windows-1251. */
    fun decode(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) {
        String(bytes, Charset.forName("windows-1251"))
    }.removePrefix("\uFEFF")

    fun parse(text: String): List<ImportEntry> {
        val lines = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        if (lines.isEmpty()) return emptyList()
        return (csv(lines) ?: lines.mapNotNull(::line)).take(PlaylistImport.MAX_TRACKS)
    }

    private fun line(raw: String): ImportEntry? {
        var s = raw.trimStart('\u200B', '\uFEFF').replace(numbering, "").trim()
        var duration = 0L
        trailingTime.find(s)?.let { m ->
            if (m.range.first > 0) {
                val (h, min, sec) = m.destructured
                duration = ((h.toLongOrNull() ?: 0) * 3600 + min.toLong() * 60 + sec.toLong()) * 1000
                s = s.substring(0, m.range.first).trim()
            }
        }
        if (s.isEmpty()) return null
        val parts = s.split(separator, limit = 2)
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            ImportEntry(parts[0].trim(), parts[1].trim(), duration)
        } else ImportEntry("", s, duration)
    }

    /** CSV с заголовком (Exportify, TuneMyMusic и т.п.); null — это не он. */
    private fun csv(lines: List<String>): List<ImportEntry>? {
        val delimiter = listOf(',', ';', '\t').maxByOrNull { d -> lines[0].count { it == d } } ?: ','
        val head = cells(lines[0], delimiter).map { it.lowercase() }
        fun column(vararg names: String) = names.firstNotNullOfOrNull { n -> head.indexOf(n).takeIf { it >= 0 } }
        val title = column("track name", "title", "track", "name", "song", "название", "трек") ?: return null
        val artist = column("artist name(s)", "artist name", "artist", "artists", "исполнитель", "артист") ?: return null
        val ms = column("duration (ms)", "duration_ms", "durationms")
        return lines.drop(1).mapNotNull { l ->
            val c = cells(l, delimiter)
            val t = c.getOrNull(title).orEmpty()
            if (t.isEmpty()) null
            else ImportEntry(c.getOrNull(artist).orEmpty(), t, ms?.let { c.getOrNull(it)?.toLongOrNull() } ?: 0L)
        }
    }

    private fun cells(line: String, delimiter: Char): List<String> {
        val out = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && quoted && line.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == delimiter && !quoted -> { out.add(cell.toString().trim()); cell.clear() }
                else -> cell.append(ch)
            }
            i++
        }
        out.add(cell.toString().trim())
        return out
    }
}
