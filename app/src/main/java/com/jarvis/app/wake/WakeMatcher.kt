package com.jarvis.app.wake

/**
 * Подстройка под то, как распознаватель пишет слово «Джарвис».
 * Это не биометрия и не отпечаток голоса — только список текстовых вариантов.
 */
object WakeMatcher {
    val canonical = listOf(
        "джарвис", "джарвиз", "жарвис", "джарвес", "джавис", "jarvis", "жарвиз", "джарвись",
        "бирфорт", "birfort", "бирфорд", "бирфарт", "берфорт"
    )

    fun isWakeToken(token: String, personal: Set<String>, sensitivity: Float): Boolean {
        val t = norm(token)
        if (t.length < 4) return false
        if (personal.any { norm(it) == t }) return true
        if (canonical.any { it == t }) return true
        val maxDist = when {
            sensitivity < 0.34f -> 0
            sensitivity < 0.67f -> 1
            else -> 2
        }
        if (maxDist == 0) return false
        return canonical.any { levenshtein(it, t) <= maxDist && kotlin.math.abs(it.length - t.length) <= maxDist }
    }

    fun splitCommand(phrase: String, personal: Set<String>, sensitivity: Float): WakeSplit? {
        val s = phrase.lowercase().replace('ё', 'е').replace(Regex("\\s+"), " ").trim()
        if (s.isEmpty()) return null
        val tokens = s.split(' ')
        val first = tokens.first().trim(',', '!', ':', '.', '—', '-')
        if (!isWakeToken(first, personal, sensitivity)) {
            val glued = tokens.firstOrNull()?.let { head ->
                canonical.firstOrNull { head.startsWith(it) && head.length > it.length + 1 }
            }
            if (glued != null) {
                val rest = (tokens.first().removePrefix(glued) + " " + tokens.drop(1).joinToString(" ")).trim()
                return WakeSplit(rest)
            }
            return null
        }
        val rest = tokens.drop(1).joinToString(" ").trim()
        return WakeSplit(rest)
    }

    fun norm(raw: String) = raw.lowercase().replace('ё', 'е').trim()

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val swap = prev
            prev = cur
            cur = swap
        }
        return prev[b.length]
    }
}

data class WakeSplit(val rest: String)
