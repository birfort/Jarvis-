package com.jarvis.app.voice

/**
 * Быстрый локальный разбор команд без облака. Непонятое возвращает null —
 * тогда фраза уходит в языковую модель.
 */
object LocalParser {
    private val wakeHead = Regex(
        """^(?:джарвис|джарвиз|жарвис|джарвес|джавис|jarvis)[\s,!:\-—]+""",
        RegexOption.IGNORE_CASE
    )

    fun parse(raw: String, wakes: Set<String> = emptySet()): List<LocalAction>? {
        val stripped = stripWake(raw, wakes).trim()
        if (stripped.isEmpty()) return emptyList()
        return splitSmart(stripped)
    }

    private fun stripWake(raw: String, wakes: Set<String>): String {
        var s = raw.lowercase().replace('ё', 'е').replace(Regex("\\s+"), " ").trim()
        val extra = wakes.map { it.lowercase().replace('ё', 'е').trim() }.filter { it.length >= 4 }
        for (w in extra) {
            if (s == w) return ""
            if (s.startsWith("$w ") || s.startsWith("$w,") || s.startsWith("$w!")) {
                s = s.drop(w.length).trimStart(' ', ',', '!', ':', '-', '—')
                break
            }
        }
        return wakeHead.replace(s, "").trim()
    }

