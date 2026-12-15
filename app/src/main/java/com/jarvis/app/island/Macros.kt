package com.jarvis.app.island

import android.content.Context
import com.jarvis.app.v8.AutoTrigger
import com.jarvis.app.v8.Cond
import org.json.JSONArray
import org.json.JSONObject

/** Голосовые макросы: «запомни режим сна» → команды → «готово». Потом достаточно сказать «режим сна». */
object Macros {
    @Volatile var recordingName: String? = null
    private val buffer = ArrayList<String>()

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("birfort_macros", Context.MODE_PRIVATE)

    private fun load(ctx: Context): JSONObject = try {
        JSONObject(sp(ctx).getString("all", "{}") ?: "{}")
    } catch (_: Exception) {
        JSONObject()
    }

    fun names(ctx: Context): List<String> = load(ctx).keys().asSequence().toList()

    /** Все записанные макросы: имя → шаги. Шаги понимают паузы и условия (см. StepParser). */
    fun all(ctx: Context): Map<String, List<String>> {
        val o = load(ctx)
        val res = LinkedHashMap<String, List<String>>()
        for (k in o.keys()) {
            val arr = o.optJSONArray(k) ?: continue
            res[k] = List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        }
        return res
    }

    // v8.0: автозапуск по событиям и условия хранятся отдельно от самих шагов
    private fun loadAuto(ctx: Context): JSONObject = try {
        JSONObject(sp(ctx).getString("auto", "{}") ?: "{}")
    } catch (_: Exception) {
        JSONObject()
    }

    fun autoOf(ctx: Context, name: String): Pair<List<AutoTrigger>, List<Cond>> {
        val o = loadAuto(ctx).optJSONObject(name) ?: return emptyList<AutoTrigger>() to emptyList()
        return AutoTrigger.listFromJson(o.optJSONArray("auto")) to Cond.listFromJson(o.optJSONArray("conds"))
    }

    fun setAuto(ctx: Context, name: String, auto: List<AutoTrigger>, conds: List<Cond>) {
        val all = loadAuto(ctx)
        if (auto.isEmpty() && conds.isEmpty()) all.remove(name)
        else all.put(name, JSONObject().put("auto", AutoTrigger.listToJson(auto)).put("conds", Cond.listToJson(conds)))
        sp(ctx).edit().putString("auto", all.toString()).apply()
    }

    /** Макросы и их автозапуск одним JSON для резервной копии. */
    fun exportJson(ctx: Context): JSONObject = JSONObject().put("all", load(ctx)).put("auto", loadAuto(ctx))

    fun importJson(ctx: Context, o: JSONObject) {
        sp(ctx).edit()
            .putString("all", (o.optJSONObject("all") ?: JSONObject()).toString())
            .putString("auto", (o.optJSONObject("auto") ?: JSONObject()).toString())
            .apply()
    }

    fun start(name: String) {
        recordingName = name.trim()
        buffer.clear()
    }

    fun add(command: String) {
        if (command.isNotBlank()) buffer += command.trim()
    }

    /** Сохраняет запись, возвращает число шагов. */
    fun finish(ctx: Context): Int {
        val name = recordingName ?: return 0
        val all = load(ctx)
        all.put(name, JSONArray(buffer.toList()))
        sp(ctx).edit().putString("all", all.toString()).apply()
        val n = buffer.size
        recordingName = null
        buffer.clear()
        return n
    }

    fun cancel() {
        recordingName = null
        buffer.clear()
    }

    fun delete(ctx: Context, name: String): Boolean {
        val all = load(ctx)
        val key = all.keys().asSequence().firstOrNull { ContactResolver.score(name, it) >= 34 } ?: return false
        all.remove(key)
        val auto = loadAuto(ctx)
        auto.remove(key)
        sp(ctx).edit().putString("all", all.toString()).putString("auto", auto.toString()).apply()
        return true
    }

    /** Ищет сохранённый макрос по названию (нечётко). */
    fun find(ctx: Context, phrase: String): Pair<String, List<String>>? {
        val all = load(ctx)
        val cleaned = phrase.replace(Regex("""^(?:запусти|включи|активируй|выполни)\s+"""), "")
            .replace(Regex("""^(?:макрос|режим)\s+"""), "").trim()
        var best: String? = null
        var bestScore = 0
        for (k in all.keys()) {
            val s = maxOf(ContactResolver.score(cleaned, k), ContactResolver.score(phrase, k))
            if (s > bestScore) {
                bestScore = s
                best = k
            }
        }
        if (best == null || bestScore < 34) return null
        val arr = all.getJSONArray(best)
        return best to List(arr.length()) { arr.getString(it) }
    }
}
