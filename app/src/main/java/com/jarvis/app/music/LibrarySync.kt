package com.jarvis.app.music

import android.util.Log
import android.content.Context
import com.jarvis.app.island.TrackHistory
import com.jarvis.app.ui.dotify.SystemMediaBridge
import com.jarvis.app.ui.dotify.loadLikedTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Единая библиотека: мост между старым хранилищем профиля и Room-каталогом (MusicDb).
 *
 * Старое хранилище:
 *  - лайки и реакции: SharedPreferences «dotify_likes» («like:артист|название», «meta:…», «dis:like:…»);
 *  - история: TrackHistory («birfort_tracks»).
 * Новое: таблица tracks в MusicDb (библиотека, история, счётчики, реакции, офлайн).
 *
 * Как это работает:
 *  1. При старте ([start]) один раз переносится всё, что накоплено в обоих хранилищах, в обе стороны.
 *     Дальше при каждом старте подтягиваются только лайки, о которых Room вообще не знает (например, поставленные,
 *     пока приложение было остановлено): если пользователь убрал трек из новой библиотеки, он не «воскреснет».
 *  2. Дальше каждое действие отражается в обоих хранилищах сразу:
 *     лайк/дизлайк в плеере, острове, мини-плеере или в Библиотеке → [onLegacyLike]/[onLegacyFlag]/[mirrorLike]/[mirrorDislike];
 *     запись истории → [onLegacyHistoryAdded]/[mirrorHistoryPlay]; очистка и удаление — аналогично.
 *  3. Обратной «петли» нет: пока идёт зеркальная запись, хуки другой стороны молчат ([mirroring]).
 *
 * Ключ трека — «артист|название» в нижнем регистре ([likeKeyOf]); у старых треков нет площадки, они живут в Room как
 * источник LOCAL, а когда тот же трек появляется в каталоге «по-настоящему», запись сливается с ним (см. MusicDao.absorbLocal).
 */
object LibrarySync {

    private const val LIKES_PREFS = "dotify_likes"
    private const val SYNC_PREFS = "jarvis_music_sync"
    private const val KEY_IMPORTED = "legacy_import_v1"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _ready = MutableStateFlow(false)

    /** false, пока идёт первый перенос: экраны показывают скелет, а не «Библиотека пуста». */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    @Volatile
    private var started = false

    private val mirroring = object : ThreadLocal<Boolean>() {
        override fun initialValue() = false
    }

    private inline fun <T> mirrorWrite(block: () -> T): T {
        mirroring.set(true)
        try {
            return block()
        } finally {
            mirroring.set(false)
        }
    }

    private fun dao(ctx: Context) = MusicDb.get(ctx.applicationContext).music()

    // ───────────────────────── запуск ─────────────────────────

