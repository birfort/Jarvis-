package com.jarvis.app.ui

import android.content.Intent
import android.media.MediaPlayer
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.jarvis.app.media.MediaGeneratorEngine
import com.jarvis.app.ui.theme.J
import com.jarvis.app.voice.AudioDecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Компактный плеер трека с волной прямо в сообщении чата. */
@Composable
fun AudioCard(path: String) {
    val j = J()
    val peaks by produceState(FloatArray(0), path) {
        value = withContext(Dispatchers.IO) {
            try {
                AudioDecode.wavPeaks(File(path), 48)
            } catch (_: Exception) {
                FloatArray(0)
            }
        }
    }
    var player by remember(path) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(path) { mutableStateOf(false) }
    var progress by remember(path) { mutableStateOf(0f) }
    DisposableEffect(path) {
        onDispose {
            try {
                player?.release()
            } catch (_: Exception) {
            }
        }
    }
    LaunchedEffect(playing) {
        while (playing) {
            val p = player
            if (p != null && p.duration > 0) progress = p.currentPosition / p.duration.toFloat()
            delay(100)
        }
    }
    Row(
        Modifier.widthIn(max = 320.dp).fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = {
            try {
                val p = player ?: MediaPlayer().apply {
                    setDataSource(path)
                    prepare()
                    setOnCompletionListener {
                        playing = false
                        progress = 0f
                        it.seekTo(0)
                    }
                }.also { player = it }
                if (playing) {
                    p.pause()
                    playing = false
                } else {
                    p.start()
                    playing = true
                }
            } catch (_: Exception) {
                playing = false
            }
        }) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null, tint = j.accent)
        }
        Canvas(Modifier.weight(1f).height(36.dp)) {
            val n = if (peaks.isEmpty()) 48 else peaks.size
            val gap = 2.dp.toPx()
            val bar = (size.width - gap * (n - 1)) / n
            for (i in 0 until n) {
                val v = if (peaks.isEmpty()) 0.2f else peaks[i]
                val h = size.height * v
                val done = (i + 1f) / n <= progress
                drawRoundRect(
                    color = if (done) j.accent else j.muted,
                    topLeft = Offset(i * (bar + gap), (size.height - h) / 2f),
                    size = Size(bar, h),
                    cornerRadius = CornerRadius(bar / 2f)
                )
            }
        }
    }
}

/** Видеолуп без звука, зациклен. */
@Composable
fun VideoCard(path: String) {
    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                setVideoPath(path)
                setOnPreparedListener { mp ->
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    start()
                }
            }
        },
        modifier = Modifier.fillMaxWidth().height(190.dp).padding(top = 6.dp)
    )
}

fun saveVideoToGallery(ctx: android.content.Context, path: String): String {
    val f = File(path)
    if (!f.exists()) return "Файл уже удалён."
    val saved = MediaGeneratorEngine.saveToPublic(ctx, f, "Jarvis_${System.currentTimeMillis()}.mp4", "video/mp4", "Movies")
    return if (saved.isBlank()) "Не удалось сохранить: система не дала доступ к памяти." else "Сохранено: $saved"
}

fun shareMedia(ctx: android.content.Context, path: String, mime: String) {
    val file = File(path)
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "Поделиться").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** PDF из бизнес-модуля: имя файла, «Открыть». */
@Composable
fun DocCard(path: String) {
    val j = J()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Text("📄 " + File(path).name, color = j.text, modifier = Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = {
            try {
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(path))
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                shareMedia(ctx, path, "application/pdf")
            }
        }) { androidx.compose.material3.Text("Открыть") }
    }
}

/** Готовый сайт: предпросмотр (мобильный/десктоп/код) и экспорт. */
@Composable
fun SiteCard(path: String) {
    val j = J()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val slug = File(path).nameWithoutExtension
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Text("🌐 $slug.html", color = j.text, modifier = Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = { WebPreviewActivity.start(ctx, slug) }) { androidx.compose.material3.Text("Предпросмотр") }
    }
}
