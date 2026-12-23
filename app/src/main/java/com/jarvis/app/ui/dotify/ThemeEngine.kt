package com.jarvis.app.ui.dotify

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import com.jarvis.app.cloud.Tier
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private val TAU: Float = (2.0 * PI).toFloat()

data class JarvisThemePreset(
    val id: String,
    val name: String,
    val accent: Color,
    val secondary: Color,
    val glassBg: Color,
    val glassBorder: Color,
    val minTier: Tier = Tier.FREE
)

class ThemeController(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("jarvis_theme_prefs", Context.MODE_PRIVATE)

    /** Настройки плеера / мини-плеера / жестов / пресетов / библиотеки (см. PlayerSettings.kt). */
    val player = PlayerSettings(context)

    val presets: List<JarvisThemePreset> = listOf(
        JarvisThemePreset(
            id = "sakura_midnight", name = "Мята / Sakura",
            accent = Color(0xFF2EE59D), secondary = Color(0xFFFF8FB1),
            glassBg = Color(0xFF14171A), glassBorder = Color(0xFFBFFFE6),
            minTier = Tier.FREE
        ),
        JarvisThemePreset(
            id = "obsidian_void", name = "AMOLED",
            accent = Color(0xFFE6E6EA), secondary = Color(0xFF8A8F98),
            glassBg = Color(0xFF060607), glassBorder = Color(0xFFFFFFFF),
            minTier = Tier.FREE
        ),
        JarvisThemePreset(
            id = "neutral_graphite", name = "Нейтральная",
            accent = Color(0xFF7CA4FF), secondary = Color(0xFF9FB4D6),
            glassBg = Color(0xFF12151C), glassBorder = Color(0xFFD5E2FF),
            minTier = Tier.FREE
        ),
        JarvisThemePreset(
            id = "cyber_cyan", name = "Небо / Cyan",
            accent = Color(0xFF00E5FF), secondary = Color(0xFF7C4DFF),
            glassBg = Color(0xFF0A1519), glassBorder = Color(0xFF9CF3FF),
            minTier = Tier.CORE
        ),
        JarvisThemePreset(
            id = "crimson_emo", name = "Кримсон",
            accent = Color(0xFFFF2D4A), secondary = Color(0xFFB00020),
            glassBg = Color(0xFF150708), glassBorder = Color(0xFFFF8A96),
            minTier = Tier.CORE
        ),
        JarvisThemePreset(
            id = "neon_pink", name = "Цветочная",
            accent = Color(0xFFFF2BD6), secondary = Color(0xFFFF5CAA),
            glassBg = Color(0xFF130613), glassBorder = Color(0xFFFFA3EC),
            minTier = Tier.CORE
        ),
        JarvisThemePreset(
            id = "tokyo_rain", name = "Фиолетовая",
            accent = Color(0xFF8B7CFF), secondary = Color(0xFFC77DFF),
            glassBg = Color(0xFF0E1030), glassBorder = Color(0xFFB7B0FF),
            minTier = Tier.CORE
        ),
        JarvisThemePreset(
            id = "toxic_matrix", name = "Матрица",
            accent = Color(0xFFB6FF00), secondary = Color(0xFF00FF66),
            glassBg = Color(0xFF07110A), glassBorder = Color(0xFFD9FF7A),
            minTier = Tier.APEX
        ),
        JarvisThemePreset(
            id = "sunset_amber", name = "Закат",
            accent = Color(0xFFFF8C42), secondary = Color(0xFFFF3C6F),
            glassBg = Color(0xFF180D08), glassBorder = Color(0xFFFFC89E),
            minTier = Tier.APEX
        ),
        JarvisThemePreset(
            id = "frost_glass", name = "Аква / Лёд",
            accent = Color(0xFF42F5E6), secondary = Color(0xFF7CC8FF),
            glassBg = Color(0xFF0B1C22), glassBorder = Color(0xFFDDF9FF),
            minTier = Tier.APEX
        )
    )

    private val _currentPreset = MutableStateFlow(
        presets.firstOrNull { it.id == prefs.getString(KEY_PRESET, null) } ?: presets[0]
    )
    val currentPreset: StateFlow<JarvisThemePreset> = _currentPreset.asStateFlow()

    private val _videoUri = MutableStateFlow(prefs.getString(KEY_VIDEO, null))
    val videoUri: StateFlow<String?> = _videoUri.asStateFlow()

    private val _canvasBgMode = MutableStateFlow(prefs.getInt(KEY_MODE, 1).coerceIn(0, 3))
    val canvasBgMode: StateFlow<Int> = _canvasBgMode.asStateFlow()

    private val _bgDimAlpha = MutableStateFlow(prefs.getFloat(KEY_DIM, 0.45f).coerceIn(0.05f, 0.85f))
    val bgDimAlpha: StateFlow<Float> = _bgDimAlpha.asStateFlow()

    private val _glassAlpha = MutableStateFlow(prefs.getFloat(KEY_GLASS, 0.78f).coerceIn(0.35f, 0.95f))
    val glassAlpha: StateFlow<Float> = _glassAlpha.asStateFlow()

    private val _borderAlpha = MutableStateFlow(prefs.getFloat(KEY_BORDER, 0.12f).coerceIn(0.0f, 0.40f))
    val borderAlpha: StateFlow<Float> = _borderAlpha.asStateFlow()

    private val _fontStyle = MutableStateFlow(prefs.getInt(KEY_FONT_STYLE, 0).coerceIn(0, 3))
    val fontStyle: StateFlow<Int> = _fontStyle.asStateFlow()

    private val _glassType = MutableStateFlow(prefs.getInt(KEY_GLASS_TYPE, 0).coerceIn(0, 1))
    val glassType: StateFlow<Int> = _glassType.asStateFlow()

    private val _glassBlurDp = MutableStateFlow(prefs.getFloat(KEY_GLASS_BLUR, 0f).coerceIn(0f, 22f))
    val glassBlurDp: StateFlow<Float> = _glassBlurDp.asStateFlow()

    private val _playerStyle = MutableStateFlow(prefs.getInt(KEY_PLAYER_STYLE, 0).coerceIn(0, 2))
    val playerStyle: StateFlow<Int> = _playerStyle.asStateFlow()

    private val _playerBgStyle = MutableStateFlow(prefs.getInt(KEY_PLAYER_BG, 0).coerceIn(0, 4))
    val playerBgStyle: StateFlow<Int> = _playerBgStyle.asStateFlow()

    private val _seekBarStyle = MutableStateFlow(prefs.getInt(KEY_SEEKBAR_STYLE, 5).coerceIn(0, 6))
    val seekBarStyle: StateFlow<Int> = _seekBarStyle.asStateFlow()

    private val _coverInCover = MutableStateFlow(prefs.getBoolean(KEY_COVER_IN_COVER, true))
    val coverInCover: StateFlow<Boolean> = _coverInCover.asStateFlow()

    private val _ecoMode = MutableStateFlow(prefs.getBoolean(KEY_ECO_MODE, false))
    val ecoMode: StateFlow<Boolean> = _ecoMode.asStateFlow()

    fun selectPreset(id: String) {
        val p = presets.firstOrNull { it.id == id } ?: return
        _currentPreset.value = p
        prefs.edit().putString(KEY_PRESET, p.id).apply()
    }

    fun setVideoUri(uri: String?) {
        _videoUri.value = uri
        prefs.edit().apply {
            if (uri == null) remove(KEY_VIDEO) else putString(KEY_VIDEO, uri)
        }.apply()
    }

    fun setCanvasBgMode(mode: Int) {
        val m = mode.coerceIn(0, 3)
        _canvasBgMode.value = m
        prefs.edit().putInt(KEY_MODE, m).apply()
    }

    fun setBgDimAlpha(v: Float) {
        val x = v.coerceIn(0.05f, 0.85f)
        _bgDimAlpha.value = x
        prefs.edit().putFloat(KEY_DIM, x).apply()
    }

    fun setGlassAlpha(v: Float) {
        val x = v.coerceIn(0.35f, 0.95f)
        _glassAlpha.value = x
        prefs.edit().putFloat(KEY_GLASS, x).apply()
    }

    fun setBorderAlpha(v: Float) {
        val x = v.coerceIn(0.0f, 0.40f)
        _borderAlpha.value = x
        prefs.edit().putFloat(KEY_BORDER, x).apply()
    }

    /** Тариф упал (подписка истекла) — откатываем то, что больше не положено. */
    fun enforceTier(tier: Tier) {
        val cur = _currentPreset.value
        if (!tier.atLeast(cur.minTier)) selectPreset(presets.first { it.minTier == Tier.FREE }.id)
        if (!seekStyleAllowed(_seekBarStyle.value, tier)) setSeekBarStyle(0)
        if (!tier.atLeast(Tier.CORE)) {
            if (_playerStyle.value == 2) setPlayerStyle(0)
            if (_playerBgStyle.value == 3 || _playerBgStyle.value == 4) setPlayerBgStyle(0)
            if (_glassType.value == 1) setGlassType(0)
            if (_canvasBgMode.value == 2) setCanvasBgMode(1)
        }
        if (!tier.atLeast(Tier.APEX) && _canvasBgMode.value == 3) setCanvasBgMode(1)
        player.enforceTier(tier)
    }

    fun setFontStyle(v: Int) {
        val x = v.coerceIn(0, 3)
        _fontStyle.value = x
        prefs.edit().putInt(KEY_FONT_STYLE, x).apply()
    }

    fun setGlassType(v: Int) {
        val x = v.coerceIn(0, 1)
        _glassType.value = x
        prefs.edit().putInt(KEY_GLASS_TYPE, x).apply()
    }

    fun setGlassBlurDp(v: Float) {
        val x = v.coerceIn(0f, 22f)
        _glassBlurDp.value = x
        prefs.edit().putFloat(KEY_GLASS_BLUR, x).apply()
    }

    fun setPlayerStyle(v: Int) {
        val x = v.coerceIn(0, 2)
        _playerStyle.value = x
        prefs.edit().putInt(KEY_PLAYER_STYLE, x).apply()
    }

    fun setPlayerBgStyle(v: Int) {
        val x = v.coerceIn(0, 4)
        _playerBgStyle.value = x
        prefs.edit().putInt(KEY_PLAYER_BG, x).apply()
    }

    fun setSeekBarStyle(v: Int) {
        val x = v.coerceIn(0, 6)
        _seekBarStyle.value = x
        prefs.edit().putInt(KEY_SEEKBAR_STYLE, x).apply()
    }

    fun setCoverInCover(v: Boolean) {
        _coverInCover.value = v
        prefs.edit().putBoolean(KEY_COVER_IN_COVER, v).apply()
    }

    fun setEcoMode(v: Boolean) {
        _ecoMode.value = v
        prefs.edit().putBoolean(KEY_ECO_MODE, v).apply()
    }

    private companion object {
        const val KEY_PRESET = "preset_id"
        const val KEY_VIDEO = "video_uri"
        const val KEY_MODE = "canvas_mode"
        const val KEY_DIM = "bg_dim"
        const val KEY_GLASS = "glass_alpha"
        const val KEY_BORDER = "border_alpha"
        const val KEY_FONT_STYLE = "font_style"
        const val KEY_GLASS_TYPE = "glass_type"
        const val KEY_GLASS_BLUR = "glass_blur"
        const val KEY_PLAYER_STYLE = "player_style"
        const val KEY_PLAYER_BG = "player_bg"
        const val KEY_SEEKBAR_STYLE = "seekbar_style"
        const val KEY_COVER_IN_COVER = "cover_in_cover"
        const val KEY_ECO_MODE = "eco_mode"
    }
}

