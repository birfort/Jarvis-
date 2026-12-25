package com.jarvis.app.ui.dotify

import android.graphics.RadialGradient
import android.content.Context
import android.graphics.*
import android.net.Uri
import com.jarvis.app.player.JarvisArtwork
import com.jarvis.app.player.MediaHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import kotlin.math.abs

/** Картинки для «Итогов года»: обложки, фото артистов и нарисованная замена. Всегда software-битмапы. */
internal object RecapArt {

    fun trackKey(t: YearTrackStat) = "t:" + (t.artist + "|" + t.title).lowercase()
    fun artistKey(name: String) = "a:" + name.lowercase()

    suspend fun track(ctx: Context, t: YearTrackStat): Bitmap? = cached(ctx, trackKey(t)) {
        val url = t.coverUrl?.trim().orEmpty()
        when {
            url.startsWith("content://") || url.startsWith("file://") || url.startsWith("/") ->
                local(ctx, url) ?: JarvisArtwork.load(ctx, null, t.artist, t.title)
            url.startsWith("http") || url.startsWith("//") -> JarvisArtwork.load(ctx, url, t.artist, t.title)
            else -> JarvisArtwork.load(ctx, null, t.artist, t.title)
        }
    }

    /** Фото из Deezer только при точном совпадении имени: чужое лицо хуже монограммы. */
    suspend fun artist(ctx: Context, name: String): Bitmap? = cached(ctx, artistKey(name)) {
        val q = URLEncoder.encode(name.trim(), "UTF-8")
        val json = MediaHttp.getText("https://api.deezer.com/search/artist?q=$q&limit=5") ?: return@cached null
        val list = JSONObject(json).optJSONArray("data") ?: return@cached null
        val url = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .firstOrNull { it.optString("name").equals(name.trim(), ignoreCase = true) }
            ?.optString("picture_big").orEmpty()
        // "/artist//" — серый силуэт Deezer вместо фото
        if (url.isBlank() || url.contains("/artist//")) null
        else MediaHttp.getImageBytes(url)?.let { MediaHttp.Artwork.decode(it) }
    }

    private suspend fun cached(ctx: Context, key: String, load: suspend () -> Bitmap?): Bitmap? =
        withContext(Dispatchers.IO) {
            val name = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
                .joinToString("") { "%02x".format(it) }
            val file = File(File(ctx.cacheDir, "recap_art"), "$name.jpg")
            if (file.isFile) BitmapFactory.decodeFile(file.path)?.let { return@withContext it }
            val bmp = withTimeoutOrNull(15_000L) { runCatching { load() }.getOrNull() }
            if (bmp != null) runCatching {
                file.parentFile?.mkdirs()
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            }
            bmp
        }

    private fun local(ctx: Context, url: String): Bitmap? = runCatching {
        fun open() = if (url.startsWith("/")) File(url).inputStream() else ctx.contentResolver.openInputStream(Uri.parse(url))
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (minOf(o.outWidth, o.outHeight) / (s * 2) >= 512) s *= 2
        open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
    }.getOrNull()

    /** Замена отсутствующей обложки: mesh-градиент, винил и нота. Оттенок от изумрудного до фиолетового. */
    fun fallback(name: String): Bitmap {
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val hue = 150f + abs(name.lowercase().hashCode() % 140)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.18f)))
        listOf(Triple(90f, 80f, hue), Triple(450f, 420f, (hue + 80f) % 360f)).forEach { (x, y, h) ->
            p.shader = RadialGradient(x, y, 380f, Color.HSVToColor(floatArrayOf(h, 0.7f, 0.85f)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 512f, 512f, p)
        }
        p.shader = null
        p.color = 0xCC0A0B0F.toInt()
        c.drawCircle(256f, 256f, 170f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = 0x26FFFFFF
        for (r in 80..160 step 20) c.drawCircle(256f, 256f, r.toFloat(), p)
        p.strokeWidth = 14f
        p.strokeCap = Paint.Cap.ROUND
        p.color = Color.WHITE
        c.drawLine(280f, 190f, 280f, 300f, p)
        c.drawLine(280f, 190f, 320f, 210f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(252f, 302f, 30f, p)
        return bmp
    }
}
