package com.jarvis.app.media

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.ChatTurn
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.LlmException
import com.jarvis.app.brain.LlmGate
import com.jarvis.app.voice.AudioDecode
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder

/** Фото (FLUX), музыка (MusicGen / Suno-шлюз) и видео (image-to-video). Все ответы — готовые файлы. */
object MediaGeneratorEngine {
    class ImageResult(val bytes: ByteArray, val mime: String, val source: String)
    class MusicResult(val file: File, val mime: String, val source: String, val publicPath: String)
    class VideoResult(val file: File, val source: String)

    private val HF_BASES = listOf(
        "https://router.huggingface.co/hf-inference/models/",
        "https://api-inference.huggingface.co/models/"
    )

    fun mediaDir(app: Context): File = File(app.filesDir, "media").apply { mkdirs() }

    // ------------------------------------------------------------ промпты

    private fun isEnglish(s: String) = s.isNotEmpty() && s.count { it.code < 128 } >= s.length * 0.92

    /** Переводит просьбу на английский и дописывает профессиональные теги. Если роутер уже дал хороший промпт — берёт его. */
    fun improvePrompt(app: JarvisApp, kind: String, routerPrompt: String, userText: String): String {
        if (isEnglish(routerPrompt) && routerPrompt.length >= 40) return routerPrompt.take(1200)
        val base = routerPrompt.ifBlank { userText }
        val system = when (kind) {
            "music" -> "Translate the request to English and expand it into a professional text-to-music prompt: genre, instruments, atmosphere, mixing character and tempo in BPM. One paragraph, up to 60 words. Return only the prompt."
            "video" -> "Translate the request to English and expand it into a professional text-to-video prompt: subject, motion, camera movement, light and mood. One paragraph, up to 70 words. Return only the prompt."
            else -> "Translate the request to English and expand it into a professional image prompt: subject, lighting, style, composition, lens and quality tags. One paragraph, up to 80 words. Return only the prompt."
        }
        return try {
            JarvisBrain.complete(app.v6, system, listOf(ChatTurn("user", base.take(800))), 300, temperature = 0.6)
                .trim().trim('"').take(1200).ifBlank { base }
        } catch (e: LlmException) {
            if (LlmGate.cancelled) throw e
            base.take(1200)
        }
    }

    // ------------------------------------------------------------ фото

    fun generateImage(app: JarvisApp, prompt: String, aspect: String = "square"): ImageResult {
        val (w, h) = when (aspect) {
            "portrait" -> 768 to 1344
            "landscape" -> 1344 to 768
            else -> 1024 to 1024
        }
        try {
            return pollinations(prompt, w, h)
        } catch (e: LlmException) {
            if (LlmGate.cancelled) throw e
            val token = app.v6.hfToken()
            if (token.isBlank()) throw LlmException(e.message + " Резерв HuggingFace не настроен: добавьте токен в Настройках → ИИ-Ядро v6.0.")
            val (bytes, mime) = hfPost(token, "black-forest-labs/FLUX.1-schnell", JSONObject().put("inputs", prompt), 150)
            if (!mime.startsWith("image/")) throw LlmException("HuggingFace вернул не картинку.")
            return ImageResult(bytes, mime, "HuggingFace FLUX.1-schnell")
        }
    }

    private fun pollinations(prompt: String, w: Int, h: Int): ImageResult {
        val q = URLEncoder.encode(prompt.take(900), "UTF-8").replace("+", "%20")
        val seed = (System.currentTimeMillis() % 100000L).toInt()
        val url = "https://image.pollinations.ai/prompt/$q?model=flux&nologo=true&width=$w&height=$h&seed=$seed"
        val req = Request.Builder().url(url).header("User-Agent", "Birfort/6.0 (Android)").build()
        val call = JarvisBrain.httpClient(180).newCall(req)
        return try {
            call.execute().use { r ->
                if (!r.isSuccessful) {
                    throw LlmException(if (r.code == 429) "Pollinations просит подождать (лимит запросов)." else "Pollinations ответил ошибкой ${r.code}.")
                }
                val type = r.header("Content-Type").orEmpty().substringBefore(';').ifBlank { "image/jpeg" }
                val bytes = r.body?.bytes() ?: ByteArray(0)
                if (!type.startsWith("image/") || bytes.size < 2000) throw LlmException("Pollinations вернул пустую картинку.")
                ImageResult(bytes, type, "Pollinations FLUX")
            }
        } catch (e: IOException) {
            if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
            throw LlmException("Pollinations недоступен: ${e.message ?: e.javaClass.simpleName}.")
        }
    }

    // ------------------------------------------------------------ HuggingFace

