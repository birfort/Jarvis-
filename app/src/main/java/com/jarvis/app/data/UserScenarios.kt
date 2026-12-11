package com.jarvis.app.data

import com.jarvis.app.v8.AutoTrigger
import com.jarvis.app.v8.Cond
import org.json.JSONArray
import org.json.JSONObject

/**
 * Сценарий «Триггер → Условие → Действия» (v8.0).
 * triggers — голосовые фразы запуска; auto — системные события автозапуска; conditions — проверки перед стартом;
 * steps — строки-шаги (команды, «пауза 5с», «если заряд ниже 30», «пресет night»); quick — кнопка в QuickPanel Острова.
 */
class UserScenario(
    val id: String,
    val name: String,
    val triggers: List<String>,
    val steps: List<String>,
    val auto: List<AutoTrigger> = emptyList(),
    val conditions: List<Cond> = emptyList(),
    val quick: Boolean = false
)

object UserScenarios {
    private const val KEY = "user_scenarios"

    private fun defaults(): List<UserScenario> = listOf(
        UserScenario("studio", "студия", listOf("студия", "студийный"), listOf("включи не беспокоить", "громкость 25", "яркость 35")),
        UserScenario("work", "работа", listOf("работа", "рабочий"), listOf("включи не беспокоить", "громкость 15")),
        UserScenario("free", "свободен", listOf("свободен", "отбой"), listOf("выключи не беспокоить", "громкость 50"))
    )

    private fun toList(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
    }

    fun list(prefs: UserPrefs): List<UserScenario> {
        val raw = prefs.rawString(KEY, "")
        if (raw.isBlank()) return defaults()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                UserScenario(
                    o.optString("id"), o.optString("name"), toList(o.optJSONArray("triggers")), toList(o.optJSONArray("steps")),
                    AutoTrigger.listFromJson(o.optJSONArray("auto")), Cond.listFromJson(o.optJSONArray("conds")), o.optBoolean("quick", false)
                )
            }
        } catch (_: Exception) {
            defaults()
        }
    }

    private fun save(prefs: UserPrefs, items: List<UserScenario>) {
        val arr = JSONArray()
        for (s in items) {
            arr.put(
                JSONObject().put("id", s.id).put("name", s.name)
                    .put("triggers", JSONArray(s.triggers)).put("steps", JSONArray(s.steps))
                    .put("auto", AutoTrigger.listToJson(s.auto)).put("conds", Cond.listToJson(s.conditions))
                    .put("quick", s.quick)
            )
        }
        prefs.setRawString(KEY, arr.toString())
    }

    /** Полная запись цепочки из редактора v8.0. Существующий сценарий с тем же id заменяется. */
    fun upsert(prefs: UserPrefs, sc: UserScenario): Boolean {
        val name = sc.name.trim().lowercase()
        if (name.isEmpty() || sc.steps.none { it.isNotBlank() }) return false
        val items = list(prefs).filter { it.id != sc.id && !it.name.equals(name, ignoreCase = true) }.toMutableList()
        items.add(
            UserScenario(
                sc.id.ifBlank { System.currentTimeMillis().toString() }, name,
                sc.triggers.ifEmpty { listOf(name) }, sc.steps.map { it.trim() }.filter { it.isNotEmpty() },
                sc.auto, sc.conditions, sc.quick
            )
        )
        save(prefs, items)
        return true
    }

    fun setQuick(prefs: UserPrefs, id: String, on: Boolean) {
        save(
            prefs,
            list(prefs).map { if (it.id == id) UserScenario(it.id, it.name, it.triggers, it.steps, it.auto, it.conditions, on) else it }
        )
    }

    fun byId(prefs: UserPrefs, id: String): UserScenario? = list(prefs).firstOrNull { it.id == id }

    /** Сырой JSON для резервной копии. */
    fun exportRaw(prefs: UserPrefs): String = prefs.rawString(KEY, "")

    fun importRaw(prefs: UserPrefs, raw: String) {
        prefs.setRawString(KEY, raw)
    }

    fun add(prefs: UserPrefs, name: String, stepsText: String): Boolean {
        val n = name.trim().lowercase()
        val steps = stepsText.split("\n", ";").map { it.trim() }.filter { it.isNotEmpty() }
        if (n.isEmpty() || steps.isEmpty()) return false
        val items = list(prefs).filter { !it.name.equals(n, ignoreCase = true) }.toMutableList()
        items.add(UserScenario(System.currentTimeMillis().toString(), n, listOf(n), steps))
        save(prefs, items)
        return true
    }

    fun remove(prefs: UserPrefs, id: String) {
        save(prefs, list(prefs).filter { it.id != id })
    }

    fun find(prefs: UserPrefs, query: String): UserScenario? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val items = list(prefs)
        return items.firstOrNull { it.name == q }
            ?: items.firstOrNull { s -> s.triggers.any { it == q } }
            ?: items.firstOrNull { it.name.contains(q) || q.contains(it.name) }
    }
}
