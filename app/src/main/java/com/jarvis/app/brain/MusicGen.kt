package com.jarvis.app.brain

import org.json.JSONArray
import org.json.JSONObject

object MusicGen {
    class Result(val audio: ByteArray, val mime: String, val lyrics: String)

    fun generate(key: String, model: String, prompt: String): Result {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO").put("TEXT")))
        val conn = java.net.URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
            .openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 20000
        conn.readTimeout = 900_000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", key)
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val raw = if (stream == null) "" else String(stream.use { it.readBytes() }, Charsets.UTF_8)
        conn.disconnect()
        if (code !in 200..299) {
            val hint = when (code) {
                429 -> " Нет квоты на музыку: Lyria пока в предпросмотре, на бесплатном ключе она может быть недоступна."
                401, 403 -> " Ключ не подходит для музыки."
                400, 404 -> " Модель музыки не найдена или запрос не подошёл. Попробуйте другую модель."
                else -> ""
            }
            throw LlmException("Музыка: ошибка " + code + "." + hint)
        }
        val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw LlmException("Музыка: модель не вернула ответ (возможно, запрос отклонён).")
        var audio: ByteArray? = null
        var mime = "audio/mpeg"
        val lyrics = StringBuilder()
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
            if (inline != null && audio == null) {
                audio = android.util.Base64.decode(inline.getString("data"), android.util.Base64.DEFAULT)
                mime = inline.optString("mimeType", inline.optString("mime_type", "audio/mpeg"))
            } else if (p.has("text")) {
                lyrics.append(p.optString("text")).append("\n")
            }
        }
        if (audio == null || audio.isEmpty()) throw LlmException("Музыка: ответ без аудио. " + lyrics.toString().take(200))
        return Result(audio, mime, lyrics.toString().trim())
    }
}
