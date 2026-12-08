package com.jarvis.app.brain

import android.util.Base64
import com.jarvis.app.model.LlmConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Картинки: Gemini generateContent (модель gemini-2.5-flash-image, официальный REST)
 * или xAI POST /v1/images/generations (модель grok-imagine-image-2.0, response_format=b64_json).
 * Claude картинки не рисует — для этого отдельный ключ.
 */
object ImageGen {
    const val GEMINI_MODEL = "gemini-2.5-flash-image"
    const val GROK_MODEL = "grok-imagine-image-2.0"

    fun generate(provider: String, key: String, model: String, prompt: String): Pair<ByteArray, String> {
        if (key.isBlank()) {
            throw LlmException("Нет ключа для картинок. Claude их не рисует: в Настройках → Картинки укажите ключ Gemini или Grok.")
        }
        if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
        val clean = prompt.trim().take(2000)
        if (clean.length < 2) throw LlmException("Слишком короткий запрос для картинки.")
        return when (provider) {
            "grok" -> grok(key, model.ifBlank { GROK_MODEL }, clean)
            else -> gemini(key, model.ifBlank { GEMINI_MODEL }, clean)
        }
    }

    private fun gemini(key: String, model: String, prompt: String): Pair<ByteArray, String> {
        val encoded = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$encoded:generateContent"
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
            )
        val result = post(url, mapOf("x-goog-api-key" to key), body.toString())
        ensure(result)
        val json = JSONObject(result.second)
        val parts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: throw LlmException(geminiWhy(json))
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val inline = part.optJSONObject("inline_data") ?: part.optJSONObject("inlineData") ?: continue
            val data = inline.optString("data").ifBlank { inline.optString("data") }
            if (data.isBlank()) continue
            val mime = inline.optString("mime_type").ifBlank { inline.optString("mimeType") }.ifBlank { "image/png" }
            val bytes = Base64.decode(data, Base64.DEFAULT)
            if (bytes.isEmpty()) continue
            return bytes to mime
        }
        val text = buildString {
            for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
        }.trim()
        throw LlmException(
            if (text.isNotBlank()) "Gemini не вернул картинку. $text".take(240)
            else "Gemini не вернул картинку. Проверьте, что ключ имеет доступ к модели $model (часто это платный тариф)."
        )
    }

    private fun geminiWhy(json: JSONObject): String {
        val block = json.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        if (block.isNotBlank()) return "Gemini отклонил запрос ($block). Политику контента не обхожу."
        return "Gemini не вернул изображение. Проверьте имя модели и доступ ключа."
    }

    private fun grok(key: String, model: String, prompt: String): Pair<ByteArray, String> {
        val body = JSONObject()
            .put("model", model)
            .put("prompt", prompt)
            .put("n", 1)
            .put("response_format", "b64_json")
            .put("quality", "low")
        val result = post(
            "https://api.x.ai/v1/images/generations",
            mapOf("Authorization" to "Bearer $key"),
            body.toString()
        )
        ensure(result)
        val json = JSONObject(result.second)
        val first = json.optJSONArray("data")?.optJSONObject(0)
            ?: throw LlmException("Grok не вернул картинку. Нужен ключ с доступом к генерации изображений.")
        val b64 = first.optString("b64_json")
        if (b64.isNotBlank()) {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            if (bytes.isEmpty()) throw LlmException("Grok вернул пустую картинку.")
            val mime = first.optString("mime_type").ifBlank { "image/jpeg" }
            return bytes to mime
        }
        val url = first.optString("url")
        if (url.startsWith("https://")) {
            val bytes = download(url)
            return bytes to "image/jpeg"
        }
        throw LlmException("Grok не приложил файл картинки. Проверьте модель $model и тариф ключа.")
    }

    private fun download(url: String): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        LlmGate.attach(conn)
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 45_000
            conn.instanceFollowRedirects = false
            if (conn.responseCode !in 200..299) throw LlmException("Не скачал картинку по ссылке провайдера (${conn.responseCode}).")
            val bytes = readBytes(conn.inputStream, 8_000_000)
            if (bytes.isEmpty()) throw LlmException("Пустой файл картинки.")
            return bytes
        } finally {
            LlmGate.detach(conn)
            conn.disconnect()
        }
    }

    private fun post(url: String, headers: Map<String, String>, json: String): Pair<Int, String> {
        if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
        val conn = (URL(url).openConnection() as HttpURLConnection)
        LlmGate.attach(conn)
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20_000
            conn.readTimeout = 90_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Jarvis/1.5 (Android)")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to readText(stream, 12_000_000)
        } catch (e: LlmException) {
            throw e
        } catch (e: Exception) {
            if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
            throw LlmException("Сеть картинок: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            LlmGate.detach(conn)
            conn.disconnect()
        }
    }

    private fun ensure(result: Pair<Int, String>) {
        if (result.first in 200..299) return
        val snippet = result.second.replace(Regex("[A-Za-z0-9_\\-]{24,}"), "…").replace('\n', ' ').take(180)
        when (result.first) {
            401, 403 -> throw LlmException("Ключ картинок отклонён (${result.first}). Нужен доступ к генерации, у части тарифов его нет.")
            429 -> throw LlmException("Нет квоты на картинки (429). На бесплатном ключе Gemini генерация недоступна: нужен платный тариф. Если оплата уже подключена, подождите несколько минут.")
            else -> throw LlmException("Провайдер картинок ответил ${result.first}. $snippet")
        }
    }

    private fun readText(stream: InputStream?, limit: Int): String {
        if (stream == null) return ""
        val bytes = readBytes(stream, limit)
        return bytes.toString(Charsets.UTF_8)
    }

    private fun readBytes(stream: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < limit) {
            val n = stream.read(buf)
            if (n < 0) break
            val take = minOf(n, limit - total)
            out.write(buf, 0, take)
            total += take
        }
        return out.toByteArray()
    }

    fun generateFree(prompt: String): Pair<ByteArray, String> {
        val q = java.net.URLEncoder.encode(prompt.take(900), "UTF-8").replace("+", "%20")
        val seed = (System.currentTimeMillis() % 100000L).toInt()
        val url = "https://image.pollinations.ai/prompt/" + q + "?width=1024&height=1024&nologo=true&model=flux&seed=" + seed
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 20000
        conn.readTimeout = 120000
        conn.setRequestProperty("User-Agent", "Birfort/2.1 (Android)")
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw LlmException(
                if (code == 429) "Бесплатный сервис картинок просит подождать (лимит примерно один запрос в 15 секунд). Повторите позже."
                else "Бесплатный сервис картинок ответил ошибкой " + code + "."
            )
        }
        val type = conn.contentType ?: "image/jpeg"
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        if (bytes.size < 2000) throw LlmException("Бесплатный сервис вернул пустую картинку.")
        return bytes to (if (type.startsWith("image/")) type.substringBefore(';') else "image/jpeg")
    }

    fun extension(mime: String): String = when {
        mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
        mime.contains("webp") -> "webp"
        else -> "png"
    }

    fun configHint(provider: String, model: String): LlmConfig {
        val p = if (provider == "grok") com.jarvis.app.model.LlmProvider.GROK else com.jarvis.app.model.LlmProvider.GEMINI
        return LlmConfig(p, "", model)
    }
}
