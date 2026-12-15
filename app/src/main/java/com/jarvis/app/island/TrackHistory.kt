package com.jarvis.app.island

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Постоянная история распознанных треков внутри приложения. */
object TrackHistory {
    class Entry(val time: Long, val title: String, val artist: String, val link: String)

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("birfort_tracks", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Entry> = try {
        val arr = JSONArray(sp(ctx).getString("list", "[]") ?: "[]")
        List(arr.length()) {
            val o = arr.getJSONObject(it)
            Entry(o.optLong("t"), o.optString("title"), o.optString("artist"), o.optString("link"))
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun add(ctx: Context, title: String, artist: String, link: String) {
        val list = all(ctx).toMutableList()
        val now = System.currentTimeMillis()
        val top = list.firstOrNull()
        if (top != null && top.title == title && top.artist == artist && now - top.time < 60_000L) return
        list.add(0, Entry(now, title, artist, link))
        val arr = JSONArray()
        for (e in list.take(300)) {
            arr.put(JSONObject().put("t", e.time).put("title", e.title).put("artist", e.artist).put("link", e.link))
        }
        sp(ctx).edit().putString("list", arr.toString()).apply()
    }

    fun clear(ctx: Context) {
        sp(ctx).edit().remove("list").apply()
    }
}