/**
 * Единый живой фон приложения. Если передана обложка текущего трека ([artworkBitmap]) и не выбран видеофон,
 * рисуется [DotifyAmbientBackground] (переливы цветов обложки + лепестки), иначе — прежний фон пресета.
 */
@Composable
fun LiveGlassBackground(
    controller: ThemeController,
    modifier: Modifier = Modifier,
    artworkBitmap: Bitmap? = null
) {
    val preset by controller.currentPreset.collectAsState()
    val videoUri by controller.videoUri.collectAsState()
    val mode by controller.canvasBgMode.collectAsState()
    val dim by controller.bgDimAlpha.collectAsState()
    val ecoMode by controller.ecoMode.collectAsState()

    var failedUri by remember { mutableStateOf<String?>(null) }
    val currentVideo: String? = videoUri
    val useVideo = currentVideo != null && failedUri != currentVideo

    val top = lerp(preset.glassBg, preset.accent, 0.14f)
    val bottom = lerp(Color.Black, preset.glassBg, 0.55f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(top, bottom)))
    ) {
        if (useVideo && currentVideo != null) {
            LoopingVideoLayer(
                uri = currentVideo,
                onError = { failedUri = currentVideo },
                modifier = Modifier.fillMaxSize()
            )
        } else if (artworkBitmap != null) {
            DotifyAmbientBackground(
                artworkBitmap = artworkBitmap,
                theme = controller,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AnimatedCanvasLayer(
                mode = mode,
                ecoMode = ecoMode,
                accent = preset.accent,
                secondary = preset.secondary,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = dim))
        )
    }
}

