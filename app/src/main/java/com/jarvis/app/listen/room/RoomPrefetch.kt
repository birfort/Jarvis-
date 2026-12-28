package com.jarvis.app.listen.room

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import com.jarvis.app.player.AudioCache
import com.jarvis.app.player.StreamResolver
import com.jarvis.app.v101.JarvisTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Заранее находит поток следующего трека и кладёт его начало в дисковый кэш плеера. */
@OptIn(UnstableApi::class)
internal object RoomPrefetch {
    private const val HEAD_BYTES = 768L * 1024L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var writer: CacheWriter? = null
    @Volatile private var done: String? = null
    private var wanted: String? = null

    fun prefetch(ctx: Context, track: JarvisTrack) {
        if (track.id == done || (track.id == wanted && job?.isActive == true)) return
        cancel()
        wanted = track.id
        val app = ctx.applicationContext
        // тот же URI и ключ, что у плеера (см. JarvisAudioPlayer.toMediaItem)
        val uri = track.streamUri ?: StreamResolver.metaUri(track.id, track.artist, track.title)
        if (!StreamResolver.isResolveUri(uri)) return
        job = scope.launch {
            runCatching {
                val key = StreamResolver.cacheKeyOf(uri)
                if (!AudioCache.isOfflineCached(app, key)) {
                    val source = AudioCache.prefetchDataSource(app)
                    StreamResolver.resolveBlocking(uri)
                    val spec = DataSpec.Builder().setUri(uri).setKey(key).setLength(HEAD_BYTES).build()
                    CacheWriter(source, spec, null, null).also { writer = it }.cache()
                }
                done = track.id
            }
        }
    }

    fun cancel() {
        writer?.cancel()
        writer = null
        job?.cancel()
        wanted = null
    }
}