    private fun hfPost(token: String, model: String, body: JSONObject, readSec: Long): Pair<ByteArray, String> {
        var lastError = "HuggingFace не ответил."
        for (base in HF_BASES) {
            var attempt = 0
            while (attempt < 5) {
                if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
                attempt++
                val req = Request.Builder().url(base + model)
                    .header("Authorization", "Bearer $token")
                    .header("x-wait-for-model", "true")
                    .header("x-use-cache", "false")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                try {
                    JarvisBrain.httpClient(readSec).newCall(req).execute().use { r ->
                        val type = r.header("Content-Type").orEmpty().substringBefore(';').trim()
                        val bytes = r.body?.bytes() ?: ByteArray(0)
                        when {
                            r.isSuccessful && !type.contains("json") -> return bytes to type
                            r.code == 503 -> {
                                val wait = try {
                                    JSONObject(String(bytes)).optDouble("estimated_time", 15.0)
                                } catch (_: Exception) {
                                    15.0
                                }
                                lastError = "Модель ${model.substringAfter('/')} загружается на сервере."
                                Thread.sleep((wait.coerceIn(5.0, 40.0) * 1000).toLong())
                            }
                            r.code == 401 || r.code == 403 -> throw LlmException("Токен HuggingFace не подходит для $model (${r.code}).")
                            r.code == 429 -> throw LlmException("Лимит HuggingFace исчерпан. Подождите или возьмите другой токен.")
                            r.code == 404 || r.code == 410 -> {
                                lastError = "Модель $model недоступна на этом эндпоинте (${r.code})."
                                attempt = 99
                            }
                            else -> {
                                val msg = try {
                                    JSONObject(String(bytes)).optString("error")
                                } catch (_: Exception) {
                                    ""
                                }
                                throw LlmException("HuggingFace: ошибка ${r.code}. ${msg.take(160)}")
                            }
                        }
                    }
                } catch (e: IOException) {
                    if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
                    lastError = "HuggingFace недоступен: ${e.message ?: e.javaClass.simpleName}."
                    attempt = 99
                }
            }
        }
        throw LlmException(lastError)
    }

    // ------------------------------------------------------------ музыка

    fun generateMusic(app: JarvisApp, prompt: String, durationSec: Int, vocals: Boolean, status: (String) -> Unit): MusicResult {
        val cfg = app.v6
        val dir = mediaDir(app)
        val stamp = System.currentTimeMillis()
        if (cfg.sunoToken().isNotBlank() && cfg.sunoUrl().startsWith("http")) {
            try {
                status("Suno пишет трек с вокалом…")
                val mp3 = File(dir, "track_$stamp.mp3")
                mp3.writeBytes(sunoGenerate(cfg.sunoUrl(), cfg.sunoToken(), prompt, vocals))
                return MusicResult(mp3, "audio/mpeg", "Suno", saveToPublic(app, mp3, "Jarvis_$stamp.mp3", "audio/mpeg", "Music"))
            } catch (e: LlmException) {
                if (LlmGate.cancelled) throw e
                status("Suno не ответил, пробую MusicGen…")
            }
        }
        val token = cfg.hfToken()
        if (token.isBlank()) throw LlmException("Для музыки нужен токен HuggingFace (Настройки → ИИ-Ядро v6.0). Это бесплатно.")
        val tokens = (durationSec.coerceIn(5, 30) * 50)
        val body = JSONObject().put("inputs", prompt).put("parameters", JSONObject().put("max_new_tokens", tokens))
        var result: Pair<ByteArray, String>? = null
        var failure: LlmException? = null
        for (model in listOf("facebook/musicgen-medium", "facebook/musicgen-stereo-large")) {
            try {
                status("MusicGen (${model.substringAfter('/')}) сочиняет…")
                result = hfPost(token, model, body, 420)
                break
            } catch (e: LlmException) {
                if (LlmGate.cancelled) throw e
                failure = e
            }
        }
        val (bytes, mime) = result ?: throw (failure ?: LlmException("MusicGen не ответил."))
        if (!mime.startsWith("audio/")) throw LlmException("MusicGen вернул не аудио ($mime).")
        val ext = when {
            mime.contains("flac") -> "flac"
            mime.contains("wav") || mime.contains("wave") -> "wav"
            mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
            else -> "bin"
        }
        val raw = File(dir, "raw_$stamp.$ext")
        raw.writeBytes(bytes)
        val wav = File(dir, "track_$stamp.wav")
        try {
            if (ext == "wav") raw.copyTo(wav, true) else AudioDecode.writeWav(wav, AudioDecode.decode(raw.absolutePath))
        } catch (e: Exception) {
            raw.delete()
            throw LlmException("Не удалось обработать аудио: ${e.message ?: e.javaClass.simpleName}")
        }
        raw.delete()
        return MusicResult(wav, "audio/wav", "MusicGen", saveToPublic(app, wav, "Jarvis_$stamp.wav", "audio/wav", "Music"))
    }