// ============================ DOTIFY AMBIENT BACKGROUND ============================

/** Три оттенка обложки: доминирующий, акцентный (яркий) и тёмный. */
private data class AmbientColors(val dominant: Color, val accent: Color, val dark: Color)

/** Достаёт оттенки через Palette. Работает на уменьшенной программной копии (HARDWARE-bitmap Palette не читает). */
private fun extractAmbientColors(bmp: Bitmap): AmbientColors? = try {
    val soft = if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) else bmp
    if (soft == null) {
        null
    } else {
        val longest = max(soft.width, soft.height).coerceAtLeast(1)
        val small = if (longest > 96) {
            val k = 96f / longest
            Bitmap.createScaledBitmap(
                soft,
                (soft.width * k).toInt().coerceAtLeast(1),
                (soft.height * k).toInt().coerceAtLeast(1),
                true
            )
        } else soft
        val p = Palette.from(small).maximumColorCount(12).generate()
        val dominant = Color(p.getDominantColor(0xFF2A2F3A.toInt()))
        val accentRgb = p.vibrantSwatch?.rgb
            ?: p.lightVibrantSwatch?.rgb
            ?: p.mutedSwatch?.rgb
            ?: p.dominantSwatch?.rgb
        val accent = if (accentRgb != null) Color(accentRgb) else lerp(dominant, Color.White, 0.25f)
        val darkRgb = p.darkMutedSwatch?.rgb ?: p.darkVibrantSwatch?.rgb
        val dark = if (darkRgb != null) Color(darkRgb) else lerp(dominant, Color.Black, 0.65f)
        AmbientColors(Color(dominant.toArgb() or 0xFF000000.toInt()), Color(accent.toArgb() or 0xFF000000.toInt()), Color(dark.toArgb() or 0xFF000000.toInt()))
    }
} catch (_: Throwable) {
    null
}

/**
 * Живой фон «как в Dotify»: 3 медленно дрейфующих радиальных пятна цветов обложки (доминирующий, акцентный,
 * тёмный) с переливами между оттенками и слой лепестков/частиц [AnimatedCanvasLayer] поверх.
 *
 * Экономия GPU: фаза анимации читается только в фазе рисования (без рекомпозиции на каждый кадр), при
 * ON_PAUSE / ON_STOP кадр замораживается и ничего не перерисовывается, в ecoMode — 2 пятна, без переливов
 * между оттенками и вдвое более медленный дрейф. Цвета меняются плавно (animateColorAsState, 900 мс).
 * Если обложки нет, берутся цвета текущего пресета темы.
 */
