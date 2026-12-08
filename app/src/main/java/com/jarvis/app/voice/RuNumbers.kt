package com.jarvis.app.voice

/**
 * Числа русскими словами в цифры. Без Android-зависимостей, покрыто юнит-тестами.
 * Поддерживаются формы до 999 и уже готовые цифры.
 */
object RuNumbers {
    private val units = mapOf(
        "ноль" to 0, "нуль" to 0,
        "один" to 1, "одна" to 1, "одну" to 1, "одно" to 1,
        "два" to 2, "две" to 2,
        "три" to 3, "четыре" to 4, "пять" to 5,
        "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9
    )
    private val teens = mapOf(
        "десять" to 10, "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13,
        "четырнадцать" to 14, "пятнадцать" to 15, "шестнадцать" to 16,
        "семнадцать" to 17, "восемнадцать" to 18, "девятнадцать" to 19
    )
    private val tens = mapOf(
        "двадцать" to 20, "тридцать" to 30, "сорок" to 40, "пятьдесят" to 50,
        "шестьдесят" to 60, "семьдесят" to 70, "восемьдесят" to 80, "девяносто" to 90
    )
    private val hundreds = mapOf(
        "сто" to 100, "двести" to 200, "триста" to 300, "четыреста" to 400,
        "пятьсот" to 500, "шестьсот" to 600, "семьсот" to 700,
        "восемьсот" to 800, "девятьсот" to 900
    )

    fun parse(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.lowercase().replace('ё', 'е').trim()
        val tokens = cleaned.split(Regex("[^a-zа-я0-9]+")).filter { it.isNotBlank() }
        scan(tokens)?.let { return it }
        Regex("\\d{1,4}").find(cleaned)?.value?.toIntOrNull()?.let { return it }
        return null
    }

    private fun scan(tokens: List<String>): Int? {
        val start = tokens.indexOfFirst { valueOf(it) != null }
        if (start < 0) return null
        var acc = 0
        var total = 0
        var any = false
        for (i in start until tokens.size) {
            val v = valueOf(tokens[i]) ?: break
            any = true
            when {
                v == 1000 -> {
                    val base = if (acc == 0) 1 else acc
                    total += base * 1000
                    acc = 0
                }
                v >= 100 -> acc += v
                else -> acc += v
            }
            if (total + acc > 9999) break
        }
        if (!any) return null
        return total + acc
    }

    private fun valueOf(token: String): Int? {
        token.toIntOrNull()?.let { return it }
        units[token]?.let { return it }
        teens[token]?.let { return it }
        tens[token]?.let { return it }
        hundreds[token]?.let { return it }
        if (token == "тысяча" || token == "тысячи" || token == "тысяч") return 1000
        return null
    }
}
