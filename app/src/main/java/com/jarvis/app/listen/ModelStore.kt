package com.jarvis.app.listen

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Маленькая русская модель Vosk качается в приватную папку. В APK её нет.
 */
object ModelStore {
    const val URL_ZIP = "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"
    private const val DIR_NAME = "vosk-model-small-ru-0.22"
    private const val MIN_BYTES = 20_000_000L

    val progress = MutableStateFlow(-1f)
    val note = MutableStateFlow("Модель офлайн-распознавания не скачана. Слово «Джарвис» в фоне не слушаю офлайн.")

    fun modelDir(context: Context): File? {
        val dir = File(context.filesDir, "vosk/$DIR_NAME")
        val marker = File(dir, "conf/model.conf")
        if (marker.exists() && dir.isDirectory) return dir
        val nested = dir.listFiles()?.firstOrNull { File(it, "conf/model.conf").exists() }
        return nested
    }

    fun ready(context: Context): Boolean {
        val ok = modelDir(context) != null
        ListenHub.modelReady = ok
        if (ok) {
            note.value = "Модель vosk-model-small-ru-0.22 на устройстве. Это офлайн-распознавание, не биометрия."
            ListenHub.modelNote = note.value
        }
        return ok
    }

    suspend fun download(context: Context): String = withContext(Dispatchers.IO) {
        val root = File(context.filesDir, "vosk").apply { mkdirs() }
        val zip = File(root, "model.zip")
        try {
            progress.value = 0f
            note.value = "Скачиваю модель с alphacephei.com…"
            ListenHub.modelNote = note.value
            downloadZip(zip)
            if (zip.length() < MIN_BYTES) {
                zip.delete()
                throw IllegalStateException("файл короче ожидаемого (${zip.length()} байт)")
            }
            progress.value = 0.9f
            note.value = "Распаковываю модель…"
            unzip(zip, root)
            zip.delete()
            val dir = modelDir(context) ?: throw IllegalStateException("в архиве нет conf/model.conf")
            progress.value = 1f
            ready(context)
            "Модель скачана: ${dir.name}. Можно включать фон."
        } catch (e: Exception) {
            progress.value = -1f
            val msg = "Не скачал модель: ${e.message ?: "ошибка"}. Фон сможет слушать только запасным SpeechRecognizer — он хуже по батарее и чаще требует интернет."
            note.value = msg
            ListenHub.modelReady = modelDir(context) != null
            ListenHub.modelNote = msg
            msg
        }
    }

    private fun downloadZip(target: File) {
        var have = if (target.exists()) target.length() else 0L
        val conn = URL(URL_ZIP).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
            conn.connect()
            val code = conn.responseCode
            if (code == 200) {
                have = 0
                target.delete()
            } else if (code != 206) {
                throw IllegalStateException("сервер ответил $code")
            }
            val totalHint = conn.getHeaderField("Content-Range")?.substringAfter("/")?.toLongOrNull()
                ?: (conn.contentLengthLong.takeIf { it > 0 }?.let { it + have })
            FileOutputStream(target, code == 206).use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        if (totalHint != null && totalHint > 0) {
                            progress.value = (have.toFloat() / totalHint.toFloat()).coerceIn(0f, 0.89f)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun unzip(zip: File, dest: File) {
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val out = File(dest, entry.name)
                val canon = dest.canonicalPath
                if (!out.canonicalPath.startsWith(canon + File.separator) && out.canonicalPath != canon) {
                    throw IllegalStateException("подозрительный путь в архиве")
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zis.copyTo(it) }
                }
                zis.closeEntry()
            }
        }
    }
}