@Composable
fun DotifyAmbientBackground(
    artworkBitmap: Bitmap?,
    theme: ThemeController,
    modifier: Modifier = Modifier
) {
    val preset by theme.currentPreset.collectAsState()
    val mode by theme.canvasBgMode.collectAsState()
    val ecoMode by theme.ecoMode.collectAsState()

    // Palette считаем вне главного потока; пока считается новая обложка, остаются прошлые цвета (плавная смена)
    val extracted by produceState<AmbientColors?>(null, artworkBitmap) {
        val bmp = artworkBitmap
        value = if (bmp == null || bmp.isRecycled) null
        else withContext(Dispatchers.Default) { extractAmbientColors(bmp) }
    }

    val fallback = remember(preset) {
        AmbientColors(
            dominant = lerp(preset.glassBg, preset.accent, 0.55f),
            accent = preset.secondary,
            dark = preset.glassBg
        )
    }
    val target = if (artworkBitmap == null) fallback else (extracted ?: fallback)

    val dominant by animateColorAsState(target.dominant, tween(900), label = "ambDominant")
    val accent by animateColorAsState(target.accent, tween(900), label = "ambAccent")
    val dark by animateColorAsState(target.dark, tween(900), label = "ambDark")

    val lifecycleOwner = LocalLifecycleOwner.current
    var isActive by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isActive = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isActive = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val transition = rememberInfiniteTransition(label = "ambientLoop")
    val phaseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = if (ecoMode) 120_000 else 60_000, easing = LinearEasing)
        ),
        label = "ambientPhase"
    )

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val big = max(w, h)
            // фаза читается здесь (draw-фаза); на паузе замораживаем кадр и состояние не читаем
            val ph = if (isActive) phaseState.value else 0.25f

            val base = lerp(Color.Black, dark, 0.55f)
            drawRect(Brush.verticalGradient(listOf(lerp(base, dominant, 0.18f), Color.Black)))

            val blobCount = if (ecoMode) 2 else 3
            val palette = arrayOf(dominant, accent, lerp(dark, accent, 0.40f))
            for (i in 0 until blobCount) {
                val a = TAU * (ph * (1 + i) + i * 0.37f)
                val cx = w * (0.5f + 0.34f * sin(a + i * 1.9f))
                val cy = h * (0.30f + 0.20f * i + 0.14f * cos(a * 0.8f + i))
                val radius = big * (0.62f + 0.10f * i)
                val c0 = palette[i]
                val c = if (ecoMode) c0 else {
                    val mix = (sin(TAU * ph * 2f + i * 2.1f) + 1f) / 2f
                    lerp(c0, palette[(i + 1) % 3], mix * 0.7f)
                }
                val pulse = if (ecoMode) 0.5f else 0.5f + 0.10f * sin(TAU * ph * 3f + i * 1.3f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(c.copy(alpha = pulse), c.copy(alpha = pulse * 0.45f), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = radius
                    ),
                    radius = radius,
                    center = Offset(cx, cy)
                )
            }
            // мягкая вуаль снизу, чтобы кнопки управления оставались читаемыми
            drawRect(
                Brush.verticalGradient(
                    0.45f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.55f)
                )
            )
        }
        AnimatedCanvasLayer(
            mode = mode,
            ecoMode = ecoMode,
            accent = accent,
            secondary = dominant,
            modifier = Modifier.fillMaxSize()
        )
    }
}

private class VideoSession {
    var player: MediaPlayer? = null
    var surface: Surface? = null
    var textureView: TextureView? = null
    var prepared = false
    var wantPlay = true
    var videoW = 0
    var videoH = 0

    fun releasePlayer() {
        val p = player
        player = null
        prepared = false
        if (p != null) {
            runCatching { p.setOnPreparedListener(null) }
            runCatching { p.setOnErrorListener(null) }
            runCatching { p.stop() }
            runCatching { p.release() }
        }
    }

    fun releaseAll() {
        releasePlayer()
        runCatching { surface?.release() }
        surface = null
    }
}

private fun applyCenterCrop(tv: TextureView, videoW: Int, videoH: Int) {
    val viewW = tv.width.toFloat()
    val viewH = tv.height.toFloat()
    if (videoW <= 0 || videoH <= 0 || viewW <= 0f || viewH <= 0f) return
    val scale = max(viewW / videoW, viewH / videoH)
    val sx = videoW * scale / viewW
    val sy = videoH * scale / viewH
    val m = Matrix()
    m.setScale(sx, sy, viewW / 2f, viewH / 2f)
    tv.setTransform(m)
}

private fun startPlayer(context: Context, uri: String, s: VideoSession, onError: () -> Unit) {
    s.releasePlayer()
    val surface = s.surface ?: return
    try {
        val mp = MediaPlayer()
        s.player = mp
        mp.setDataSource(context, Uri.parse(uri))
        mp.setSurface(surface)
        mp.isLooping = true
        mp.setVolume(0f, 0f)
        mp.setOnVideoSizeChangedListener { _, w, h ->
            s.videoW = w
            s.videoH = h
            s.textureView?.let { applyCenterCrop(it, w, h) }
        }
        mp.setOnPreparedListener { p ->
            s.prepared = true
            s.textureView?.let { applyCenterCrop(it, p.videoWidth, p.videoHeight) }
            if (s.wantPlay) runCatching { p.start() }
        }
        mp.setOnErrorListener { _, _, _ ->
            s.textureView?.post { onError() }
            true
        }
        mp.prepareAsync()
    } catch (e: Exception) {
        s.releasePlayer()
        onError()
    }
}

