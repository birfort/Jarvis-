package com.jarvis.app.ui.dotify

import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

private val TAU: Float = (2.0 * PI).toFloat()

// ───────────────────────────── МОДЕЛЬ ТЕМЫ ─────────────────────────────

data class JarvisThemePreset(
    val id: String,
    val name: String,
    val accent: Color,
    val secondary: Color,
    val glassBg: Color,
    val glassBorder: Color
)

// ───────────────────────────── КОНТРОЛЛЕР ─────────────────────────────

class ThemeController(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("jarvis_theme_prefs", Context.MODE_PRIVATE)

    val presets: List<JarvisThemePreset> = listOf(
        JarvisThemePreset(
            id = "sakura_midnight", name = "Sakura Midnight",
            accent = Color(0xFF2EE59D), secondary = Color(0xFFFF8FB1),
            glassBg = Color(0xFF14171A), glassBorder = Color(0xFFBFFFE6)
        ),
        JarvisThemePreset(
            id = "cyber_cyan", name = "Cyber Cyan",
            accent = Color(0xFF00E5FF), secondary = Color(0xFF7C4DFF),
            glassBg = Color(0xFF0A1519), glassBorder = Color(0xFF9CF3FF)
        ),
        JarvisThemePreset(
            id = "obsidian_void", name = "Obsidian Void",
            accent = Color(0xFFE6E6EA), secondary = Color(0xFF8A8F98),
            glassBg = Color(0xFF060607), glassBorder = Color(0xFFFFFFFF)
        ),
        JarvisThemePreset(
            id = "crimson_emo", name = "Crimson Emo",
            accent = Color(0xFFFF2D4A), secondary = Color(0xFFB00020),
            glassBg = Color(0xFF150708), glassBorder = Color(0xFFFF8A96)
        ),
        JarvisThemePreset(
            id = "neon_pink", name = "Neon Glitch Pink",
            accent = Color(0xFFFF2BD6), secondary = Color(0xFFFF5CAA),
            glassBg = Color(0xFF130613), glassBorder = Color(0xFFFFA3EC)
        ),
        JarvisThemePreset(
            id = "tokyo_rain", name = "Tokyo Rain",
            accent = Color(0xFF8B7CFF), secondary = Color(0xFFC77DFF),
            glassBg = Color(0xFF0E1030), glassBorder = Color(0xFFB7B0FF)
        ),
        JarvisThemePreset(
            id = "toxic_matrix", name = "Toxic Matrix",
            accent = Color(0xFFB6FF00), secondary = Color(0xFF00FF66),
            glassBg = Color(0xFF07110A), glassBorder = Color(0xFFD9FF7A)
        ),
        JarvisThemePreset(
            id = "frost_glass", name = "Frost Glass",
            accent = Color(0xFF7CC8FF), secondary = Color(0xFFDDF1FF),
            glassBg = Color(0xFF244560), glassBorder = Color(0xFFEAF6FF)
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

    private val _bgDimAlpha = MutableStateFlow(prefs.getFloat(KEY_DIM, 0.45f).coerceIn(0.10f, 0.85f))
    val bgDimAlpha: StateFlow<Float> = _bgDimAlpha.asStateFlow()

    private val _glassAlpha = MutableStateFlow(prefs.getFloat(KEY_GLASS, 0.78f).coerceIn(0.35f, 0.95f))
    val glassAlpha: StateFlow<Float> = _glassAlpha.asStateFlow()

    private val _borderAlpha = MutableStateFlow(prefs.getFloat(KEY_BORDER, 0.10f).coerceIn(0.0f, 0.40f))
    val borderAlpha: StateFlow<Float> = _borderAlpha.asStateFlow()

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
        val x = v.coerceIn(0.10f, 0.85f)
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

    private companion object {
        const val KEY_PRESET = "preset_id"
        const val KEY_VIDEO = "video_uri"
        const val KEY_MODE = "canvas_mode"
        const val KEY_DIM = "bg_dim"
        const val KEY_GLASS = "glass_alpha"
        const val KEY_BORDER = "border_alpha"
    }
}

// ───────────────────────────── ЖИВОЙ ФОН ─────────────────────────────

@Composable
fun LiveGlassBackground(controller: ThemeController, modifier: Modifier = Modifier) {
    val preset by controller.currentPreset.collectAsState()
    val videoUri by controller.videoUri.collectAsState()
    val mode by controller.canvasBgMode.collectAsState()
    val dim by controller.bgDimAlpha.collectAsState()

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
        } else {
            AnimatedCanvasLayer(
                mode = mode,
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

// ───────────────────────────── ВИДЕО ─────────────────────────────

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

// ───────────────────────────── CANVAS-АНИМАЦИИ ─────────────────────────────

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
    accent: Color,
    secondary: Color,
    modifier: Modifier = Modifier
) {
    if (mode == 0) return

    val transition = rememberInfiniteTransition(label = "bgLoop")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 30000, easing = LinearEasing)),
        label = "bgT"
    )

    val petals = remember {
        val r = Random(7)
        List(34) {
            Petal(
                x0 = r.nextFloat(),
                phase = r.nextFloat(),
                size = 9f + r.nextFloat() * 17f,
                speed = 1 + r.nextInt(3),
                amp = 0.02f + r.nextFloat() * 0.06f,
                swayK = 1 + r.nextInt(3),
                rot0 = r.nextFloat() * 360f,
                rotSpeed = 1 + r.nextInt(3),
                alpha = 0.55f + r.nextFloat() * 0.4f,
                tint = r.nextInt(PetalColors.size)
            )
        }
    }
    val particles = remember {
        val r = Random(21)
        List(42) {
            Particle(
                x0 = r.nextFloat(),
                y0 = r.nextFloat(),
                speed = 1 + r.nextInt(2),
                amp = 0.01f + r.nextFloat() * 0.05f,
                k = 1 + r.nextInt(3),
                phase = r.nextFloat(),
                radius = 1.5f + r.nextFloat() * 2.5f
            )
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (mode) {
            1 -> {
                for (p in petals) {
                    val prog = (p.phase + t * p.speed) % 1f
                    val y = -0.1f * h + prog * 1.2f * h
                    val x = (p.x0 + sin(TAU * (t * p.swayK + p.phase)) * p.amp) * w
                    val sz = p.size.dp.toPx()
                    val rot = p.rot0 + t * 360f * p.rotSpeed
                    val col = PetalColors[p.tint].copy(alpha = p.alpha)
                    rotate(degrees = rot, pivot = Offset(x, y)) {
                        drawOval(
                            color = col,
                            topLeft = Offset(x - sz / 2f, y - sz * 0.3f),
                            size = Size(sz, sz * 0.6f)
                        )
                        drawOval(
                            color = Color.White.copy(alpha = 0.18f * p.alpha),
                            topLeft = Offset(x - sz * 0.35f, y - sz * 0.18f),
                            size = Size(sz * 0.5f, sz * 0.22f)
                        )
                    }
                }
            }

            2 -> {
                val horizon = h * 0.52f
                // свечение горизонта
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondary.copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(w / 2f, horizon),
                        radius = w * 0.6f
                    ),
                    radius = w * 0.6f,
                    center = Offset(w / 2f, horizon)
                )
                val lines = 14
                for (i in -lines..lines) {
                    val xb = w / 2f + i * (w * 0.14f)
                    drawLine(
                        color = accent.copy(alpha = 0.35f),
                        start = Offset(w / 2f, horizon),
                        end = Offset(xb, h),
                        strokeWidth = 1.2.dp.toPx()
                    )
                }
                val rows = 10
                for (k in 0 until rows) {
                    val frac = ((k + t * rows) % rows) / rows
                    val y = horizon + (h - horizon) * frac * frac
                    drawLine(
                        color = accent.copy(alpha = 0.10f + 0.50f * frac),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = (0.8f + 1.6f * frac).dp.toPx()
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
                val pts = ArrayList<Offset>(particles.size)
                for (p in particles) {
                    val y = (((p.y0 - t * p.speed) % 1f) + 1f) % 1f
                    val x = (p.x0 + sin(TAU * (t * p.k + p.phase)) * p.amp)
                    pts.add(Offset(x * w, y * h))
                }
                val maxDist = 120.dp.toPx()
                for (i in pts.indices) {
                    for (j in i + 1 until pts.size) {
                        val d = hypot(pts[i].x - pts[j].x, pts[i].y - pts[j].y)
                        if (d < maxDist) {
                            drawLine(
                                color = accent.copy(alpha = 0.28f * (1f - d / maxDist)),
                                start = pts[i],
                                end = pts[j],
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }
                }
                for (i in pts.indices) {
                    val r = particles[i].radius.dp.toPx()
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.5f), Color.Transparent),
                            center = pts[i],
                            radius = r * 4f
                        ),
                        radius = r * 4f,
                        center = pts[i]
                    )
                    drawCircle(color = Color.White.copy(alpha = 0.85f), radius = r, center = pts[i])
                }
            }
        }
    }
}

