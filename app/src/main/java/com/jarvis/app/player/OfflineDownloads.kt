package com.jarvis.app.player

import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import com.jarvis.app.music.MultiSourceMusicRepository
import com.jarvis.app.music.MusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** Состояние офлайн-загрузки одного трека в UI. */
sealed interface OfflineState {
    /** Не скачан. */
    data object None : OfflineState

    /** Идёт загрузка. [progress] 0..1, либо -1, если размер файла заранее неизвестен. */
    data class Downloading(val progress: Float) : OfflineState

    /** Целиком лежит в офлайн-кэше. */
    data object Done : OfflineState
}

/** Значок кэша в большом плеере. */
sealed interface CacheBadgeState {
    data object None : CacheBadgeState
    data object LruCached : CacheBadgeState
    data class Downloading(val progress: Float) : CacheBadgeState
    data object OfflineDone : CacheBadgeState
}

/**
 * Скачивание треков в офлайн-кэш ([AudioCache.offline], без вытеснения).
 *
 * Трек скачивается тем же путём, каким его играет плеер: URI «jarvis-resolve://track…» → ленивое разрешение потока
 * (StreamResolver) → запись в кэш под ключом «jt:…» ([StreamResolver.cacheKeyOf]). Поэтому, когда трек скачан,
 * плеер находит его в кэше по тому же ключу и играет без сети и без поиска потока.
 *
 * Доступ по тарифу проверяет UI через TierGate.check(Feature.OFFLINE_DOWNLOAD) ДО вызова [download];
 * здесь проверки нет, чтобы уже скачанное играло и после окончания подписки.
 */
@OptIn(UnstableApi::class)
object OfflineDownloads {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = ConcurrentHashMap<String, Job>()
    private val writers = ConcurrentHashMap<String, CacheWriter>()

    /** Прогресс активных загрузок: id трека → 0..1 (или -1, если длина неизвестна). */
    private val progress = MutableStateFlow<Map<String, Float>>(emptyMap())

    private fun setProgress(id: String, p: Float?) {
        // не чаще шага в 1%: строки не перерисовываются на каждый чанк
        val old = progress.value[id]
        if (p != null && old != null && p < 1f && kotlin.math.abs(p - old) < 0.01f) return
        progress.value = if (p == null) progress.value - id else progress.value + (id to p)
    }

    /** Состояние трека для строки списка: перерисовывается только строка с изменившимся состоянием. */
    fun stateFlow(context: Context, id: String): Flow<OfflineState> {
        val repo = MultiSourceMusicRepository.get(context)
        return kotlinx.coroutines.flow.combine(repo.downloadedIds, progress) { done, prog ->
            val p = prog[id]
            when {
                p != null -> OfflineState.Downloading(p)
                id in done -> OfflineState.Done
                else -> OfflineState.None
            }
        }.distinctUntilChanged()
    }

    fun badgeStateFlow(context: Context, track: MusicTrack): Flow<CacheBadgeState> {
        val app = context.applicationContext
        val key = track.toJarvisTrack().streamUri?.let(StreamResolver::cacheKeyOf)
        // LRU не шлёт событий о завершении: опрашиваем раз в 2 с
        val lru = flow {
            while (true) {
                emit(key != null && AudioCache.isLruFullyCached(app, key))
                delay(2_000L)
            }
        }.flowOn(Dispatchers.IO)
        return kotlinx.coroutines.flow.combine(stateFlow(app, track.id), lru) { s, cached ->
            when (s) {
                is OfflineState.Downloading -> CacheBadgeState.Downloading(s.progress)
                OfflineState.Done -> CacheBadgeState.OfflineDone
                OfflineState.None -> if (cached) CacheBadgeState.LruCached else CacheBadgeState.None
            }
        }.distinctUntilChanged()
    }

    /** Удаляет все офлайн-загрузки. */
    suspend fun removeAll(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        writers.values.forEach { it.cancel() }
        active.values.forEach { it.cancel() }
        val repo = MultiSourceMusicRepository.get(app)
        for (t in repo.downloadedTracks()) {
            t.toJarvisTrack().streamUri?.let { AudioCache.evictOffline(app, StreamResolver.cacheKeyOf(it)) }
            repo.markDownloaded(t, 0L)
        }
    }

    fun isBusy(id: String): Boolean = active.containsKey(id)

    /** Запускает скачивание (повторный вызов для трека, который уже качается, ничего не делает). */
    fun download(context: Context, track: MusicTrack) {
        val app = context.applicationContext
        if (active.containsKey(track.id)) return
        val uri: Uri = track.toJarvisTrack().streamUri ?: return
        val key = StreamResolver.cacheKeyOf(uri)
        setProgress(track.id, 0f)
        val job = scope.launch {
            try {
                val repo = MultiSourceMusicRepository.get(app)
                val spec = DataSpec.Builder().setUri(uri).setKey(key).build()
                val writer = CacheWriter(
                    AudioCache.offlineWriterDataSource(app), spec, null
                ) { requestLength, bytesCached, _ ->
                    val p = if (requestLength > 0L && requestLength != C.LENGTH_UNSET.toLong()) {
                        (bytesCached.toFloat() / requestLength.toFloat()).coerceIn(0f, 1f)
                    } else {
                        -1f
                    }
                    setProgress(track.id, p)
                }
                writers[track.id] = writer
                writer.cache()
                repo.markDownloaded(track, System.currentTimeMillis())
                toast(app, "Скачано: ${track.title}")
            } catch (e: CancellationException) {
                AudioCache.evictOffline(app, key)
                throw e
            } catch (e: Exception) {
                // недокачанные байты не оставляем: «скачан» должно значить «целиком»
                runCatching { AudioCache.evictOffline(app, key) }
                toast(app, "Не удалось скачать: ${track.title}")
            } finally {
                writers.remove(track.id)
                active.remove(track.id)
                setProgress(track.id, null)
            }
        }
        active[track.id] = job
    }

    /** Отменяет текущую загрузку трека (если идёт). */
    fun cancel(track: MusicTrack) {
        writers[track.id]?.cancel()
        active[track.id]?.cancel()
    }

    /** Удаляет скачанный трек с диска и снимает отметку. */
    fun remove(context: Context, track: MusicTrack) {
        val app = context.applicationContext
        cancel(track)
        scope.launch {
            runCatching {
                val uri = track.toJarvisTrack().streamUri ?: return@runCatching
                AudioCache.evictOffline(app, StreamResolver.cacheKeyOf(uri))
                MultiSourceMusicRepository.get(app).markDownloaded(track, 0L)
            }
            toast(app, "Удалено из офлайна")
        }
    }

    /**
     * Сверка при старте: отметка «скачан» в Room без файла на диске (кэш почистили вручную) снимается,
     * чтобы значок не врал.
     */
    fun verify(context: Context) {
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val repo = MultiSourceMusicRepository.get(app)
                for (t in repo.downloadedTracks()) {
                    val key = StreamResolver.cacheKeyOf(t.toJarvisTrack().streamUri ?: continue)
                    if (!AudioCache.isOfflineCached(app, key)) repo.markDownloaded(t, 0L)
                }
            }
        }
    }

    private fun toast(app: Context, msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(app, msg, Toast.LENGTH_SHORT).show() }
    }
}