    /** Клиент шлюза suno-api (POST /api/generate). Официального публичного API у Suno нет, адрес шлюза задаёте вы. */
    private fun sunoGenerate(base: String, token: String, prompt: String, vocals: Boolean): ByteArray {
        val body = JSONObject().put("prompt", prompt).put("make_instrumental", !vocals).put("wait_audio", true)
        val req = Request.Builder().url("$base/api/generate")
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val client = JarvisBrain.httpClient(600)
        try {
            val audioUrl = client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw LlmException("Suno-шлюз: ошибка ${r.code}.")
                val arr = try {
                    JSONArray(text)
                } catch (_: Exception) {
                    JSONArray().put(JSONObject(text))
                }
                arr.optJSONObject(0)?.optString("audio_url").orEmpty()
            }
            if (!audioUrl.startsWith("http")) throw LlmException("Suno-шлюз не вернул ссылку на аудио.")
            return client.newCall(Request.Builder().url(audioUrl).build()).execute().use { r ->
                if (!r.isSuccessful) throw LlmException("Не удалось скачать трек Suno (${r.code}).")
                r.body?.bytes() ?: throw LlmException("Пустой трек Suno.")
            }
        } catch (e: IOException) {
            throw LlmException("Suno-шлюз недоступен: ${e.message ?: e.javaClass.simpleName}.")
        }
    }

    // ------------------------------------------------------------ видео

    fun generateVideo(app: JarvisApp, prompt: String, status: (String) -> Unit): VideoResult {
        status("Строю ключевой кадр (FLUX)…")
        val key = generateImage(app, prompt, "landscape")
        val dir = mediaDir(app)
        val stamp = System.currentTimeMillis()
        val out = File(dir, "video_$stamp.mp4")
        val token = app.v6.hfToken()
        if (token.isNotBlank()) {
            val b64 = Base64.encodeToString(key.bytes, Base64.NO_WRAP)
            val body = JSONObject().put("inputs", b64).put("parameters", JSONObject().put("prompt", prompt))
            for (model in listOf("Wan-AI/Wan2.2-I2V-A14B", "THUDM/CogVideoX-5b-I2V")) {
                try {
                    status("Оживляю кадр (${model.substringAfter('/')})…")
                    val (bytes, mime) = hfPost(token, model, body, 600)
                    if (mime.startsWith("video/") && bytes.size > 5000) {
                        out.writeBytes(bytes)
                        return VideoResult(out, model.substringAfter('/'))
                    }
                } catch (e: LlmException) {
                    if (LlmGate.cancelled) throw e
                }
            }
        }
        status("Сервис оживления недоступен, собираю луп на телефоне…")
        val bmp = BitmapFactory.decodeByteArray(key.bytes, 0, key.bytes.size)
            ?: throw LlmException("Не удалось прочитать ключевой кадр.")
        try {
            ParallaxVideo.render(bmp, out, 4, 24)
        } catch (e: Exception) {
            throw LlmException("Видео не собралось: ${e.message ?: e.javaClass.simpleName}")
        }
        return VideoResult(out, "локальный параллакс-луп из кадра FLUX")
    }

    // ------------------------------------------------------------ сохранение

    /**
     * Копирует файл в Music/Jarvis, Movies/Jarvis, Documents/Jarvis или Download/Jarvis (folder: Music, Movies, Documents, Download).
     * Возвращает понятный путь или пустую строку, если система не дала записать.
     */
    fun saveToPublic(ctx: Context, src: File, name: String, mime: String, folder: String): String {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val (rel, table) = when (folder) {
                    "Movies" -> Environment.DIRECTORY_MOVIES to MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    "Documents" -> Environment.DIRECTORY_DOCUMENTS to MediaStore.Files.getContentUri("external")
                    "Download" -> Environment.DIRECTORY_DOWNLOADS to MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    else -> Environment.DIRECTORY_MUSIC to MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$rel/Jarvis")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = ctx.contentResolver
                val uri: Uri = resolver.insert(table, values) ?: return ""
                resolver.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o) } } ?: return ""
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "$rel/Jarvis/$name"
            } else {
                val dirName = when (folder) {
                    "Movies" -> Environment.DIRECTORY_MOVIES
                    "Documents" -> Environment.DIRECTORY_DOCUMENTS
                    "Download" -> Environment.DIRECTORY_DOWNLOADS
                    else -> Environment.DIRECTORY_MUSIC
                }
                val dir = File(Environment.getExternalStoragePublicDirectory(dirName), "Jarvis").apply { mkdirs() }
                val dst = File(dir, name)
                src.copyTo(dst, true)
                MediaScannerConnection.scanFile(ctx, arrayOf(dst.absolutePath), arrayOf(mime), null)
                "$dirName/Jarvis/$name"
            }
        } catch (_: Exception) {
            ""
        }
    }
}