    /** Идемпотентно: можно звать откуда угодно (репозиторий, ViewModel). Работает в фоне. */
    fun start(ctx: Context) {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
        }
        val app = ctx.applicationContext
        scope.launch {
            try {
                runSync(app)
            } catch (e: Exception) {
                // синхронизация — «лучшее из возможного»: сбой не должен ломать экраны
                Log.e(TAG, "перенос библиотеки прерван, повторится при следующем запуске", e)
            } finally {
                _ready.value = true
            }
        }
    }

    private const val TAG = "LibrarySync"

    /** Одна запись: ошибка логируется и не останавливает остальные. */
    private inline fun safely(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "пропущена запись: $what", e)
        }
    }

    private fun runSync(app: Context) {
        val dao = dao(app)
        val sync = app.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE)
        val firstRun = !sync.getBoolean(KEY_IMPORTED, false)
        val now = System.currentTimeMillis()

        // 0) строки, которые появились до миграции схемы и остались без ключа
        for (row in dao.withoutKey()) safely("ключ ${row.id}") { dao.setKey(row.id, likeKeyOf(row.artist, row.title)) }

        mirrorWrite {
            // 1) старые лайки → Room
            for (e in loadLikedTracks(app)) {
                safely("лайк ${e.artist} — ${e.title}") {
                    if (firstRun || dao.preferredByKey(likeKeyOf(e.artist, e.title)) == null) {
                        dao.likeByKey(e.artist, e.title, true, if (e.timestamp > 0L) e.timestamp else now)
                    }
                }
            }

            // 2) старые «не нравится» → Room
            val likes = app.getSharedPreferences(LIKES_PREFS, Context.MODE_PRIVATE)
            val all = try { likes.all } catch (_: Exception) { emptyMap<String, Any?>() }
            for ((k, v) in all) {
                if (!k.startsWith("dis:like:") || v != true) continue
                val raw = k.removePrefix("dis:like:")
                val sep = raw.indexOf('|')
                if (sep < 0) continue
                safely("дизлайк $raw") { dao.dislikeByKey(raw.substring(0, sep), raw.substring(sep + 1), true) }
            }

            // 3) старая история → Room (счётчик и время; уже накопленное не уменьшается)
            val legacy = TrackHistory.all(app)
            val byKey = LinkedHashMap<String, MutableList<TrackHistory.Entry>>()
            for (e in legacy) byKey.getOrPut(likeKeyOf(e.artist, e.title)) { ArrayList() }.add(e)
            for ((_, list) in byKey) {
                val first = list.first()
                safely("история ${first.title}") { dao.mergeHistory(first.artist, first.title, list.maxOf { it.time }, list.size) }
            }

            if (firstRun) {
                // 4) Room → старое хранилище: библиотека
                for (row in dao.libraryNow()) {
                    safely("обратный лайк ${row.title}") {
                        // сравнение с true вместо getBoolean: значение чужого типа не уронит перенос
                        val liked = all["like:${likeKeyOf(row.artist, row.title)}"] == true
                        if (!liked) SystemMediaBridge.setLikedTrack(app, row.artist, row.title, true)
                    }
                }
                // 5) Room → старое хранилище: история (последние 300)
                val extra = dao.historyNow(300).map { TrackHistory.Entry(it.lastPlayedAt, it.title, it.artist, "") }
                TrackHistory.mergeMirrored(app, extra)
                sync.edit().putBoolean(KEY_IMPORTED, true).apply()
            }
        }
    }

    // ───────────────────────── старое хранилище → Room ─────────────────────────

    /** Лайк/снятие лайка в старом хранилище (плеер, остров, мини-плеер, старая шторка). Вызывается из setLikedTrack. */
    fun onLegacyLike(ctx: Context, artist: String, title: String, liked: Boolean) {
        if (mirroring.get() == true) return
        val app = ctx.applicationContext
        val at = System.currentTimeMillis()
        scope.launch { runCatching { dao(app).likeByKey(artist, title, liked, at) } }
    }

    /** Флаг в старом хранилище: «dis» (не нравится) переносится в Room, «done» остаётся локальным. */
    fun onLegacyFlag(ctx: Context, artist: String, title: String, kind: String, value: Boolean) {
        if (mirroring.get() == true || kind != "dis") return
        val app = ctx.applicationContext
        scope.launch { runCatching { dao(app).dislikeByKey(artist, title, value) } }
    }

    fun onLegacyHistoryAdded(ctx: Context, title: String, artist: String, time: Long) {
        if (mirroring.get() == true) return
        val app = ctx.applicationContext
        scope.launch { runCatching { dao(app).registerPlayStart(localEntity(artist, title), time) } }
    }

    fun onLegacyHistoryCleared(ctx: Context) {
        if (mirroring.get() == true) return
        val app = ctx.applicationContext
        scope.launch { runCatching { dao(app).clearHistory() } }
    }

    fun onLegacyHistoryRemoved(ctx: Context, title: String, artist: String) {
        if (mirroring.get() == true) return
        val app = ctx.applicationContext
        scope.launch { runCatching { dao(app).removeFromHistoryByKey(likeKeyOf(artist, title)) } }
    }

    // ───────────────────────── Room → старое хранилище ─────────────────────────

    /**
     * Лайк из новой библиотеки: пишем в «dotify_likes» и сразу обновляем сердечко текущего трека в плеере/острове
     * (через setLikedTrack). Вызывать на фоновом потоке.
     */
    fun mirrorLike(ctx: Context, artist: String, title: String, liked: Boolean) {
        mirrorWrite { SystemMediaBridge.setLikedTrack(ctx.applicationContext, artist, title, liked) }
    }

    fun mirrorDislike(ctx: Context, artist: String, title: String, disliked: Boolean) {
        val prefs = ctx.applicationContext.getSharedPreferences(LIKES_PREFS, Context.MODE_PRIVATE)
        val key = "dis:like:${likeKeyOf(artist, title)}"
        try {
            if (disliked) prefs.edit().putBoolean(key, true).apply() else prefs.edit().remove(key).apply()
        } catch (_: Exception) {
        }
    }

    fun mirrorHistoryPlay(ctx: Context, title: String, artist: String, time: Long) {
        mirrorWrite { TrackHistory.addMirrored(ctx.applicationContext, title, artist, time) }
    }

    fun mirrorHistoryCleared(ctx: Context) {
        mirrorWrite { TrackHistory.clearMirrored(ctx.applicationContext) }
    }

    fun mirrorHistoryRemoved(ctx: Context, title: String, artist: String) {
        mirrorWrite { TrackHistory.removeMirrored(ctx.applicationContext, title, artist) }
    }
}
