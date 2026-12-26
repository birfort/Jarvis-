package com.jarvis.app.island

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Локальная история сообщений. noBackupFilesDir: не уезжает даже в облачный бэкап. */
object BlackBox {
    data class Entry(val key: String, val app: String, val title: String, val text: String, val at: Long, val gone: Boolean)

    private val io = Executors.newSingleThreadExecutor()
    private val otp = Regex("(?<!\\d)(\\d[ -]?){3,7}\\d(?!\\d)")
    private val otpMarker = Regex("код|code|otp|pin|парол|подтвер|cvv|2fa|sms", RegexOption.IGNORE_CASE)
    private val defaults = "bank,sber,tinkoff,monobank,privat24,paypal,wallet,authenticator,password,bitwarden,lastpass,keepass"

    private fun prefs(c: Context) = c.getSharedPreferences("black_box", Context.MODE_PRIVATE)
    private fun file(c: Context) = File(c.noBackupFilesDir, "black_box.json")

    fun enabled(c: Context) = prefs(c).getBoolean("on", false)
    fun setEnabled(c: Context, v: Boolean) = prefs(c).edit().putBoolean("on", v).apply()
    fun excluded(c: Context): String = prefs(c).getString("excluded", defaults) ?: defaults
    fun setExcluded(c: Context, v: String) = prefs(c).edit().putString("excluded", v).apply()

    private fun blocked(c: Context, pkg: String) =
        excluded(c).split(',').any { it.isNotBlank() && pkg.contains(it.trim(), ignoreCase = true) }

    @Synchronized
    fun load(c: Context): List<Entry> = runCatching {
        val a = JSONArray(file(c).readText())
        val min = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        (0 until a.length()).map { a.getJSONObject(it) }
            .map { Entry(it.getString("k"), it.getString("p"), it.getString("t"), it.getString("x"), it.getLong("a"), it.getBoolean("g")) }
            .filter { it.at >= min }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun save(c: Context, list: List<Entry>) {
        val a = JSONArray()
        list.takeLast(200).forEach {
            a.put(JSONObject().put("k", it.key).put("p", it.app).put("t", it.title).put("x", it.text).put("a", it.at).put("g", it.gone))
        }
        runCatching { file(c).writeText(a.toString()) }
    }

    fun add(c: Context, key: String, pkg: String, title: String, text: String) {
        val app = c.applicationContext
        io.execute {
            if (!enabled(app) || text.isBlank() || blocked(app, pkg) || (otpMarker.containsMatchIn("$title $text") && otp.containsMatchIn("$title $text"))) return@execute
            val list = load(app)
            if (list.any { it.key == key && it.text == text }) return@execute
            save(app, list + Entry(key, pkg, title, text, System.currentTimeMillis(), false))
        }
    }

    /** Убрали меньше чем за минуту: возможно, отозвали (или ты сам смахнул). */
    fun removed(key: String, c: Context?) {
        val app = c?.applicationContext ?: return
        io.execute {
            if (!enabled(app)) return@execute
            val now = System.currentTimeMillis()
            save(app, load(app).map { if (it.key == key && now - it.at < 60_000) it.copy(gone = true) else it })
        }
    }

    fun clear(c: Context) {
        val app = c.applicationContext
        io.execute { file(app).delete() }
    }
}
