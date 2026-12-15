package com.jarvis.app.v8

import android.os.Handler
import android.os.Looper
import com.jarvis.app.JarvisApp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Журнал выполнения сценариев: последние 60 записей, переживает перезапуск. */
object MacroLog {
    class Entry(val at: Long, val scenario: String, val text: String, val ok: Boolean) {
        fun line(): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(at)) + "  " + scenario + ": " + text
    }

    private const val KEY = "macro_log"
    private const val MAX = 60
    private val entries = ArrayList<Entry>()
    private var app: JarvisApp? = null
    private var loaded = false
    private val main = Handler(Looper.getMainLooper())
    private var saveQueued = false

    fun init(a: JarvisApp) {
        app = a
    }

    @Synchronized
    private fun ensure() {
        if (loaded) return
        loaded = true
        val raw = app?.prefs?.rawString(KEY, "").orEmpty()
        if (raw.isBlank()) return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                entries += Entry(o.optLong("at"), o.optString("s"), o.optString("t"), o.optBoolean("ok", true))
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun add(scenario: String, text: String, ok: Boolean = true) {
        ensure()
        entries += Entry(System.currentTimeMillis(), scenario, text.take(160), ok)
        while (entries.size > MAX) entries.removeAt(0)
        scheduleSave()
    }

    @Synchronized
    fun recent(n: Int = 30): List<Entry> {
        ensure()
        return entries.takeLast(n).reversed()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        scheduleSave()
    }

    // запись на диск не чаще раза в 1,5 с: журнал не должен нагружать фон
    private fun scheduleSave() {
        if (saveQueued) return
        saveQueued = true
        main.postDelayed({
            saveQueued = false
            val a = app ?: return@postDelayed
            val arr = JSONArray()
            synchronized(this) {
                entries.forEach { arr.put(JSONObject().put("at", it.at).put("s", it.scenario).put("t", it.text).put("ok", it.ok)) }
            }
            a.prefs.setRawString(KEY, arr.toString())
        }, 1500L)
    }
}
