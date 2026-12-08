package com.jarvis.app.v8

import org.json.JSONArray
import org.json.JSONObject

/** Событие, по которому сценарий или макрос запускается сам. */
data class AutoTrigger(val type: String, val arg: String = "", val arg2: String = "") {
    fun toJson(): JSONObject = JSONObject().put("t", type).put("a", arg).put("b", arg2)

    fun label(): String = when (type) {
        "bt_connect" -> "Bluetooth подключён" + named(arg)
        "bt_disconnect" -> "Bluetooth отключён" + named(arg)
        "charger_on" -> "Зарядка подключена"
        "charger_off" -> "Зарядка отключена"
        "app_open" -> "Запуск приложения" + named(arg)
        "app_close" -> "Закрытие приложения" + named(arg)
        "battery_below" -> "Заряд ниже $arg%"
        "wifi_change" -> "Смена Wi-Fi" + named(arg)
        "time" -> "Каждый день в $arg" + if (arg2.isNotBlank()) " (дни: $arg2)" else ""
        "timer_end" -> "Таймер в Острове закончился"
        else -> type
    }

    private fun named(s: String) = if (s.isBlank() || s == "*") "" else ": $s"

    companion object {
        val TYPES: List<Pair<String, String>> = listOf(
            "bt_connect" to "Bluetooth подключён",
            "bt_disconnect" to "Bluetooth отключён",
            "charger_on" to "Зарядка подключена",
            "charger_off" to "Зарядка отключена",
            "app_open" to "Запуск приложения",
            "app_close" to "Закрытие приложения",
            "battery_below" to "Заряд ниже порога",
            "wifi_change" to "Смена Wi-Fi",
            "time" to "Время суток",
            "timer_end" to "Конец таймера Острова"
        )

        fun fromJson(o: JSONObject) = AutoTrigger(o.optString("t"), o.optString("a"), o.optString("b"))

        fun listToJson(l: List<AutoTrigger>): JSONArray = JSONArray().also { arr -> l.forEach { arr.put(it.toJson()) } }

        fun listFromJson(a: JSONArray?): List<AutoTrigger> {
            if (a == null) return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { fromJson(it) } }.filter { it.type.isNotBlank() }
        }
    }
}

/** Условие: время суток, уровень заряда, подключённый Bluetooth, активное приложение, зарядка. */
data class Cond(val type: String, val arg: String = "", val negate: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().put("t", type).put("a", arg).put("n", negate)

    fun label(): String {
        val base = when (type) {
            "time_between" -> "время $arg"
            "battery_below" -> "заряд ниже $arg%"
            "battery_above" -> "заряд выше $arg%"
            "charging" -> "заряжается"
            "bt_connected" -> if (arg.isBlank() || arg == "*") "подключён Bluetooth" else "подключён Bluetooth «$arg»"
            "app_active" -> "открыто приложение «$arg»"
            else -> type
        }
        return if (negate) "не: $base" else base
    }

    companion object {
        fun fromJson(o: JSONObject) = Cond(o.optString("t"), o.optString("a"), o.optBoolean("n", false))

        fun listToJson(l: List<Cond>): JSONArray = JSONArray().also { arr -> l.forEach { arr.put(it.toJson()) } }

        fun listFromJson(a: JSONArray?): List<Cond> {
            if (a == null) return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { fromJson(it) } }.filter { it.type.isNotBlank() }
        }
    }
}

/** Шаг цепочки. Строки сценария разбираются в шаги: команда, пауза, проверка условия, пресет. */
sealed class Step {
    data class Cmd(val text: String) : Step()
    data class Delay(val ms: Long) : Step()
    data class Guard(val cond: Cond) : Step()
    data class PresetStep(val id: String) : Step()
}

object StepParser {
    const val MAX_DELAY_MS = 10 * 60_000L

    private val delayRe = Regex("""^(?:пауза|подожди|жди|delay|wait)\s+(\d+(?:[.,]\d+)?)\s*(мс|ms|с|сек|секунд[уы]?|s|м|мин|минут[уы]?|m)?$""", RegexOption.IGNORE_CASE)
    private val guardRe = Regex("""^если\s+(не\s+)?(.+)$""", RegexOption.IGNORE_CASE)
    private val timeRe = Regex("""^время\s+(\d{1,2}:\d{2})\s*[-–—]\s*(\d{1,2}:\d{2})$""")
    private val batLowRe = Regex("""^заряд\s+(?:ниже|меньше|<)\s*(\d{1,3})\s*%?$""")
    private val batHighRe = Regex("""^заряд\s+(?:выше|больше|>)\s*(\d{1,3})\s*%?$""")
    private val btRe = Regex("""^(?:bluetooth|блютуз|блютус|блутуз)\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val appRe = Regex("""^приложение\s+(.+)$""")
    private val presetRe = Regex("""^(?:пресет|preset)\s+(\S+)$""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): Step {
        val s = raw.trim()
        delayRe.matchEntire(s)?.let {
            val n = it.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 1.0
            val unit = it.groupValues[2].lowercase()
            val ms = when {
                unit == "мс" || unit == "ms" -> n
                unit.startsWith("м") && unit != "мс" || unit == "m" -> n * 60_000.0
                else -> n * 1000.0
            }
            return Step.Delay(ms.toLong().coerceIn(0L, MAX_DELAY_MS))
        }
        guardRe.matchEntire(s)?.let { g ->
            val neg = g.groupValues[1].isNotBlank()
            val body = g.groupValues[2].trim().lowercase()
            val c: Cond? = when {
                timeRe.matches(body) -> timeRe.matchEntire(body)!!.let { Cond("time_between", it.groupValues[1] + "-" + it.groupValues[2], neg) }
                batLowRe.matches(body) -> Cond("battery_below", batLowRe.matchEntire(body)!!.groupValues[1], neg)
                batHighRe.matches(body) -> Cond("battery_above", batHighRe.matchEntire(body)!!.groupValues[1], neg)
                body == "заряжается" || body == "на зарядке" -> Cond("charging", "", neg)
                btRe.matches(body) -> {
                    val name = btRe.matchEntire(body)!!.groupValues[1].trim()
                    Cond("bt_connected", if (name.isBlank() || name == "любой") "*" else name, neg)
                }
                appRe.matches(body) -> Cond("app_active", appRe.matchEntire(body)!!.groupValues[1].trim(), neg)
                else -> null
            }
            if (c != null) return Step.Guard(c)
        }
        presetRe.matchEntire(s)?.let { return Step.PresetStep(it.groupValues[1].lowercase()) }
        return Step.Cmd(s)
    }

    /** Подсказка для редактора сценариев. */
    const val HELP = "Каждая строка — шаг. Пауза: «пауза 5с», «пауза 500мс», «пауза 2 мин». " +
        "Условие: «если время 22:00-07:00», «если заряд ниже 30», «если заряжается», «если bluetooth AirPods», «если приложение youtube» " +
        "(с «не» — наоборот). Пресет: «пресет game|night|music|road». Остальное — обычные голосовые команды."
}

/** Единая карточка автоматизации: сценарий из «Моих данных» или записанный голосом макрос. */
class Automation(
    val kind: String,
    val id: String,
    val name: String,
    val triggers: List<AutoTrigger>,
    val conds: List<Cond>,
    val steps: List<String>
)
