package com.jarvis.app.brain

import com.jarvis.app.model.LlmConfig
import com.jarvis.app.model.LlmProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class LlmException(message: String, val httpCode: Int = 0) : Exception(message)

class LlmClient {
    fun complete(config: LlmConfig, system: String, user: String, maxTokens: Int = 1024): String {
        if (config.apiKey.isBlank()) {
            throw LlmException("Нет API-ключа. Откройте Настройки и вставьте ключ выбранного провайдера.")
        }
        val model = config.model.ifBlank { config.provider.defaultModel }
        return try {
            when (config.provider) {
                LlmProvider.CLAUDE -> callClaude(config.apiKey, model, system, user, maxTokens)
                LlmProvider.GEMINI -> callGemini(config.apiKey, model, system, user, maxTokens)
                LlmProvider.GROK -> callGrok(config.apiKey, model, system, user, maxTokens)
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw LlmException("Таймаут: провайдер не ответил вовремя.")
        } catch (e: UnknownHostException) {
            throw LlmException("Нет интернета или адрес провайдера не найден.")
        } catch (e: ConnectException) {
            throw LlmException("Не удалось подключиться к провайдеру. Проверьте интернет.")
        } catch (e: SSLException) {
            throw LlmException("Ошибка защищённого соединения с провайдером.")
        } catch (e: Exception) {
            throw LlmException("Сетевая ошибка: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun callClaude(key: String, model: String, system: String, user: String, maxTokens: Int): String {
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
        val result = post(
            "https://api.anthropic.com/v1/messages",
            mapOf(
                "x-api-key" to key,
                "anthropic-version" to "2023-06-01"
            ),
            body.toString()
        )
        ensureOk(result)
        val json = parseJson(result.body)
        val content = json.optJSONArray("content") ?: throw LlmException("Пустой ответ Claude.")
        val text = buildString {
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") append(block.optString("text"))
            }
        }.trim()
        if (text.isBlank()) throw LlmException("Claude не вернул текст.")
        return text
    }

    private fun callGemini(key: String, model: String, system: String, user: String, maxTokens: Int): String {
        val encoded = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$encoded:generateContent"
        val body = JSONObject()
            .put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", user)))
                )
            )
            .put(
                "generationConfig",
                JSONObject().put("temperature", 0.2).put("maxOutputTokens", maxTokens)
            )
        val result = post(url, mapOf("x-goog-api-key" to key), body.toString())
        ensureOk(result)
        val json = parseJson(result.body)
        val candidates = json.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val feedback = json.optJSONObject("promptFeedback")?.toString().orEmpty()
            throw LlmException("Gemini не вернул ответ. ${safeSnippet(feedback)}")
        }
        val parts = candidates.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: throw LlmException("Пустой ответ Gemini.")
        val text = buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                append(part.optString("text"))
            }
        }.trim()
        if (text.isBlank()) throw LlmException("Gemini не вернул текст.")
        return text
    }

    private fun callGrok(key: String, model: String, system: String, user: String, maxTokens: Int): String {
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.2)
            .put("max_tokens", maxTokens)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", user))
            )
        val result = post(
            "https://api.x.ai/v1/chat/completions",
            mapOf("Authorization" to "Bearer $key"),
            body.toString()
        )
        ensureOk(result)
        val json = parseJson(result.body)
        val message = json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?: throw LlmException("Пустой ответ Grok.")
        val text = contentToString(message.opt("content")).trim()
        if (text.isBlank()) throw LlmException("Grok не вернул текст.")
        return text
    }

    fun chat(config: LlmConfig, system: String, turns: List<Pair<String, String>>, maxTokens: Int = 900): String {
        if (config.apiKey.isBlank()) {
            throw LlmException("Нет API-ключа. Откройте Настройки → ИИ-мозг и вставьте ключ.")
        }
        if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
        val model = config.model.ifBlank { config.provider.defaultModel }
        val clean = turns.filter { it.second.isNotBlank() }.takeLast(20)
        if (clean.isEmpty()) throw LlmException("Пустой запрос.")
        return try {
            when (config.provider) {
                LlmProvider.CLAUDE -> chatClaude(config.apiKey, model, system, clean, maxTokens)
                LlmProvider.GEMINI -> chatGemini(config.apiKey, model, system, clean, maxTokens)
                LlmProvider.GROK -> chatGrok(config.apiKey, model, system, clean, maxTokens)
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw LlmException("Таймаут: провайдер не ответил вовремя.")
        } catch (e: UnknownHostException) {
            throw LlmException("Нет интернета или адрес провайдера не найден.")
        } catch (e: ConnectException) {
            throw LlmException("Не удалось подключиться к провайдеру. Проверьте интернет.")
        } catch (e: SSLException) {
            throw LlmException("Ошибка защищённого соединения с провайдером.")
        } catch (e: Exception) {
            if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
            throw LlmException("Сетевая ошибка: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun chatClaude(key: String, model: String, system: String, turns: List<Pair<String, String>>, maxTokens: Int): String {
        val messages = JSONArray()
        turns.forEach { (role, text) ->
            val r = if (role == "assistant") "assistant" else "user"
            messages.put(JSONObject().put("role", r).put("content", text))
        }
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", messages)
        val result = post(
            "https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"),
            body.toString()
        )
        ensureOk(result)
        val json = parseJson(result.body)
        val content = json.optJSONArray("content") ?: throw LlmException("Пустой ответ Claude.")
        return buildString {
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") append(block.optString("text"))
            }
        }.trim().ifBlank { throw LlmException("Claude не вернул текст.") }
    }

    private fun chatGemini(key: String, model: String, system: String, turns: List<Pair<String, String>>, maxTokens: Int): String {
        val encoded = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$encoded:generateContent"
        val contents = JSONArray()
        turns.forEach { (role, text) ->
            val r = if (role == "assistant") "model" else "user"
            contents.put(
                JSONObject()
                    .put("role", r)
                    .put("parts", JSONArray().put(JSONObject().put("text", text)))
            )
        }
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.7).put("maxOutputTokens", maxTokens))
        val result = post(url, mapOf("x-goog-api-key" to key), body.toString())
        ensureOk(result)
        val json = parseJson(result.body)
        val parts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw LlmException("Пустой ответ Gemini.")
        return buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                append(part.optString("text"))
            }
        }.trim().ifBlank { throw LlmException("Gemini не вернул текст.") }
    }

    private fun chatGrok(key: String, model: String, system: String, turns: List<Pair<String, String>>, maxTokens: Int): String {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        turns.forEach { (role, text) ->
            val r = if (role == "assistant") "assistant" else "user"
            messages.put(JSONObject().put("role", r).put("content", text))
        }
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.7)
            .put("max_tokens", maxTokens)
            .put("messages", messages)
        val result = post("https://api.x.ai/v1/chat/completions", mapOf("Authorization" to "Bearer $key"), body.toString())
        ensureOk(result)
        val json = parseJson(result.body)
        val message = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
            ?: throw LlmException("Пустой ответ Grok.")
        return contentToString(message.opt("content")).trim().ifBlank { throw LlmException("Grok не вернул текст.") }
    }

    fun completeVision(config: LlmConfig, system: String, user: String, jpeg: ByteArray, maxTokens: Int = 700): String {
        if (config.provider == LlmProvider.GROK && !config.model.contains("vision", true)) {
            throw LlmException("Эта модель Grok не принимает скриншоты. Агент пойдёт только по дереву экрана.")
        }
        val b64 = android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)
        val model = config.model.ifBlank { config.provider.defaultModel }
        return try {
            when (config.provider) {
                LlmProvider.CLAUDE -> callClaudeVision(config.apiKey, model, system, user, b64, maxTokens)
                LlmProvider.GEMINI -> callGeminiVision(config.apiKey, model, system, user, b64, maxTokens)
                LlmProvider.GROK -> callGrok(config.apiKey, model, system, user, maxTokens)
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: Exception) {
            throw LlmException("Ошибка запроса со снимком: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun callClaudeVision(key: String, model: String, system: String, user: String, b64: String, maxTokens: Int): String {
        val content = JSONArray()
            .put(
                JSONObject().put("type", "image").put(
                    "source",
                    JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", b64)
                )
            )
            .put(JSONObject().put("type", "text").put("text", user))
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val result = post(
            "https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"),
            body.toString()
        )
        ensureOk(result)
        val json = parseJson(result.body)
        val blocks = json.optJSONArray("content") ?: throw LlmException("Пустой ответ Claude.")
        return buildString {
            for (i in 0 until blocks.length()) {
                val block = blocks.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") append(block.optString("text"))
            }
        }.trim().ifBlank { throw LlmException("Claude не вернул текст по снимку.") }
    }

    private fun callGeminiVision(key: String, model: String, system: String, user: String, b64: String, maxTokens: Int): String {
        val encoded = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$encoded:generateContent"
        val parts = JSONArray()
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
            .put(JSONObject().put("text", user))
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("temperature", 0.2).put("maxOutputTokens", maxTokens))
        val result = post(url, mapOf("x-goog-api-key" to key), body.toString())
        ensureOk(result)
        val json = parseJson(result.body)
        val outParts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw LlmException("Gemini не вернул ответ по снимку.")
        return buildString {
            for (i in 0 until outParts.length()) {
                val part = outParts.optJSONObject(i) ?: continue
                if (!part.optBoolean("thought", false)) append(part.optString("text"))
            }
        }.trim().ifBlank { throw LlmException("Gemini не вернул текст по снимку.") }
    }

    fun completeVisionMulti(config: LlmConfig, system: String, user: String, images: List<ByteArray>, maxTokens: Int = 1500, pdfs: List<ByteArray> = emptyList()): String {
        if (images.isEmpty() && pdfs.isEmpty()) return complete(config, system, user, maxTokens)
        if (config.provider == LlmProvider.GROK) {
            throw LlmException("Для работы с фото и файлами нужен Claude или Gemini: Grok здесь их не принимает.")
        }
        val model = config.model.ifBlank { config.provider.defaultModel }
        val b64s = images.map { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }
        val pdf64 = pdfs.map { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }
        return try {
            when (config.provider) {
                LlmProvider.CLAUDE -> callClaudeVisionMulti(config.apiKey, model, system, user, b64s, pdf64, maxTokens)
                else -> callGeminiVisionMulti(config.apiKey, model, system, user, b64s, pdf64, maxTokens)
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: Exception) {
            throw LlmException("Ошибка запроса с файлами: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    private fun callClaudeVisionMulti(key: String, model: String, system: String, user: String, b64s: List<String>, pdf64: List<String>, maxTokens: Int): String {
        val content = JSONArray()
        for (d in pdf64) {
            content.put(
                JSONObject().put("type", "document").put(
                    "source",
                    JSONObject().put("type", "base64").put("media_type", "application/pdf").put("data", d)
                )
            )
        }
        for (b64 in b64s) {
            content.put(
                JSONObject().put("type", "image").put(
                    "source",
                    JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", b64)
                )
            )
        }
        content.put(JSONObject().put("type", "text").put("text", user))
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val result = post(
            "https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"),
            body.toString(),
            limit = 8_000_000
        )
        ensureOk(result)
        val json = parseJson(result.body)
        val blocks = json.optJSONArray("content") ?: throw LlmException("Пустой ответ Claude.")
        return buildString {
            for (i in 0 until blocks.length()) {
                val block = blocks.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") append(block.optString("text"))
            }
        }.trim().ifBlank { throw LlmException("Claude не вернул текст.") }
    }

    private fun callGeminiVisionMulti(key: String, model: String, system: String, user: String, b64s: List<String>, pdf64: List<String>, maxTokens: Int): String {
        val encoded = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/" + encoded + ":generateContent"
        val parts = JSONArray()
        for (d in pdf64) {
            parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "application/pdf").put("data", d)))
        }
        for (b64 in b64s) {
            parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
        }
        parts.put(JSONObject().put("text", user))
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("temperature", 0.5).put("maxOutputTokens", maxTokens))
        val result = post(url, mapOf("x-goog-api-key" to key), body.toString(), limit = 8_000_000)
        ensureOk(result)
        val json = parseJson(result.body)
        val outParts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw LlmException("Gemini не вернул ответ.")
        return buildString {
            for (i in 0 until outParts.length()) {
                val part = outParts.optJSONObject(i) ?: continue
                if (!part.optBoolean("thought", false)) append(part.optString("text"))
            }
        }.trim().ifBlank { throw LlmException("Gemini не вернул текст.") }
    }

    private fun contentToString(content: Any?): String {
        return when (content) {
            null, JSONObject.NULL -> ""
            is String -> content
            is JSONArray -> buildString {
                for (i in 0 until content.length()) {
                    val item = content.opt(i)
                    if (item is JSONObject) append(item.optString("text"))
                    else if (item is String) append(item)
                }
            }
            else -> content.toString()
        }
    }

    private fun post(url: String, headers: Map<String, String>, json: String, readMs: Int = 45_000, limit: Int = 1_000_000): HttpResult {
        if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
        val conn = (URL(url).openConnection() as HttpURLConnection)
        LlmGate.attach(conn)
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            val bigOut = Regex("\"(?:max_tokens|maxOutputTokens)\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            conn.readTimeout = if (bigOut > 3000) 600_000 else readMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Jarvis/1.5 (Android)")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return HttpResult(code, readLimited(stream, limit))
        } catch (e: Exception) {
            if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
            throw e
        } finally {
            LlmGate.detach(conn)
            conn.disconnect()
        }
    }

    private fun ensureOk(result: HttpResult) {
        if (result.code in 200..299) return
        val snippet = safeSnippet(result.body)
        when (result.code) {
            401, 403 -> throw LlmException("Неверный API-ключ или нет доступа (${result.code}). Проверьте ключ и имя модели.")
            429 -> throw LlmException("Превышен лимит запросов провайдера (429). Подождите и повторите.")
            400, 404 -> throw LlmException("Провайдер отклонил запрос (${result.code}). Проверьте имя модели. $snippet")
            else -> throw LlmException("Ошибка провайдера (${result.code}). $snippet")
        }
    }

    private fun parseJson(body: String): JSONObject {
        return try {
            JSONObject(body)
        } catch (_: Exception) {
            throw LlmException("Ответ провайдера не похож на JSON.")
        }
    }

    private fun readLimited(stream: InputStream?, limit: Int = 1_000_000): String {
        if (stream == null) return ""
        return stream.use { input ->
            val reader = InputStreamReader(input, Charsets.UTF_8)
            val buf = CharArray(4096)
            val sb = StringBuilder()
            while (sb.length < limit) {
                val n = reader.read(buf)
                if (n < 0) break
                sb.append(buf, 0, minOf(n, limit - sb.length))
            }
            sb.toString()
        }
    }

    private fun safeSnippet(body: String): String {
        if (body.isBlank()) return ""
        val msg = try {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message").orEmpty().ifBlank { obj.optString("message") }
        } catch (_: Exception) {
            ""
        }
        val raw = msg.ifBlank { body }
        return raw.replace(Regex("[A-Za-z0-9_\\-]{24,}"), "…").replace('\n', ' ').take(180)
    }

    private data class HttpResult(val code: Int, val body: String)
}
