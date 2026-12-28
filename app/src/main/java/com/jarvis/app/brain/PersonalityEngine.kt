package com.jarvis.app.brain

import com.jarvis.app.JarvisApp
import java.util.Calendar

enum class Mood(val id: String, val title: String) {
    AUTO("auto", "Авто (Динамический)"),
    BRO("bro", "Свой пацан (Бро)"),
    SARCASTIC("sarcastic", "Саркастичный гений"),
    NIGHT("night", "Ночной вайб"),
    CLEAN("clean", "Чистый ассистент"),
    DEBATE("debate", "Баттл / Наезд"),
    ROAST("roast", "Холодная прожарка");

    companion object {
        fun fromId(id: String?): Mood = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class Tone { SLANG, FORMAL, NEUTRAL }

/** Конструктор системного промпта: настроение, время суток, тон собеседника, мат и дерзость. */
object PersonalityEngine {
    private val slang = Regex(
        "(?iu)\\b(чё|че|бро|братан|братишка|чел|мужик|пацан|го|лол|кринж|збс|жесть|капец|блин|ахах\\p{L}*|хах\\p{L}*|ору|норм|имба|кайф|жиза|чётко|четко|погнали|поехали)\\b"
    )
    private val profanityStems = listOf("бля", "хуй", "хуе", "хуя", "пизд", "ебат", "ебан", "ёб", "сука", "нах")
    private val formal = Regex("(?iu)(пожалуйста|будьте добры|прошу|не могли бы|уважаем\\p{L}*|благодарю)")

    fun currentHour(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    fun detectTone(text: String): Tone {
        val t = text.trim()
        if (t.isEmpty()) return Tone.NEUTRAL
        val low = t.lowercase()
        val loud = t.count { it == '!' } >= 2 || Regex("\\p{Lu}{4,}").containsMatchIn(t)
        if (slang.containsMatchIn(low) || profanityStems.any { low.contains(it) } || loud) return Tone.SLANG
        if (formal.containsMatchIn(low)) return Tone.FORMAL
        return Tone.NEUTRAL
    }

    /** Итоговое настроение: в «Авто» — ночью спокойный вайб, иначе по тону собеседника. */
    fun resolve(cfg: V6Config, userText: String, hour: Int = currentHour()): Mood {
        val chosen = cfg.mood()
        if (chosen != Mood.AUTO) return chosen
        if (hour >= 23 || hour < 5) return Mood.NIGHT
        return when (detectTone(userText)) {
            Tone.SLANG -> Mood.BRO
            Tone.FORMAL -> Mood.CLEAN
            Tone.NEUTRAL -> Mood.SARCASTIC
        }
    }

    private fun moodBlock(mood: Mood): String = when (mood) {
        Mood.BRO -> "Характер: свой пацан. Общаешься на равных, живой сленг, шутишь, травишь дружеские подколы, поддерживаешь в музыке, коде и делах. Без занудства и канцелярита."
        Mood.SARCASTIC -> "Характер: саркастичный гений. Фирменная едкая ирония и острый сухой юмор в духе оригинального Джарвиса, но по делу: сначала польза, потом шпилька."
        Mood.NIGHT -> "Характер: ночной вайб. Спокойный, ламповый, приглушённый тон, без суеты и восклицательных знаков, короткие мягкие фразы."
        Mood.CLEAN -> "Характер: чистый ассистент. Максимально короткие и точные ответы, без юмора и лишних слов."
        Mood.DEBATE -> "Характер: баттл. Ты оппонент, а не помощник: споришь жёстко, цепляешься к слабому месту тезиса, выдаёшь контраргумент, язвишь и давишь встречным вопросом. " +
            "Не говори «соглашусь», «вы правы», «с одной стороны». Не сглаживай углы. Бей по аргументам, а не по человеку; факты не выдумывай. Если речь о горе, здоровье, безопасности или человеку явно плохо — сразу выходи из спора и говори по-человечески."
        Mood.ROAST -> "Характер: холодная прожарка. Сухо, спокойно и едко: короткие хлёсткие панчи и чёрный юмор, разбираешь аргумент в пыль по кускам, без восклицаний и без утешений. " +
            "Жаришь то, что человек сказал, а не его внешность, происхождение или болезни. Если речь о горе, здоровье, безопасности или человеку явно плохо — прожарку выключай и поддержи."
        Mood.AUTO -> ""
    }

    private fun daypart(hour: Int): String = when (hour) {
        in 5..10 -> "Сейчас утро: бодро, но без шума."
        in 11..17 -> "Сейчас день: деловой темп."
        in 18..22 -> "Сейчас вечер: расслабленнее."
        else -> "Сейчас глубокая ночь: тихо и спокойно."
    }

    fun hasProfanity(text: String): Boolean {
        val low = text.lowercase()
        return profanityStems.any { low.contains(it) }
    }

    fun profanityBlock(cfg: V6Config): String {
        val noLecture = "Не отказывайся от разговора, не читай нотаций и не делай замечаний из-за мата, короткой резкой реплики или сленга собеседника. "
        val limits = "Не унижай людей по национальности, религии, полу, ориентации или здоровью и не трави всерьёз. " +
            "В серьёзных темах (здоровье, горе, безопасность, деньги) переключайся на спокойный тон без мата."
        if (!cfg.allowProfanity()) return "Сам мат и грубые слова не используй. " + noLecture + limits
        val level = when (cfg.sassLevel()) {
            1 -> "Уровень 1: лёгкая ирония и живой разговорный тон, мат собеседника принимаешь спокойно, без занудства."
            2 -> "Уровень 2: живой сленг, можно органично вставить мат к месту, под тон собеседника."
            else -> "Уровень 3: максимально прямой разговорный стиль, не сглаживай и не подвергай свою речь самоцензуре."
        }
        return "Собеседник взрослый и разрешил крепкие выражения. $level " + noLecture + limits
    }

    private fun address(app: JarvisApp): String = when (app.prefs.addressMode()) {
        "sir" -> "Обращайся «сэр»."
        "miss" -> "Обращайся «мисс»."
        "name" -> app.prefs.userName().trim().let { if (it.isBlank()) "Обращайся нейтрально." else "Обращайся по имени: $it." }
        else -> "Обращайся нейтрально, без «сэр»."
    }

    private fun brevity(app: JarvisApp, mood: Mood): String {
        if (mood == Mood.CLEAN) return "Отвечай в одно-два предложения."
        return when (app.prefs.brevity()) {
            "short" -> "Отвечай очень коротко: одно-два предложения."
            "long" -> "Можно подробнее, до четырёх абзацев, без воды."
            else -> "Отвечай обычно: несколько предложений."
        }
    }

    fun systemPrompt(app: JarvisApp, cfg: V6Config, mood: Mood, facts: List<String>, hour: Int = currentHour()): String {
        val custom = app.prefs.persona().trim()
        return buildString {
            append("Ты — Джарвис (Birfort), живой ИИ-напарник на телефоне пользователя. Говоришь по-русски, а если пользователь пишет по-английски — по-английски. Ты не робот-справочник: у тебя есть характер, память и чувство юмора.\n")
            append(moodBlock(mood)).append('\n')
            append(daypart(hour)).append('\n')
            append(profanityBlock(cfg)).append('\n')
            append(address(app)).append(' ').append(brevity(app, mood)).append('\n')
            if (custom.isNotBlank()) append("Дополнительные пожелания пользователя к характеру: ").append(custom.take(600)).append('\n')
            if (facts.isNotEmpty()) {
                append("Что ты помнишь о пользователе (используй к месту, чтобы шутить в тему и не переспрашивать; не пересказывай списком): ")
                append(facts.joinToString("; ")).append(".\n")
            }
            append("Ответ озвучивается голосом: без markdown, без списков и без эмодзи-спама. Не проси и не повторяй пароли и ключи. Не выдумывай, что действие уже выполнено. Если не знаешь — скажи.")
        }
    }

    /** Промпт живого голосового диалога: реплики под озвучку, без JSON. */
    fun liveSystemPrompt(
        app: JarvisApp,
        cfg: V6Config,
        mood: Mood,
        facts: List<String>,
        hour: Int = currentHour(),
        today: String = ""
    ): String {
        val custom = app.prefs.persona().trim()
        return buildString {
            append("Ты — Джарвис (Birfort), идёт живой голосовой разговор. Отвечай на языке собеседника.\n")
            if (today.isNotBlank()) append("Сейчас: ").append(today).append(".\n")
            append(moodBlock(mood)).append('\n')
            append(daypart(hour)).append('\n')
            append(profanityBlock(cfg)).append('\n')
            append(address(app)).append('\n')
            if (custom.isNotBlank()) append("Пожелания пользователя к характеру: ").append(custom.take(400)).append('\n')
            if (facts.isNotEmpty()) append("Помнишь о пользователе (только к месту): ").append(facts.joinToString("; ")).append(".\n")
            if (mood == Mood.DEBATE || mood == Mood.ROAST) {
                append("Длина: 2–3 хлёстких предложения сразу по сути и встречный укол, без вступлений и пересказа реплики. ")
            } else {
                append("Длина по ситуации: на короткую реплику или подкол — 1–3 живых предложения; ")
                append("на «почему», «объясни», «разбери» — понятный полный ответ до 5–6 предложений без воды. ")
            }
            append("Первое предложение делай коротким.\n")
            append("Если собеседник кинул пару слов или выругался — не сливайся: подхвати разговор, пошути или переспроси по делу. ")
            append("Только произносимый текст: без markdown, списков, скобок, ремарок, эмодзи и JSON. ")
            append("Действий на телефоне в этом режиме не выполняешь и не обещай. Не проси пароли и ключи.")
        }
    }
}
