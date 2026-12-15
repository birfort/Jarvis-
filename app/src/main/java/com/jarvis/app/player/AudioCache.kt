package com.jarvis.app.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.File
import java.io.IOException

/**
 * Дисковый кэш аудио (SimpleCache, LRU, 250 МБ в cacheDir/audio_cache) и вся цепочка источников данных плеера.
 *
 * Цепочка для сетевых данных:
 *   DefaultDataSource ─ content://, file:// идут напрямую (не кэшируются)
 *        └─ CacheRouter ─ треки из библиотеки/истории и прямые ссылки на аудио → CacheDataSource
 *                       └ всё остальное (интернет-радио без расширения) → без кэша, чтобы бесконечный поток не забил диск
 *   CacheDataSource ─ ключ кэша стабильный: «jt:артист|название» (см. StreamResolver.cacheKeyOf)
 *        └─ ResolvingDataSource ─ ленивая подстановка настоящей ссылки (NewPipe / Audius)
 *             └─ OkHttpDataSource ─ User-Agent, редиректы, общий клиент MediaHttp
 *
 * Кэш стоит СНАРУЖИ от разрешения ссылки: если трек уже целиком на диске, сеть и поиск потока не нужны вообще,
 * поэтому прослушанные треки стартуют мгновенно и играют офлайн. Подписанные ссылки YouTube живут несколько часов,
 * а ключ кэша от них не зависит.
 *
 * Чтобы в одном ключе не смешались байты разных потоков (другое видео, другой формат), выбранный поток «закрепляется»
 * в метаданных самого кэша (см. [pinOf]/[setPin]) и при следующем запуске разрешается точно таким же.
 */
@UnstableApi
object AudioCache {

    const val MAX_BYTES: Long = 250L * 1024L * 1024L
    private const val DIR_NAME = "audio_cache"
    private const val META_PIN = "jarvis.pin"

    @Volatile
    private var cache: SimpleCache? = null

    /** Единственный SimpleCache на процесс (два экземпляра на одну папку запрещены). Создаётся лениво, вне главного потока. */
    fun get(context: Context): SimpleCache {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val app = context.applicationContext
            val dir = File(app.cacheDir, DIR_NAME).apply { mkdirs() }
            val created = SimpleCache(dir, LeastRecentlyUsedCacheEvictor(MAX_BYTES), StandaloneDatabaseProvider(app))
            cache = created
            return created
        }
    }

    /** Закреплённый поток для ключа («yt|url|M4A|128», «audius|id») или null. */
    fun pinOf(key: String): String? = try {
        cache?.getContentMetadata(key)?.get(META_PIN, null as String?)?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    fun setPin(key: String, pin: String) {
        try {
            cache?.applyContentMetadataMutations(key, ContentMetadataMutations().set(META_PIN, pin))
        } catch (_: Exception) {
        }
    }

    /** Удаляет из кэша всё, что накоплено под ключом. */
    fun evict(key: String) {
        try {
            cache?.removeResource(key)
        } catch (_: Exception) {
        }
    }

    /** Занятое кэшем место в байтах (для экрана настроек). */
    fun usedBytes(): Long = try { cache?.cacheSpace ?: 0L } catch (_: Exception) { 0L }

    /** Полная очистка кэша (кнопка «Очистить кэш музыки»). */
    fun clear() {
        val c = cache ?: return
        try {
            for (key in c.keys.toList()) c.removeResource(key)
        } catch (_: Exception) {
        }
    }

    /** Готовая фабрика источников данных для DefaultMediaSourceFactory. */
    fun dataSourceFactory(context: Context): DataSource.Factory {
        val app = context.applicationContext

        val okHttp = OkHttpDataSource.Factory(MediaHttp.client).setUserAgent(MediaHttp.USER_AGENT)

        val resolving = ResolvingDataSource.Factory(okHttp, ResolvingDataSource.Resolver { spec ->
            if (StreamResolver.isResolveUri(spec.uri)) {
                val stream = StreamResolver.resolveBlocking(spec.uri)
                var out = spec.withUri(Uri.parse(stream.url))
                // googlevideo привязывает ссылку к клиенту (ANDROID / IOS): User-Agent должен совпасть, иначе 403
                val ua = stream.userAgent
                if (!ua.isNullOrBlank()) out = out.withAdditionalHeaders(mapOf("User-Agent" to ua))
                out
            } else {
                spec
            }
        })

        return DefaultDataSource.Factory(app, DataSource.Factory {
            val cached = CacheDataSource.Factory()
                .setCache(get(app))
                .setUpstreamDataSourceFactory(resolving)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            CacheRouter(cached, resolving.createDataSource())
        })
    }

    /** Решает на open(): кэшировать ли этот запрос. Один экземпляр обслуживает один поток загрузки. */
    private class CacheRouter(
        private val cached: DataSource,
        private val plain: DataSource
    ) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            cached.addTransferListener(transferListener)
            plain.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val target = if (StreamResolver.isCacheable(dataSpec.uri)) cached else plain
            active = target
            return target.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val source = active ?: throw IOException("DataSource не открыт")
            return source.read(buffer, offset, length)
        }

        override fun getUri(): Uri? = active?.uri

        override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()

        override fun close() {
            try {
                active?.close()
            } finally {
                active = null
            }
        }
    }
}