    private fun splitSmart(text: String): List<LocalAction>? {
        matchOne(text)?.let { return listOf(it) }
        if (text.contains(',')) {
            val parts = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size < 2) return null
            val acc = ArrayList<LocalAction>()
            for (part in parts) {
                acc += splitSmart(part) ?: return null
            }
            return acc
        }
        val idx = text.indexOf(" и ")
        if (idx > 0) {
            val left = splitSmart(text.substring(0, idx).trim())
            val right = splitSmart(text.substring(idx + 3).trim())
            if (left != null && right != null) return left + right
        }
        return null
    }

    private fun matchOne(text: String): LocalAction? {
        val s = text.trim().trimEnd('.', '!', '?')
        if (s.isEmpty()) return null

        if (s.matches(Regex("""^(?:стоп|хватит|замолчи|отмена|остановись|стопни)$"""))) {
            return LocalAction.Stop
        }
        if (s.matches(Regex("""^(?:поставь на паузу|пауза|паузу|поставь паузу)$"""))) {
            return LocalAction.Media(MediaOp.PAUSE)
        }
        if (s.matches(Regex("""^(?:продолжи|продолжить|продолжай|играй дальше)$"""))) {
            return LocalAction.Media(MediaOp.RESUME)
        }
        if (s.matches(Regex("""^(?:следующий|следующий трек|дальше|следующая)$"""))) {
            return LocalAction.Media(MediaOp.NEXT)
        }
        if (s.matches(Regex("""^(?:предыдущий|предыдущий трек|назад трек)$"""))) {
            return LocalAction.Media(MediaOp.PREV)
        }

        Regex("""^(?:включи|вруби)\s+фонарик$""").matchEntire(s)?.let { return LocalAction.Flash(true) }
        Regex("""^(?:выключи|погаси|отключи)\s+фонарик$""").matchEntire(s)?.let { return LocalAction.Flash(false) }
        if (s == "фонарик") return LocalAction.Flash(null)

        Regex("""^(?:сделай\s+|поставь\s+)?(?:тише|потише|убавь(?:\s+звук)?|уменьши\s+громкость)$""").matchEntire(s)?.let {
            return LocalAction.VolumeDelta(-20)
        }
        Regex("""^(?:сделай\s+|поставь\s+)?(?:громче|погромче|прибавь(?:\s+звук)?|увеличь\s+громкость)$""").matchEntire(s)?.let {
            return LocalAction.VolumeDelta(20)
        }

        Regex("""^(?:поставь\s+|сделай\s+|установи\s+)?(?:звук|громкость)(?:\s+музыки)?\s+(?:на\s+)?(.+)$""")
            .matchEntire(s)?.let { m ->
                val n = RuNumbers.parse(m.groupValues[1]) ?: return null
                return LocalAction.Volume(n.coerceIn(0, 100))
            }
        Regex("""^(?:поставь\s+|сделай\s+|установи\s+)?яркость\s+(?:на\s+)?(.+)$""")
            .matchEntire(s)?.let { m ->
                val n = RuNumbers.parse(m.groupValues[1]) ?: return null
                return LocalAction.Brightness(n.coerceIn(0, 100))
            }

        Regex("""^(?:включи\s+|режим\s+|включи режим\s+)?(утро|ночь|тишина|ночной режим|утренний режим)$""")
            .matchEntire(s)?.let { m ->
                val name = when {
                    m.groupValues[1].startsWith("ноч") -> "ночь"
                    m.groupValues[1].startsWith("утр") -> "утро"
                    else -> "тишина"
                }
                return LocalAction.Scenario(name)
            }
        if (s == "режим ночь" || s == "режим утро" || s == "режим тишина") {
            return LocalAction.Scenario(s.removePrefix("режим ").trim())
        }

        Regex("""^(?:запиши|запомни|создай заметку|заметка)\s*(?:заметку)?\s*[:\-—]?\s*(.+)$""")
            .matchEntire(s)?.let { m ->
                val body = m.groupValues[1].removePrefix("заметку").trim(' ', ':', '-', '—')
                if (body.isNotBlank()) return LocalAction.Note(body)
            }

        if (s.matches(Regex("""^(?:прочитай|прочти|какие)\s+(?:мои\s+)?заметки$"""))) {
            return LocalAction.ReadNotes
        }
        if (s.matches(Regex("""^(?:что у меня в буфере|буфер обмена|прочитай буфер|что в буфере)$"""))) {
            return LocalAction.Clipboard
        }

        likedApp(s)?.let { return LocalAction.PlayLiked(it) }

        Regex("""^(?:открой|запусти)\s+(?:ютуб|youtube)\s+и\s+найди\s+(.+)$""").matchEntire(s)?.let {
            return LocalAction.YoutubeSearch(it.groupValues[1].trim())
        }
        Regex("""^найди\s+(?:на\s+)?(?:ютубе|ютуб|youtube)\s+(.+)$""").matchEntire(s)?.let {
            return LocalAction.YoutubeSearch(it.groupValues[1].trim())
        }
        Regex("""^найди\s+в\s+(?:хроме|chrome|браузере|гугле|google)\s+(.+)$""").matchEntire(s)?.let {
            return LocalAction.WebSearch(it.groupValues[1].trim())
        }

        Regex("""^(?:напиши|отправь|введи|набери)\s+(?:в\s+этом\s+чате|в\s+чат|в\s+это\s+поле|здесь|тут)\s*[:,\-—]?\s*(?:что\s+)?(.+)$""").matchEntire(s)?.let {
            val msg = it.groupValues[1].trim()
            if (msg.isNotBlank()) return LocalAction.TypeHere(msg)
        }
        Regex("""^(?:напиши|отправь)(?:\s+сообщение)?\s+(.+?)\s*,?\s+что\s+(.+)$""").matchEntire(s)?.let {
            val who = it.groupValues[1].trim()
            val msg = it.groupValues[2].trim()
            if (who.isNotBlank() && msg.isNotBlank()) return LocalAction.Telegram(who, msg)
        }
        Regex("""^(?:прочитай|прочти)\s+(?:последние\s+)?сообщения\s+(?:от\s+)?(.+)$""").matchEntire(s)?.let {
            return LocalAction.ReadChat(it.groupValues[1].trim())
        }

        Regex("""^(?:запомни|запиши в память)[,:]?\s*(?:что\s+)?(.+)$""").matchEntire(s)?.let {
            val f = it.groupValues[1].trim()
            if (f.length >= 3) return LocalAction.Remember(f)
        }
        Regex("""^(?:забудь|удали из памяти)\s+(?:что\s+)?(.+)$""").matchEntire(s)?.let {
            return LocalAction.Forget(it.groupValues[1].trim())
        }
        if (Regex("""^что\s+(?:ты\s+)?(?:обо\s+мне\s+)?(?:знаешь|помнишь)(?:\s+обо\s+мне)?\??$""").matches(s)) return LocalAction.ShowMemory
        Regex("""^(включи|выключи|отключи)\s+(?:режим\s+)?не\s+беспокоить$""").matchEntire(s)?.let {
            return LocalAction.Dnd(it.groupValues[1] == "включи")
        }
        Regex("""^(?:посмотри|глянь|смотри)\s+на\s+экран(?:\s*(?:и\s+)?(.*))?$""").matchEntire(s)?.let {
            return LocalAction.Look(it.groupValues[1].trim().ifBlank { "Опиши, что на экране, и подскажи, что можно сделать." })
        }
        if (Regex("""^что\s+(?:сейчас\s+)?(?:у\s+меня\s+)?на\s+экране\??$""").matches(s)) {
            return LocalAction.Look("Опиши, что на экране, и подскажи, что можно сделать.")
        }
        Regex("""^(?:режим|сценарий|запусти\s+режим|запусти\s+сценарий|включи\s+режим|включи\s+сценарий)\s+(.+)$""").matchEntire(s)?.let {
            return LocalAction.RunScenario(it.groupValues[1].trim())
        }
        Regex("""^(?:введи|вставь|набери)\s+пароль(?:\s+из\s+сейфа)?(?:\s+(?:от|для|к)\s+(.+))?$""").matchEntire(s)?.let {
            return LocalAction.Secret(it.groupValues[1].trim())
        }
        Regex("""^(?:введи|вставь|набери)\s+пароль(?:\s+(?:от|для|к))?\s+(.+)$""").matchEntire(s)?.let {
            val n = it.groupValues[1].trim()
            if (n.isNotBlank()) return LocalAction.Secret(n)
        }
        Regex("""^(?:открой|запусти|зайди\s+в|зайди\s+на|войди\s+в)\s+(.+?)\s+и\s+(.+)$""").matchEntire(s)?.let { m ->
            val appName = m.groupValues[1].trim()
            val goal = m.groupValues[2].trim()
            if (appName.isNotBlank() && !appName.contains(" и ") && goal.length >= 4 && matchOne(goal) == null) {
                return LocalAction.AppTask(appName, goal)
            }
        }
        Regex("""^(?:открой|запусти|зайди в)\s+(.+)$""").matchEntire(s)?.let {
            val name = it.groupValues[1].trim()
            if (name.isNotBlank() && !name.contains(" и ")) return LocalAction.OpenApp(name)
        }
        return null
    }

    private fun likedApp(s: String): String? {
        val liked = s.contains("мне нравится") || s.contains("liked songs") ||
            s.contains("понравивш") || s.contains("любимые треки")
        if (!liked) return null
        return when {
            s.contains("spotify") || s.contains("спотифай") -> "spotify"
            s.contains("youtube music") || s.contains("ютуб музык") || s.contains("ютубм") -> "ytmusic"
            s.contains("вк музык") || s.contains("vk music") || s.contains("вконтакте музык") -> "vk"
            s.contains("яндекс музык") -> "yandex"
            else -> null
        }
    }
}

