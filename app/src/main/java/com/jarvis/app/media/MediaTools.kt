package com.jarvis.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.ImagePrompts
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.LlmException
import com.jarvis.app.brain.LlmGate
import com.jarvis.app.brain.ToolCall
import com.jarvis.app.brain.ToolHandler
import com.jarvis.app.island.IslandAction
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.IslandBus
import com.jarvis.app.island.IslandItem
import com.jarvis.app.island.Kind
import com.jarvis.app.island.Tone
import com.jarvis.app.ui.saveImageToGallery
import com.jarvis.app.ui.saveVideoToGallery
import com.jarvis.app.ui.shareImage
import com.jarvis.app.ui.shareMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Инструменты роутера: generate_image, generate_music, generate_video.
 * Работают в фоне: Джарвис отвечает сразу, прогресс идёт в остров, готовый файл появляется карточкой в чате.
 */
object MediaTools {
    private const val PROGRESS_ID = "media_progress"
    private const val RESULT_ID = "media_result"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)

    fun register(app: JarvisApp) {
        JarvisBrain.register("generate_image", ToolHandler { call, text -> start(app, "image", call, text) })
        JarvisBrain.register("generate_music", ToolHandler { call, text -> start(app, "music", call, text) })
        JarvisBrain.register("generate_video", ToolHandler { call, text -> start(app, "video", call, text) })
    }

    private fun start(app: JarvisApp, kind: String, call: ToolCall, text: String): String? {
        if (kind != "music" && ImagePrompts.isForbidden(text + " " + call.promptEn)) return "Такое я не рисую."
        if (!running.compareAndSet(false, true)) return "Я ещё делаю прошлый медиафайл. Дай ему закончить."
        scope.launch {
            try {
                when (kind) {
                    "image" -> image(app, call, text)
                    "music" -> music(app, call, text)
                    else -> video(app, call, text)
                }
            } catch (e: LlmException) {
                fail(app, e.message ?: "Не получилось.")
            } catch (e: Exception) {
                fail(app, "Сбой: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                IslandBus.remove(PROGRESS_ID)
                running.set(false)
            }
        }
        return null
    }

    // ------------------------------------------------------------ фото

    private fun image(app: JarvisApp, call: ToolCall, text: String) {
        progress(app, "Рисую…")
        val prompt = MediaGeneratorEngine.improvePrompt(app, "image", call.promptEn, text)
        val res = MediaGeneratorEngine.generateImage(app, prompt, call.params.optString("aspect", "square"))
        val ext = when {
            res.mime.contains("png") -> "png"
            res.mime.contains("webp") -> "webp"
            else -> "jpg"
        }
        val dir = File(app.filesDir, "images").apply { mkdirs() }
        val file = File(dir, "img_${System.currentTimeMillis()}.$ext")
        file.writeBytes(res.bytes)
        app.chat.add("assistant", "Фото готово (${res.source}).", file.absolutePath)
        val bmp = decodeSmall(res.bytes)
        islandResult(
            app, "Фото готово", res.source, "", bmp,
            listOf(
                IslandAction("Сохранить", Tone.POSITIVE) { toast(app, saveImageToGallery(app, file.absolutePath)) },
                IslandAction("Поделиться", Tone.ACCENT) { shareImage(app, file.absolutePath) }
            )
        )
        sayDone(app)
    }

    // ------------------------------------------------------------ музыка

    private fun music(app: JarvisApp, call: ToolCall, text: String) {
        progress(app, "Сочиняю…")
        val bpm = call.params.optInt("bpm", 0)
        var prompt = MediaGeneratorEngine.improvePrompt(app, "music", call.promptEn, text)
        if (bpm in 40..220 && !prompt.contains("BPM", true)) prompt += ", $bpm BPM"
        val dur = call.params.optInt("duration_sec", 20).coerceIn(5, 30)
        val res = MediaGeneratorEngine.generateMusic(app, prompt, dur, call.params.optBoolean("vocals", false)) { progress(app, it) }
        val saved = if (res.publicPath.isNotBlank()) "\nСохранён: ${res.publicPath}" else "\nВ Music/Jarvis сохранить не удалось, трек лежит в приложении."
        app.chat.add("assistant", "Трек готов (${res.source}).$saved", "", res.file.absolutePath, "audio")
        islandResult(
            app, "Трек готов", res.source, if (res.publicPath.isNotBlank()) res.publicPath else "", null,
            listOf(IslandAction("Поделиться", Tone.ACCENT) { shareMedia(app, res.file.absolutePath, "audio/*") })
        )
        sayDone(app)
    }

    // ------------------------------------------------------------ видео

    private fun video(app: JarvisApp, call: ToolCall, text: String) {
        progress(app, "Видео: готовлю кадр…")
        val prompt = MediaGeneratorEngine.improvePrompt(app, "video", call.promptEn, text)
        val res = MediaGeneratorEngine.generateVideo(app, prompt) { progress(app, it) }
        app.chat.add("assistant", "Видео готово (${res.source}).", "", res.file.absolutePath, "video")
        islandResult(
            app, "Видео готово", res.source, "", null,
            listOf(
                IslandAction("Сохранить", Tone.POSITIVE) { toast(app, saveVideoToGallery(app, res.file.absolutePath)) },
                IslandAction("Поделиться", Tone.ACCENT) { shareMedia(app, res.file.absolutePath, "video/mp4") }
            )
        )
        sayDone(app)
    }

    // ------------------------------------------------------------ остров и чат

    private fun progress(app: JarvisApp, title: String) {
        if (!IslandApi.enabled(app)) return
        IslandBus.post(IslandItem(PROGRESS_ID, Kind.SITE_PROGRESS).apply {
            this.title = title
            indeterminate = true
        })
    }

    private fun islandResult(app: JarvisApp, title: String, sub: String, body: String, image: Bitmap?, actions: List<IslandAction>) {
        if (!IslandApi.enabled(app)) return
        IslandBus.post(IslandItem(RESULT_ID, Kind.ANSWER).apply {
            this.title = title
            subtitle = sub
            this.body = body
            this.image = image
            this.actions = actions
            ttlMs = 25_000L
        })
    }

    private fun toast(app: JarvisApp, msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(app, msg, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun fail(app: JarvisApp, msg: String) {
        if (LlmGate.cancelled) {
            app.chat.add("error", "Остановлено.")
            return
        }
        app.chat.add("error", msg)
    }

    private fun sayDone(app: JarvisApp) {
        if (app.secure.ttsEnabled()) app.tts.speak("Готово.")
    }

    private fun decodeSmall(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (o.outWidth / sample > 900) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
