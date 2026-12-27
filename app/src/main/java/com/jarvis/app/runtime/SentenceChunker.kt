package com.jarvis.app.runtime

/**
 * Режет поток дельт модели на фразы для озвучки. Первую фразу разрешено отрезать раньше
 * (по запятой, двоеточию или тире после 35 символов), чтобы быстрее услышать первый звук.
 */
internal class SentenceChunker(private val emit: (String) -> Unit) {
    private val buf = StringBuilder()
    private var first = true

    fun feed(delta: String) {
        buf.append(delta)
        while (true) {
            val cut = findCut()
            if (cut <= 0) break
            take(cut)
        }
    }

    fun flush() {
        if (buf.isNotEmpty()) take(buf.length)
    }

    private fun take(end: Int) {
        val part = buf.substring(0, end).replace(MARKUP, "").trim()
        buf.delete(0, end)
        // хвост из одной пунктуации («...» по частям) вслух не читаем
        if (part.none { it.isLetterOrDigit() }) return
        first = false
        emit(part)
    }

    private fun findCut(): Int {
        for (i in buf.indices) {
            val c = buf[i]
            val next = buf.getOrNull(i + 1)
            if (c == '\n') return i + 1
            if (c in "!?…") return tail(i + 1)
            if (c == '.') {
                // 3.5, birfort.app
                if (next != null && !next.isWhitespace() && next !in CLOSERS) continue
                // «3.» ждём: следом может прийти «5»
                if (next == null && i > 0 && buf[i - 1].isDigit()) continue
                // «т.», «г.» и другие однобуквенные сокращения
                if (i > 0 && buf[i - 1].isLetter() && (i < 2 || !buf[i - 2].isLetter())) continue
                return tail(i + 1)
            }
            if (first && i + 1 >= FIRST_MIN && c in ",:;—–" && next != null && next.isWhitespace()) return i + 1
        }
        if (buf.length > MAX_LEN) {
            val space = buf.lastIndexOf(" ")
            return if (space > 0) space + 1 else buf.length
        }
        return -1
    }

    private fun tail(from: Int): Int {
        var end = from
        while (end < buf.length && buf[end] in CLOSERS) end++
        return end
    }

    private companion object {
        const val FIRST_MIN = 35
        const val MAX_LEN = 220
        const val CLOSERS = ".!?…»\")"
        val MARKUP = Regex("[*#`_]+")
    }
}
