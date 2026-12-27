package com.jarvis.app.ui.catalog

import androidx.compose.ui.graphics.luminance
import com.jarvis.app.ui.theme.LocalJColors
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.ImageBitmap
import com.jarvis.app.player.JarvisAudioPlayer
import com.jarvis.app.player.MediaHttp
import com.jarvis.app.ui.LocalThemeController
import com.jarvis.app.ui.dotify.TrackArtworkCache
import com.jarvis.app.ui.dotify.rememberFontFamily
import com.jarvis.app.ui.theme.J
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request

// ───────────────────────── шрифт и текст ─────────────────────────

val LocalCatalogFont = staticCompositionLocalOf<FontFamily?> { null }

/** Оборачивает экраны каталога: подтягивает пиксельный шрифт темы (если он выбран в ThemeController). */
@Composable
fun CatalogHost(content: @Composable () -> Unit) {
    val theme = LocalThemeController.current
    val font = if (theme != null) rememberFontFamily(theme) else null
    val base = J()
    val preset = theme?.currentPreset?.collectAsState()?.value
    val colors = if (preset == null) base else base.copy(
        accent = preset.accent,
        accent2 = preset.secondary,
        onAccent = if (preset.accent.luminance() > 0.5f) Color(0xFF04140D) else Color.White
    )
    CompositionLocalProvider(LocalCatalogFont provides font, LocalJColors provides colors, content = content)
}

@Composable
fun CText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 15.sp,
    color: Color = J().text,
    weight: FontWeight? = null,
    maxLines: Int = 1,
    align: androidx.compose.ui.text.style.TextAlign? = null
) {
    Text(
        text = text, modifier = modifier, color = color, fontSize = size, fontWeight = weight,
        fontFamily = LocalCatalogFont.current, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align
    )
}

// ───────────────────────── отступ под мини-плеер ─────────────────────────

object CatalogInsets {
    /** Высота стеклянного мини-плеера (64 dp) + его вертикальные поля. */
    val MiniPlayer: Dp = 64.dp + 16.dp
    val Gap: Dp = 16.dp
}

/**
 * Нижний contentPadding для списков.
 * [overlayBottomBars] = true: экран лежит под мини-плеером/панелью навигации (edge-to-edge) — резервируем место
 * под системную навигацию и под мини-плеер, пока он виден (треку дан старт).
 * false: хост (Scaffold.bottomBar) уже сам отдаёт padding — добавляем только небольшой зазор.
 */
@Composable
fun rememberListBottomPadding(overlayBottomBars: Boolean): Dp {
    val started by JarvisAudioPlayer.hasStarted.collectAsState()
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val target = when {
        !overlayBottomBars -> CatalogInsets.Gap
        started -> nav + CatalogInsets.MiniPlayer + CatalogInsets.Gap
        else -> nav + CatalogInsets.Gap
    }
    val animated by animateDpAsState(target, label = "listBottomPad")
    return animated
}

// ───────────────────────── обложки без сторонних библиотек ─────────────────────────

private object UrlBitmaps {
    /** Общий кэш с плеером: обложка из выдачи в мини-плеере и в большом плеере появляется мгновенно. */
    fun peek(url: String, px: Int): Bitmap? = if (px <= 200) MediaHttp.Artwork.peekThumb(url) else MediaHttp.Artwork.peek(url)

    suspend fun load(url: String, px: Int): Bitmap? =
        if (px <= 200) MediaHttp.Artwork.loadThumb(url) else MediaHttp.Artwork.load(url)

    private fun decode(bytes: ByteArray, px: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2)
    }
}

/**
 * Обложка: сначала URL из метаданных каталога (мгновенно, из кэша памяти), для треков — запасной поиск
 * через TrackArtworkCache. Пока грузится — null (рисуется заглушка).
 */
@Composable
fun rememberCover(url: String?, artist: String, title: String, px: Int, trackFallback: Boolean): ImageBitmap? {
    val ctx = LocalContext.current.applicationContext
    val initial = remember(url, artist, title) {
        url?.takeIf { it.isNotBlank() }?.let { UrlBitmaps.peek(it, px) }
            ?: if (trackFallback) TrackArtworkCache.peek(artist, title) else null
    }
    val bmp by produceState(initialValue = initial, url, artist, title) {
        if (value != null) return@produceState
        val u = url?.takeIf { it.isNotBlank() }
        value = (u?.let { UrlBitmaps.load(it, px) })
            ?: if (trackFallback) TrackArtworkCache.get(ctx, artist, title) else null
    }
    return remember(bmp) { bmp?.asImageBitmap() }
}

@Composable
fun CoverBox(
    url: String?,
    artist: String,
    title: String,
    size: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
    trackFallback: Boolean = true
) {
    val j = J()
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val img = rememberCover(url, artist, title, px.coerceAtLeast(96), trackFallback)
    Box(modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
        if (img != null) {
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Icon(Icons.Rounded.MusicNote, null, tint = j.muted.copy(alpha = 0.6f), modifier = Modifier.size(size * 0.38f))
        }
    }
}

internal val CoverShape12 = RoundedCornerShape(12.dp)
internal val CoverShape22 = RoundedCornerShape(22.dp)
