package com.jarvis.app.ui.dotify

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow

internal fun fmtTime(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(total / 60L, total % 60L)
}

/** Средний цвет обложки. */
internal fun averageColor(bmp: Bitmap): Color = try {
    Color(Bitmap.createScaledBitmap(bmp, 1, 1, true).getPixel(0, 0))
} catch (_: Exception) {
    Color.Unspecified
}

/** Шрифт, выбранный в ThemeController (Minecraft .ttf / mono / serif). null — системный. */
@Composable
internal fun rememberFontFamily(theme: ThemeController): FontFamily? {
    val ctx = LocalContext.current
    val style by theme.fontStyle.collectAsState()
    val version = JarvisFonts.version
    return remember(style, version) { JarvisFonts.familyFor(ctx, style) }
}

/** Текст, который всегда использует шрифт темы — чтобы пиксельный шрифт был везде в плеере и настройках. */
@Composable
internal fun PText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 14.sp,
    color: Color = Color.White,
    weight: FontWeight? = null,
    family: FontFamily? = null,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified
) {
    Text(
        text = text, modifier = modifier, color = color, fontSize = size, fontWeight = weight,
        fontFamily = family, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align,
        lineHeight = lineHeight, letterSpacing = letterSpacing
    )
}

/** Картинка бегунка из библиотеки (PNG/WebP). */
@Composable
internal fun rememberThumbImage(settings: PlayerSettings?, enabled: Boolean): ImageBitmap? {
    val flow = remember(settings) { settings?.thumb ?: MutableStateFlow<String?>(null) }
    val name by flow.collectAsState()
    return androidx.compose.runtime.produceState<ImageBitmap?>(null, name, enabled) {
        value = if (!enabled || settings == null) null
        else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            settings.assetPath(name)?.let {
                try {
                    val o = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(it, o)?.asImageBitmap()
                } catch (_: Exception) {
                    null
                }
            }
        }
    }.value
}

@Composable
internal fun IntPref?.asValue(def: Int): Int {
    val f = remember(this) { this?.flow ?: MutableStateFlow(def) }
    return f.collectAsState().value
}

/** Горизонтальный свайп влево/вправо; лямбды всегда актуальные, жест не рвётся при рекомпозиции. */
@Composable
fun Modifier.dotifySwipe(onLeft: () -> Unit, onRight: () -> Unit): Modifier {
    val l by rememberUpdatedState(onLeft)
    val r by rememberUpdatedState(onRight)
    return this.pointerInput(Unit) {
        var dx = 0f
        val threshold = 72.dp.toPx()
        detectHorizontalDragGestures(
            onDragStart = { dx = 0f },
            onDragEnd = {
                if (dx <= -threshold) l() else if (dx >= threshold) r()
                dx = 0f
            },
            onDragCancel = { dx = 0f },
            onHorizontalDrag = { change, amount ->
                change.consume()
                dx += amount
            }
        )
    }
}

/** Выполняет действие жеста. Всё, чего нет в контексте, безопасно игнорируется. */
/**
 * Транспорт встроенного плеера v10.1.0. Если передан, жесты управляют им, а не SystemMediaBridge.
 */
interface MiniTransport {
    fun next()
    fun previous()
    fun togglePlayPause()
    fun toggleLike()
}

internal fun performGesture(
    action: Int,
    bridge: SystemMediaBridge?,
    onOpenPlayer: () -> Unit = {},
    onLyrics: () -> Unit = {},
    onQueue: () -> Unit = {},
    transport: MiniTransport? = null
) {
    when (action) {
        GestureAction.NEXT -> transport?.next() ?: bridge?.next()
        GestureAction.PREV -> transport?.previous() ?: bridge?.previous()
        GestureAction.LIKE -> transport?.toggleLike() ?: bridge?.toggleLike()
        GestureAction.PLAY_PAUSE -> transport?.togglePlayPause() ?: bridge?.togglePlayPause()
        GestureAction.OPEN_PLAYER -> onOpenPlayer()
        GestureAction.LYRICS -> onLyrics()
        GestureAction.QUEUE -> onQueue()
        else -> Unit
    }
}
