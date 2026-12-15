package com.jarvis.app.v8

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.jarvis.app.JarvisApp
import com.jarvis.app.island.IslandAction
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.IslandBus
import com.jarvis.app.island.IslandClip
import com.jarvis.app.island.IslandItem
import com.jarvis.app.island.Kind
import com.jarvis.app.island.Lookup
import com.jarvis.app.island.Tone

/**
 * v8.0: умный анализатор буфера обмена. Определяет тип скопированного: ссылка, код подтверждения,
 * трек-номер, номер банковской карты — и показывает кнопку действия в 1 тап. Всё локально, без ИИ и без сети.
 * Номер карты не попадает в историю буфера и в заметки целиком.
 */
object ClipSmart {
    enum class Type { OTP, LINK, TRACK, CARD }

    class Hit(val type: Type, val value: String)

    private val otpWords = Regex("(?i)код|code|парол|password|otp|подтвержд|verif|confirm|одноразов|смс|sms|pin\\b|\\bg-")
    private val otpDigits = Regex("(?<!\\d)(\\d{3}[- ]?\\d{3}|\\d{4,8})(?!\\d)")
    private val urlRe = Regex("""^https?://[^\s]{4,}$""", RegexOption.IGNORE_CASE)
    private val cardRe = Regex("""^(?:\d[ -]?){12,18}\d$""")
    private val upu = Regex("""^[A-Z]{2}\d{9}[A-Z]{2}$""")
    private val ups = Regex("""^1Z[0-9A-Z]{16}$""")
    private val digitsOnly = Regex("""^\d{12,22}$""")

    fun luhn(digits: String): Boolean {
        if (digits.length !in 13..19 || !digits.all { it.isDigit() }) return false
        var sum = 0
        var alt = false
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (alt) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            alt = !alt
        }
        return sum % 10 == 0
    }

    fun isCard(text: String): Boolean {
        val t = text.trim()
        if (!cardRe.matches(t)) return false
        return luhn(t.filter { it.isDigit() })
    }

    fun classify(raw: String): Hit? {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 300) return null
        if (isCard(text)) return Hit(Type.CARD, text.filter { it.isDigit() })
        if (urlRe.matches(text)) return Hit(Type.LINK, text)
        val compact = text.replace(" ", "").uppercase()
        if (upu.matches(compact) || ups.matches(compact)) return Hit(Type.TRACK, compact)
        if (digitsOnly.matches(compact) && compact.length in setOf(12, 14, 15, 20, 22) && Lookup.detect(text) == null) {
            return Hit(Type.TRACK, compact)
        }
        if (text.length <= 160 && otpWords.containsMatchIn(text)) {
            val m = otpDigits.find(text)
            if (m != null) {
                val code = m.value.filter { it.isDigit() }
                if (code.length in 4..8) return Hit(Type.OTP, code)
            }
        }
        return null
    }

    private fun mask(card: String): String = "•••• " + card.takeLast(4)

    fun show(app: JarvisApp, hit: Hit) {
        val item = IslandItem("clip", Kind.CLIP)
        when (hit.type) {
            Type.OTP -> item.apply {
                title = "Код подтверждения"
                subtitle = "Из скопированного текста"
                frozenText = hit.value
                body = hit.value
                ttlMs = 8000L
                actions = listOf(
                    IslandAction("Скопировать код", Tone.ACCENT) { IslandClip.setClipboard(app, hit.value) }
                )
            }
            Type.LINK -> item.apply {
                title = "Ссылка скопирована"
                subtitle = Uri.parse(hit.value).host.orEmpty()
                body = hit.value.take(110)
                ttlMs = 9000L
                actions = listOf(
                    IslandAction("Открыть ссылку", Tone.ACCENT) { open(app, hit.value) },
                    IslandAction("В заметки", Tone.NEUTRAL) { saveNote(app, hit.value) }
                )
            }
            Type.TRACK -> item.apply {
                title = "Трек-номер"
                subtitle = hit.value
                body = "Похоже на номер посылки"
                ttlMs = 9000L
                actions = listOf(
                    IslandAction("Сохранить в заметки", Tone.ACCENT) { saveNote(app, "Трек-номер: " + hit.value) },
                    IslandAction("Отследить", Tone.NEUTRAL) { open(app, "https://parcelsapp.com/ru/tracking/" + Uri.encode(hit.value)) }
                )
            }
            Type.CARD -> item.apply {
                title = "Номер карты в буфере"
                subtitle = mask(hit.value)
                body = "Не оставляйте номер карты в буфере обмена."
                ttlMs = 10000L
                actions = listOf(
                    IslandAction("Очистить буфер", Tone.DANGER) { clear(app) },
                    IslandAction("В заметки (маска)", Tone.NEUTRAL) { saveNote(app, "Карта " + mask(hit.value)) }
                )
            }
        }
        IslandBus.post(item)
    }

    private fun open(app: JarvisApp, url: String) {
        try {
            app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            IslandApi.note("Ссылка", "Не нашёл, чем открыть.", 2500L)
        }
    }

    private fun saveNote(app: JarvisApp, text: String) {
        try {
            app.notes.add(text)
            IslandApi.note("Заметки", "Сохранено.", 1800L)
        } catch (_: Exception) {
            IslandApi.note("Заметки", "Не удалось сохранить.", 2500L)
        }
    }

    private fun clear(app: Context) {
        try {
            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (android.os.Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            IslandApi.note("Буфер", "Очищен.", 1800L)
        } catch (_: Exception) {
        }
    }
}