// ───────────────────────────── СТЕКЛЯННАЯ КАРТОЧКА ─────────────────────────────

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
    val shape = RoundedCornerShape(cornerRadius)

    Column(
        modifier = modifier
            .clip(shape)
            .background(preset.glassBg.copy(alpha = glassAlpha))
            .border(1.dp, preset.glassBorder.copy(alpha = borderAlpha), shape),
        content = content
    )
}

// ───────────────────────────── НАСТРОЙКИ ТЕМЫ ─────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSettingsSheet(controller: ThemeController, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val preset by controller.currentPreset.collectAsState()
    val videoUri by controller.videoUri.collectAsState()
    val mode by controller.canvasBgMode.collectAsState()
    val dim by controller.bgDimAlpha.collectAsState()
    val glass by controller.glassAlpha.collectAsState()
    val border by controller.borderAlpha.collectAsState()

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: SecurityException) {
                // разрешение не удалось закрепить — видео будет работать до перезапуска
            } catch (e: Exception) {
                // игнорируем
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
            Text("Оформление", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(4.dp))
            Text("Темы, живой фон и стекло", fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f))

            Spacer(Modifier.height(18.dp))
            SectionTitle("Тема")
            Spacer(Modifier.height(8.dp))
            controller.presets.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    row.forEach { p ->
                        PresetTile(
                            preset = p,
                            selected = p.id == preset.id,
                            onClick = { controller.selectPreset(p.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
            }

            Spacer(Modifier.height(8.dp))
            SectionTitle("Видео-фон")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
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
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (videoUri == null) "Сейчас: анимированный Canvas-фон (.mp4 / .webm из галереи)"
                else "Видео зациклено и без звука",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.5f)
            )

            Spacer(Modifier.height(18.dp))
            SectionTitle("Анимация Canvas")
            Spacer(Modifier.height(8.dp))
            val labels = listOf("Нет", "Лепестки", "Сетка", "Частицы")
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                labels.forEachIndexed { index, label ->
                    val selected = mode == index
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) preset.accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                            .border(
                                1.dp,
                                if (selected) preset.accent else Color.White.copy(alpha = 0.08f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { controller.setCanvasBgMode(index) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            maxLines = 1,
                            color = if (selected) preset.accent else Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            SliderRow("Затемнение фона", dim, 0.10f..0.85f, preset.accent) { controller.setBgDimAlpha(it) }
            SliderRow("Плотность стекла", glass, 0.35f..0.95f, preset.accent) { controller.setGlassAlpha(it) }
            SliderRow("Свечение рамок", border, 0.0f..0.40f, preset.accent) { controller.setBorderAlpha(it) }

            Spacer(Modifier.height(24.dp))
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
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(preset.accent)
        )
        Box(
            Modifier
                .padding(start = 4.dp)
                .size(14.dp)
                .clip(CircleShape)
                .background(preset.secondary)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = preset.name,
            fontSize = 12.sp,
            maxLines = 2,
            color = Color.White,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween) {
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