enum class MediaOp { PAUSE, RESUME, NEXT, PREV }

sealed class LocalAction {
    data class Volume(val level: Int) : LocalAction()
    data class VolumeDelta(val delta: Int) : LocalAction()
    data class Brightness(val level: Int) : LocalAction()
    data class Flash(val on: Boolean?) : LocalAction()
    data object Stop : LocalAction()
    data class Media(val op: MediaOp) : LocalAction()
    data class Scenario(val name: String) : LocalAction()
    data class OpenApp(val name: String) : LocalAction()
    data class Note(val text: String) : LocalAction()
    data object ReadNotes : LocalAction()
    data object Clipboard : LocalAction()
    data class PlayLiked(val app: String) : LocalAction()
    data class YoutubeSearch(val query: String) : LocalAction()
    data class WebSearch(val query: String) : LocalAction()
    data class Telegram(val target: String, val text: String) : LocalAction()
    data class ReadChat(val target: String) : LocalAction()
    data class TypeHere(val text: String) : LocalAction()
    data class AppTask(val app: String, val goal: String) : LocalAction()
    data class Secret(val name: String) : LocalAction()
    data class Remember(val text: String) : LocalAction()
    data class Forget(val query: String) : LocalAction()
    object ShowMemory : LocalAction()
    data class Dnd(val on: Boolean) : LocalAction()
    data class Look(val question: String) : LocalAction()
    data class RunScenario(val name: String) : LocalAction()
}