@Composable
private fun LoopingVideoLayer(uri: String, onError: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val session = remember(uri) { VideoSession() }

    DisposableEffect(lifecycleOwner, session) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    session.wantPlay = false
                    runCatching { session.player?.pause() }
                }
                Lifecycle.Event.ON_RESUME -> {
                    session.wantPlay = true
                    if (session.prepared) runCatching { session.player?.start() }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            session.releaseAll()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                session.textureView = this
                addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    if (v is TextureView) applyCenterCrop(v, session.videoW, session.videoH)
                }
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        session.surface = Surface(st)
                        startPlayer(context, uri, session, onError)
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                        applyCenterCrop(this@apply, session.videoW, session.videoH)
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        session.releaseAll()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        }
    )
}

private data class Petal(
    val x0: Float,
    val phase: Float,
    val size: Float,
    val speed: Int,
    val amp: Float,
    val swayK: Int,
    val rot0: Float,
    val rotSpeed: Int,
    val alpha: Float,
    val tint: Int
)

private data class Particle(
    val x0: Float,
    val y0: Float,
    val speed: Int,
    val amp: Float,
    val k: Int,
    val phase: Float,
    val radius: Float
)

private val PetalColors = listOf(
    Color(0xFFFFB3C7), Color(0xFFFF8FB1), Color(0xFFFFC9D9), Color(0xFFF77FA6)
)

@Composable
private fun AnimatedCanvasLayer(
    mode: Int,
    ecoMode: Boolean,
    accent: Color,
    secondary: Color,
    modifier: Modifier = Modifier
) {
    if (mode == 0) return

    val lifecycleOwner = LocalLifecycleOwner.current
    var isActive by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isActive = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isActive = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val t = if (isActive) {
        val transition = rememberInfiniteTransition(label = "bgLoop")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 32000, easing = LinearEasing)),
            label = "bgT"
        ).value
    } else {
        0.25f
    }

    val petals = remember {
        val r = Random(7)
        List(30) {
            Petal(
                x0 = r.nextFloat(),
                phase = r.nextFloat(),
                size = 9f + r.nextFloat() * 16f,
                speed = 1 + r.nextInt(3),
                amp = 0.02f + r.nextFloat() * 0.055f,
                swayK = 1 + r.nextInt(3),
                rot0 = r.nextFloat() * 360f,
                rotSpeed = 1 + r.nextInt(3),
                alpha = 0.55f + r.nextFloat() * 0.38f,
                tint = r.nextInt(PetalColors.size)
            )
        }
    }
    val particles = remember {
        val r = Random(21)
        List(32) {
            Particle(
                x0 = r.nextFloat(),
                y0 = r.nextFloat(),
                speed = 1 + r.nextInt(2),
                amp = 0.01f + r.nextFloat() * 0.045f,
                k = 1 + r.nextInt(3),
                phase = r.nextFloat(),
                radius = 1.6f + r.nextFloat() * 2.2f
            )
        }
    }

    val ptsX = remember { FloatArray(32) }
    val ptsY = remember { FloatArray(32) }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (mode) {
            1 -> {
                val count = if (ecoMode) 16 else petals.size
                for (i in 0 until count) {
                    val p = petals[i]
                    val prog = (p.phase + t * p.speed) % 1f
                    val y = -0.1f * h + prog * 1.2f * h
                    val x = (p.x0 + sin(TAU * (t * p.swayK + p.phase)) * p.amp) * w
                    val sz = p.size.dp.toPx()
                    val rot = p.rot0 + t * 360f * p.rotSpeed
                    val col = PetalColors[p.tint].copy(alpha = p.alpha * 0.22f)
                    rotate(degrees = rot, pivot = Offset(x, y)) {
                        drawOval(
                            color = col,
                            topLeft = Offset(x - sz / 2f, y - sz * 0.3f),
                            size = Size(sz, sz * 0.6f)
                        )
                        if (!ecoMode) {
                            drawOval(
                                color = Color.White.copy(alpha = 0.18f * p.alpha),
                                topLeft = Offset(x - sz * 0.35f, y - sz * 0.18f),
                                size = Size(sz * 0.5f, sz * 0.22f)
                            )
                        }
                    }
                }
            }

            2 -> {
                val horizon = h * 0.52f
                drawCircle(
                    color = secondary.copy(alpha = 0.18f),
                    radius = w * 0.55f,
                    center = Offset(w / 2f, horizon)
                )
                val lines = if (ecoMode) 8 else 12
                for (i in -lines..lines) {
                    val xb = w / 2f + i * (w * 0.15f)
                    drawLine(
                        color = accent.copy(alpha = 0.32f),
                        start = Offset(w / 2f, horizon),
                        end = Offset(xb, h),
                        strokeWidth = 1.2.dp.toPx()
                    )
                }
                val rows = if (ecoMode) 7 else 10
                for (k in 0 until rows) {
                    val frac = ((k + t * rows) % rows) / rows
                    val y = horizon + (h - horizon) * frac * frac
                    drawLine(
                        color = accent.copy(alpha = 0.10f + 0.48f * frac),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = (0.8f + 1.5f * frac).dp.toPx()
                    )
                }
                drawLine(
                    color = secondary.copy(alpha = 0.8f),
                    start = Offset(0f, horizon),
                    end = Offset(w, horizon),
                    strokeWidth = 1.5.dp.toPx()
                )
            }

            3 -> {
                val count = if (ecoMode) 18 else particles.size
                for (i in 0 until count) {
                    val p = particles[i]
                    val y = (((p.y0 - t * p.speed) % 1f) + 1f) % 1f
                    val x = (p.x0 + sin(TAU * (t * p.k + p.phase)) * p.amp)
                    ptsX[i] = x * w
                    ptsY[i] = y * h
                }
                if (!ecoMode) {
                    val maxDist = 115.dp.toPx()
                    for (i in 0 until count) {
                        val endJ = min(i + 7, count - 1)
                        for (j in i + 1..endJ) {
                            val d = hypot(ptsX[i] - ptsX[j], ptsY[i] - ptsY[j])
                            if (d < maxDist) {
                                drawLine(
                                    color = accent.copy(alpha = 0.25f * (1f - d / maxDist)),
                                    start = Offset(ptsX[i], ptsY[i]),
                                    end = Offset(ptsX[j], ptsY[j]),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }
                        }
                    }
                }
                for (i in 0 until count) {
                    val r = particles[i].radius.dp.toPx()
                    val center = Offset(ptsX[i], ptsY[i])
                    drawCircle(color = accent.copy(alpha = 0.22f), radius = r * 3.2f, center = center)
                    drawCircle(color = Color.White.copy(alpha = 0.85f), radius = r, center = center)
                }
            }
        }
    }
}

