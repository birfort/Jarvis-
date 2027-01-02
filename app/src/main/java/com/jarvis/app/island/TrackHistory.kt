package com.jarvis.app.island

import android.content.Context
import com.jarvis.app.music.LibrarySync
import org.json.JSONArray
import org.json.JSONObject

/**
 * Постоянная история треков внутри приложения (старое хранилище профиля, SharedPreferences «birfort_tracks»).
 *
 * Теперь она синхронизируется с Room-каталогом (MusicDb) через [LibrarySync]: запись, добавленная здесь, сразу попадает
 * в новую вкладку «История», а прослушивания из каталога зеркалятся сюда. Методы с суффиксом Mirrored вызывает только
 * сама синхронизация — они не запускают обратную запись, поэтому цикла нет.
 */
object TrackHistory {
    class Entry(val time: Long, val title: String, val artist: String, val link: String)

    private const val MAX_ENTRIES = 300

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("birfort_tracks", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Entry> = try {
        val arr = JSONArray(sp(ctx).getString("list", "[]") ?: "[]")
        (0 until arr.length()).mapNotNull {
            val o = arr.optJSONObject(it)
            val title = o?.optString("title").orEmpty()
            if (o == null || title.isBlank()) {
                android.util.Log.w("TrackHistory", "битая запись #$it пропущена")
                null
            } else Entry(o.optLong("t"), title, o.optString("artist"), o.optString("link"))
        }
    } catch (e: Exception) {
        android.util.Log.e("TrackHistory", "история не читается", e)
        emptyList()
    }

    private fun save(ctx: Context, list: List<Entry>) {
        val arr = JSONArray()
        for (e in list.take(MAX_ENTRIES)) {
            arr.put(JSONObject().put("t", e.time).put("title", e.title).put("artist", e.artist).put("link", e.link))
        }
        sp(ctx).edit().putString("list", arr.toString()).apply()
    }

    /** Добавляет запись. Подряд идущий повтор того же трека в течение минуты не дублируется. true — запись добавлена. */
    @Synchronized
    private fun addInternal(ctx: Context, title: String, artist: String, link: String, now: Long): Boolean {
        val list = all(ctx).toMutableList()
        val top = list.firstOrNull()
        if (top != null && top.title == title && top.artist == artist && now - top.time < 60_000L) return false
        list.add(0, Entry(now, title, artist, link))
        save(ctx, list)
        return true
    }

    fun add(ctx: Context, title: String, artist: String, link: String) {
        val now = System.currentTimeMillis()
        if (addInternal(ctx, title, artist, link, now)) LibrarySync.onLegacyHistoryAdded(ctx, title, artist, now)
    }

    fun clear(ctx: Context) {
        sp(ctx).edit().remove("list").apply()
        LibrarySync.onLegacyHistoryCleared(ctx)
    }

    /** Убирает все записи об одном треке (ключ — «артист|название» без учёта регистра). */
    @Synchronized
    fun remove(ctx: Context, title: String, artist: String) {
        val key = "${artist.lowercase()}|${title.lowercase()}"
        val left = all(ctx).filter { "${it.artist.lowercase()}|${it.title.lowercase()}" != key }
        save(ctx, left)
        LibrarySync.onLegacyHistoryRemoved(ctx, title, artist)
    }

    // ── вызываются только из LibrarySync: без обратной записи ──

    @Synchronized
    internal fun addMirrored(ctx: Context, title: String, artist: String, now: Long) {
        addInternal(ctx, title, artist, "", now)
    }

    @Synchronized
    internal fun clearMirrored(ctx: Context) {
        sp(ctx).edit().remove("list").apply()
    }

    @Synchronized
    internal fun removeMirrored(ctx: Context, title: String, artist: String) {
        val key = "${artist.lowercase()}|${title.lowercase()}"
        save(ctx, all(ctx).filter { "${it.artist.lowercase()}|${it.title.lowercase()}" != key })
    }

    /** Подмешивает записи, которых ещё нет (совпадение по треку и времени), и сортирует от новых к старым. */
    @Synchronized
    internal fun mergeMirrored(ctx: Context, extra: List<Entry>) {
        if (extra.isEmpty()) return
        val have = all(ctx)
        val seen = HashSet<String>(have.size * 2)
        have.forEach { seen.add("${it.time}|${it.artist.lowercase()}|${it.title.lowercase()}") }
        val merged = have.toMutableList()
        for (e in extra) if (seen.add("${e.time}|${e.artist.lowercase()}|${e.title.lowercase()}")) merged.add(e)
        save(ctx, merged.sortedByDescending { it.time })
    }
}
