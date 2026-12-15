package com.jarvis.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.ui.theme.J
import java.io.ByteArrayOutputStream

class Attached(val mime: String, val bytes: ByteArray, val name: String = "")

object AttachHub {
    var items by mutableStateOf<List<Attached>>(emptyList())
    var note by mutableStateOf("")

    fun add(a: Attached) {
        if (items.size < 6) items = items + a
    }

    fun remove(index: Int) {
        items = items.filterIndexed { i, _ -> i != index }
    }

    fun take(): List<Attached> {
        val t = items
        items = emptyList()
        return t
    }
}

object AttachHelper {
    private val textExt = listOf(".txt", ".md", ".csv", ".json", ".html", ".htm", ".css", ".js", ".kt", ".py", ".xml", ".srt", ".log", ".yml", ".yaml", ".ini", ".java", ".ts", ".tsx", ".sql", ".sh")

    private fun displayName(ctx: Context, uri: Uri): String {
        return try {
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else ""
            }.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    fun loadAny(ctx: Context, uri: Uri): Attached? {
        val mime = ctx.contentResolver.getType(uri).orEmpty()
        val name = displayName(ctx, uri)
        val lower = name.lowercase()
        if (mime.startsWith("image/")) {
            val a = load(ctx, uri)
            if (a == null) AttachHub.note = "Не удалось открыть картинку."
            return a?.let { Attached(it.mime, it.bytes, name) }
        }
        if (mime == "application/pdf" || lower.endsWith(".pdf")) {
            return try {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
                if (bytes.size > 12 * 1024 * 1024) {
                    AttachHub.note = "PDF больше 12 МБ, пока не поддерживается."
                    null
                } else {
                    Attached("application/pdf", bytes, name.ifBlank { "документ.pdf" })
                }
            } catch (_: Throwable) {
                null
            }
        }
        if (mime.startsWith("text/") || textExt.any { lower.endsWith(it) }) {
            return try {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
                Attached("text/plain", bytes.copyOf(minOf(bytes.size, 200_000)), name.ifBlank { "файл.txt" })
            } catch (_: Throwable) {
                null
            }
        }
        AttachHub.note = "Этот тип файла пока не поддерживается. Можно фото, PDF и текстовые файлы."
        return null
    }

    fun load(ctx: Context, uri: Uri, maxSide: Int = 1280): Attached? {
        return try {
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) sample *= 2
            val opts = BitmapFactory.Options()
            opts.inSampleSize = sample
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
            val out = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bmp
            }
            val baos = ByteArrayOutputStream()
            out.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            Attached("image/jpeg", baos.toByteArray())
        } catch (_: Throwable) {
            null
        }
    }
}

private fun decodeThumb(bytes: ByteArray): Bitmap? = try {
    val o = BitmapFactory.Options()
    o.inSampleSize = 8
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
} catch (_: Throwable) {
    null
}

@Composable
fun AttachStrip() {
    val items = AttachHub.items
    val j = J()
    if (AttachHub.note.isNotBlank()) {
        Text(AttachHub.note, color = j.warn, fontSize = 12.sp, modifier = Modifier.clickable { AttachHub.note = "" })
    }
    if (items.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { i, a ->
            Box {
                if (a.mime.startsWith("image/")) {
                    val bmp = remember(a) { decodeThumb(a.bytes) }
                    if (bmp != null) {
                        Image(
                            bmp.asImageBitmap(),
                            contentDescription = "Фото " + (i + 1),
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                } else {
                    Text(
                        "📄 " + a.name.take(22),
                        color = j.text,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(end = 18.dp).clip(RoundedCornerShape(10.dp)).padding(8.dp)
                    )
                }
                Text(
                    "✕",
                    color = j.bad,
                    modifier = Modifier.align(Alignment.TopEnd).clickable { AttachHub.remove(i) }.padding(4.dp)
                )
            }
        }
        Text("Файлов: " + items.size + ". Напишите, что с ними сделать.", color = j.muted, fontSize = 12.sp)
    }
}
