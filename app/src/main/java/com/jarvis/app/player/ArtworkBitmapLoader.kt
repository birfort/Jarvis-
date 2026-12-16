package com.jarvis.app.player

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.jarvis.app.ui.dotify.TrackArtworkCache
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Псевдо-адрес обложки для треков, у которых каталог не дал URL (трек из истории, «включи Артист Название»).
 * Кладётся в MediaMetadata.artworkUri, а [ArtworkBitmapLoader] превращает его в картинку через iTunes/Deezer.
 */
object ArtworkUris {
    const val SCHEME = "jarvis-art"

    fun fallback(artist: String, title: String): Uri =
        Uri.Builder().scheme(SCHEME).authority("cover")
            .appendQueryParameter("artist", artist)
            .appendQueryParameter("title", title)
            .build()

    fun isFallback(uri: Uri): Boolean = uri.scheme == SCHEME
}

/**
 * BitmapLoader для MediaSession: обложки в уведомлении-плеере, на экране блокировки и в Dynamic Island
 * (остров читает METADATA_KEY_ALBUM_ART системной сессии) берутся из того же кэша [MediaHttp.Artwork], что и UI.
 *
 * Стандартный загрузчик Media3 качает картинку своим клиентом без нормального User-Agent: CDN YouTube / Яндекс / Deezer
 * резали такие запросы, и в шторке оставалась стандартная нота. Здесь запрос идёт через общий OkHttp-клиент
 * (UA, редиректы, Referer-повтор), а уже загруженная в поиске обложка берётся из памяти мгновенно.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class ArtworkBitmapLoader(context: Context) : BitmapLoader {

    private val app = context.applicationContext
    private val executor = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2))

    override fun supportsMimeType(mimeType: String): Boolean =
        mimeType.startsWith("image/") && !mimeType.contains("svg")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        executor.submit(Callable {
            MediaHttp.Artwork.decode(data) ?: throw IOException("Не удалось декодировать обложку")
        })

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        executor.submit(Callable {
            val bmp = if (ArtworkUris.isFallback(uri)) {
                val artist = uri.getQueryParameter("artist").orEmpty()
                val title = uri.getQueryParameter("title").orEmpty()
                JarvisArtworkSync.byMeta(app, artist, title)
            } else {
                MediaHttp.Artwork.loadBlocking(uri.toString())
            }
            bmp ?: throw IOException("Обложка недоступна: $uri")
        })
}

/** Блокирующие обёртки для потоков Media3 (они не корутины). */
internal object JarvisArtworkSync {
    fun byMeta(ctx: Context, artist: String, title: String): Bitmap? =
        TrackArtworkCache.peek(artist, title) ?: runBlocking { TrackArtworkCache.get(ctx, artist, title) }
}
