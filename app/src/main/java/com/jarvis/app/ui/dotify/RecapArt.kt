package com.jarvis.app.ui.dotify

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

    /** Замена отсутствующей картинки: градиент по хэшу имени, кольца винила и монограмма. */
    fun fallback(name: String): Bitmap {
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val hue = abs(name.lowercase().hashCode() % 360).toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, 512f, 512f, Color.HSVToColor(floatArrayOf(hue, 0.7f, 0.75f)),
            Color.HSVToColor(floatArrayOf((hue + 70f) % 360f, 0.8f, 0.22f)), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, 512f, 512f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = 0x22FFFFFF
        for (r in 120..240 step 24) c.drawCircle(256f, 256f, r.toFloat(), p)
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        p.textSize = 190f
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        val letter = name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "♪"
        c.drawText(letter, 256f, 256f - (p.ascent() + p.descent()) / 2f, p)
        return bmp
    }
}