@Composable
fun GlassCard(
    controller: ThemeController,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val preset by controller.currentPreset.collectAsState()
    val glassAlpha by controller.glassAlpha.collectAsState()
    val borderAlpha by controller.borderAlpha.collectAsState()
    val glassType by controller.glassType.collectAsState()
    val blurDp by controller.glassBlurDp.collectAsState()
    val ecoMode by controller.ecoMode.collectAsState()
    val shape = RoundedCornerShape(cornerRadius)

    val effectiveBlur = if (!ecoMode && glassType == 1 && blurDp > 0.5f) blurDp.dp else 0.dp

    Column(
        modifier = modifier
            .clip(shape)
            .then(if (effectiveBlur > 0.dp) Modifier.blur(effectiveBlur) else Modifier)
            .background(preset.glassBg.copy(alpha = glassAlpha))
            .border(1.dp, preset.glassBorder.copy(alpha = borderAlpha), shape),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSettingsSheet(
    controller: ThemeController,
    tier: Tier = Tier.FREE,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val limits = tier.limits
    var fontTick by remember { mutableIntStateOf(0) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tabIndex by remember { mutableIntStateOf(0) }

    val preset by controller.currentPreset.collectAsState()
    val videoUri by controller.videoUri.collectAsState()
    val mode by controller.canvasBgMode.collectAsState()
    val dim by controller.bgDimAlpha.collectAsState()
    val glass by controller.glassAlpha.collectAsState()
    val border by controller.borderAlpha.collectAsState()
    val fontStyle by controller.fontStyle.collectAsState()
    val glassType by controller.glassType.collectAsState()
    val glassBlur by controller.glassBlurDp.collectAsState()
    val playerStyle by controller.playerStyle.collectAsState()
    val playerBg by controller.playerBgStyle.collectAsState()
    val seekStyle by controller.seekBarStyle.collectAsState()
    val coverInCover by controller.coverInCover.collectAsState()
    val ecoMode by controller.ecoMode.collectAsState()

    /** Блокировка по тарифу: [min] — минимальный тариф, при отказе показываем, какой нужен. */
    fun requireTier(min: Tier, featureName: String, action: () -> Unit) {
        if (tier.atLeast(min)) {
            action()
        } else {
            Toast.makeText(context, "$featureName — с тарифа ${min.label}", Toast.LENGTH_SHORT).show()
        }
    }
    fun lockOf(min: Tier): Tier? = if (tier.atLeast(min)) null else min

    val fontPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            when (val r = JarvisFonts.importFont(context, uri, limits.customFontSlots)) {
                is ImportResult.Ok -> {
                    controller.setFontStyle(2)
                    fontTick++
                    Toast.makeText(
                        context,
                        if (r.cyrillic) "Шрифт «${r.name}» подключён" else "Шрифт «${r.name}» подключён, но без кириллицы — русские буквы будут системными",
                        Toast.LENGTH_LONG
                    ).show()
                }
                ImportResult.NoSlots -> Toast.makeText(context, "Слоты шрифтов заняты (${tier.label}: ${limits.customFontSlots}). Удали старый.", Toast.LENGTH_LONG).show()
                ImportResult.BadFile -> Toast.makeText(context, "Нужен рабочий .ttf / .otf до 8 МБ", Toast.LENGTH_LONG).show()
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            controller.setVideoUri(uri.toString())
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF111316),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Кастомизация", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        when (tier) {
                            Tier.FREE -> "FREE · базовые лимиты"
                            Tier.CORE -> "CORE · расширенные лимиты"
                            Tier.APEX -> "APEX · максимум и все лимиты"
                        },
                        fontSize = 12.sp,
                        color = if (tier != Tier.FREE) preset.accent else Color.White.copy(alpha = 0.55f)
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (tier != Tier.FREE) preset.accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                        .border(1.dp, if (tier != Tier.FREE) preset.accent else Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        tier.label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (tier != Tier.FREE) preset.accent else Color.White.copy(alpha = 0.8f)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            val tabs = listOf("Вид и Шрифт", "Плеер", "Фон и FPS")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tabs.forEachIndexed { idx, label ->
                    val sel = tabIndex == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) preset.accent else Color.White.copy(alpha = 0.07f))
                            .clickable { tabIndex = idx }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) Color(0xFF06120D) else Color.White.copy(alpha = 0.85f),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            when (tabIndex) {
                0 -> {
                    SectionTitle("Палитра темы")
                    Spacer(Modifier.height(8.dp))
                    controller.presets.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { p ->
                                PresetTile(
                                    preset = p,
                                    selected = p.id == preset.id,
                                    lock = lockOf(p.minTier),
                                    onClick = {
                                        requireTier(p.minTier, "Тема «${p.name}»") { controller.selectPreset(p.id) }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    Spacer(Modifier.height(12.dp))
                    SectionTitle("Шрифт приложения")
                    Spacer(Modifier.height(8.dp))
                    val fonts = listOf(
                        0 to "Стандарт",
                        1 to "Моно",
                        2 to "Minecraft",
                        3 to "Готика"
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fonts.forEach { (id, label) ->
                            OptionPill(
                                label = label,
                                selected = fontStyle == id,
                                lock = null,
                                accent = preset.accent,
                                modifier = Modifier.weight(1f),
                                onClick = { controller.setFontStyle(id) }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    // Свой .ttf / .otf (для стиля «Minecraft»). Слоты зависят от тарифа.
                    val files = remember(fontTick, JarvisFonts.version) { JarvisFonts.list(context) }
                    val activeFont = remember(fontTick, JarvisFonts.version) { JarvisFonts.activeName(context) }
                    Text(
                        "Свой шрифт (.ttf): ${files.size}/${limits.customFontSlots}",
                        fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        files.forEach { f ->
                            OptionPill(
                                label = f.removeSuffix(".ttf").removeSuffix(".otf"),
                                selected = f == activeFont,
                                lock = null,
                                accent = preset.accent,
                                modifier = Modifier.width(130.dp),
                                onClick = {
                                    if (f == activeFont) JarvisFonts.delete(context, f)
                                    else { JarvisFonts.setActive(context, f); controller.setFontStyle(2) }
                                    fontTick++
                                }
                            )
                        }
                        OptionPill(
                            label = "+ Загрузить",
                            selected = false,
                            lock = lockOf(Tier.CORE),
                            accent = preset.accent,
                            modifier = Modifier.width(130.dp),
                            onClick = {
                                requireTier(Tier.CORE, "Свой шрифт") {
                                    fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/octet-stream"))
                                }
                            }
                        )
                    }
                    if (files.isNotEmpty()) {
                        Text("Тап по активному шрифту — удалить", fontSize = 10.sp, color = Color.White.copy(alpha = 0.4f), modifier = Modifier.padding(top = 4.dp))
                    }

                    Spacer(Modifier.height(18.dp))
                    SectionTitle("Стекло и прозрачность")
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OptionPill(
                            label = "Лёгкое 90 Гц",
                            selected = glassType == 0,
                            lock = null,
                            accent = preset.accent,
                            modifier = Modifier.weight(1f),
                            onClick = { controller.setGlassType(0) }
                        )
                        OptionPill(
                            label = "Глубокое Blur",
                            selected = glassType == 1,
                            lock = lockOf(Tier.CORE),
                            accent = preset.accent,
                            modifier = Modifier.weight(1f),
                            onClick = { requireTier(Tier.CORE, "Глубокое стекло") { controller.setGlassType(1) } }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    SliderRow("Прозрачность стекла", glass, 0.35f..0.95f, preset.accent) { controller.setGlassAlpha(it) }
                    SliderRow("Свечение рамок", border, 0.0f..0.40f, preset.accent) { controller.setBorderAlpha(it) }
                    if (tier.atLeast(Tier.CORE)) {
                        SliderRow("Размытие стекла", glassBlur / 22f, 0f..1f, preset.accent) {
                            controller.setGlassBlurDp(it * 22f)
                        }
                    }
                }

                1 -> {
                    SectionTitle("Стиль плеера")
                    Spacer(Modifier.height(8.dp))
                    val styles = listOf(
                        Triple(0, "Стандартный", Tier.FREE),
                        Triple(1, "Пластинка", Tier.FREE),
                        Triple(2, "Большой", Tier.CORE)
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        styles.forEach { (id, label, min) ->
                            OptionPill(
                                label = label,
                                selected = playerStyle == id,
                                lock = lockOf(min),
                                accent = preset.accent,
                                modifier = Modifier.weight(1f),
                                onClick = { requireTier(min, "Стиль «$label»") { controller.setPlayerStyle(id) } }
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    SectionTitle("Фон плеера")
                    Spacer(Modifier.height(8.dp))
                    val bgStyles = listOf(
                        Triple(0, "Объединённый", Tier.FREE),
                        Triple(1, "Нет", Tier.FREE),
                        Triple(2, "Оттенок", Tier.FREE),
                        Triple(3, "Обложка", Tier.CORE),
                        Triple(4, "Цвет", Tier.CORE)
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        bgStyles.forEach { (id, label, min) ->
                            OptionPill(
                                label = label,
                                selected = playerBg == id,
                                lock = lockOf(min),
                                accent = preset.accent,
                                modifier = Modifier.width(108.dp),
                                onClick = { requireTier(min, "Фон «$label»") { controller.setPlayerBgStyle(id) } }
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    SectionTitle("Ползунок перемотки (${limits.seekStyles} из 7)")
                    Spacer(Modifier.height(8.dp))
                    val seekStyles = listOf(
                        0 to "Классический",
                        1 to "Тонкий",
                        5 to "Волновой",
                        2 to "Плавный",
                        3 to "Волнистый",
                        4 to "Переливы",
                        6 to "Живая волна"
                    )
                    seekStyles.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (id, label) ->
                                val ok = seekStyleAllowed(id, tier)
                                val need = if (SEEK_STYLE_ORDER.indexOf(id) < Tier.CORE.limits.seekStyles) Tier.CORE else Tier.APEX
                                OptionPill(
                                    label = label,
                                    selected = seekStyle == id,
                                    lock = if (ok) null else need,
                                    accent = preset.accent,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        if (ok) controller.setSeekBarStyle(id)
                                        else Toast.makeText(context, "Ползунок «$label» — с тарифа ${need.label}", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Обложка в обложке", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                if (!tier.atLeast(Tier.CORE)) {
                                    Spacer(Modifier.width(6.dp))
                                    TierChip(preset.accent, Tier.CORE)
                                }
                            }
                            Text("Мини-капсула трека сверху на экране текста", fontSize = 11.sp, color = Color.White.copy(alpha = 0.55f))
                        }
                        Switch(
                            checked = coverInCover && tier.atLeast(Tier.CORE),
                            onCheckedChange = { v ->
                                requireTier(Tier.CORE, "Обложка в обложке") { controller.setCoverInCover(v) }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = preset.accent)
                        )
                    }
                }

                else -> {
                    SectionTitle("Оптимизация 90 Гц")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Режим стабильного FPS", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            Text("Облегчает частицы и отключает тяжёлое размытие", fontSize = 11.sp, color = Color.White.copy(alpha = 0.55f))
                        }
                        Switch(
                            checked = ecoMode,
                            onCheckedChange = { controller.setEcoMode(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = preset.accent)
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    SectionTitle("Анимация Canvas")
                    Spacer(Modifier.height(8.dp))
                    val labels = listOf(
                        Triple(0, "Нет", Tier.FREE),
                        Triple(1, "Лепестки", Tier.FREE),
                        Triple(2, "Сетка", Tier.CORE),
                        Triple(3, "Частицы", Tier.APEX)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        labels.forEach { (index, label, min) ->
                            OptionPill(
                                label = label,
                                selected = mode == index,
                                lock = lockOf(min),
                                accent = preset.accent,
                                modifier = Modifier.weight(1f),
                                onClick = { requireTier(min, "Эффект «$label»") { controller.setCanvasBgMode(index) } }
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    SectionTitle("Видео-фон (.mp4 / .webm)")
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionButton(
                            text = if (videoUri == null) "Выбрать видео" else "Сменить видео",
                            accent = preset.accent,
                            filled = true,
                            onClick = { videoPicker.launch(arrayOf("video/mp4", "video/webm")) },
                            modifier = Modifier.weight(1f)
                        )
                        ActionButton(
                            text = "Сбросить",
                            accent = preset.accent,
                            filled = false,
                            enabled = videoUri != null,
                            onClick = { controller.setVideoUri(null) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    SliderRow("Затемнение фона", dim, 0.05f..0.85f, preset.accent) { controller.setBgDimAlpha(it) }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TierChip(accent: Color, tier: Tier) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.22f))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(tier.label, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = accent)
    }
}

@Composable
private fun OptionPill(
    label: String,
    selected: Boolean,
    lock: Tier?,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (selected) accent else Color.White.copy(alpha = 0.09f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            maxLines = 1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else Color.White.copy(alpha = 0.85f)
        )
        if (lock != null) {
            Spacer(Modifier.width(4.dp))
            TierChip(accent, lock)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.9f))
}

@Composable
private fun PresetTile(
    preset: JarvisThemePreset,
    selected: Boolean,
    lock: Tier?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(preset.glassBg)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) preset.accent else Color.White.copy(alpha = 0.10f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(preset.accent)
        )
        Box(
            Modifier
                .padding(start = 4.dp)
                .size(12.dp)
                .clip(CircleShape)
                .background(preset.secondary)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = preset.name,
            fontSize = 12.sp,
            maxLines = 1,
            color = Color.White,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        if (lock != null) {
            TierChip(preset.accent, lock)
        }
    }
}

@Composable
private fun ActionButton(
    text: String,
    accent: Color,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(14.dp)
    val alpha = if (enabled) 1f else 0.4f
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (filled) accent.copy(alpha = 0.9f * alpha) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (filled) Color.Transparent else Color.White.copy(alpha = 0.14f * alpha + 0.02f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = if (filled) Color.Black.copy(alpha = alpha) else Color.White.copy(alpha = alpha)
        )
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    onChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 14.sp, color = Color.White.copy(alpha = 0.9f))
            Text("${(value * 100).toInt()}%", fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f))
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.15f)
            )
        )
    }
}
