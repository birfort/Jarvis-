package com.jarvis.app.brain

import org.json.JSONObject

object GitHubPublisher {
    private fun call(method: String, url: String, token: String, body: String?): Pair<Int, String> {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.setRequestProperty("Authorization", "Bearer " + token)
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        conn.setRequestProperty("User-Agent", "Birfort")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to text
    }

    private fun repoBranch(owner: String, repo: String, token: String): String {
        if (owner.isBlank() || repo.isBlank() || token.isBlank()) {
            throw LlmException("Укажите владельца, репозиторий и токен GitHub.")
        }
        val info = call("GET", "https://api.github.com/repos/" + owner + "/" + repo, token, null)
        if (info.first == 404) throw LlmException("Репозиторий " + owner + "/" + repo + " не найден. Создайте его на GitHub (публичный).")
        if (info.first == 401 || info.first == 403) {
            throw LlmException("GitHub не принял токен (" + info.first + "). Нужен доступ к этому репозиторию: Contents и Pages, чтение и запись.")
        }
        return try {
            JSONObject(info.second).optString("default_branch", "main").ifBlank { "main" }
        } catch (_: Exception) {
            "main"
        }
    }

    fun urlFor(owner: String, repo: String, slug: String): String {
        val host = owner.lowercase() + ".github.io"
        return if (repo.lowercase() == host) "https://" + host + "/" + slug + "/" else "https://" + host + "/" + repo + "/" + slug + "/"
    }

    private fun putFile(base: String, token: String, branch: String, path: String, bytes: ByteArray, message: String) {
        val existing = call("GET", base + "/contents/" + path + "?ref=" + branch, token, null)
        val sha = if (existing.first == 200) {
            try {
                JSONObject(existing.second).optString("sha")
            } catch (_: Exception) {
                ""
            }
        } else {
            ""
        }
        val body = JSONObject()
            .put("message", message)
            .put("content", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
            .put("branch", branch)
        if (sha.isNotBlank()) body.put("sha", sha)
        val put = call("PUT", base + "/contents/" + path, token, body.toString())
        if (put.first !in 200..299) throw LlmException("GitHub ответил " + put.first + ": " + put.second.take(200))
    }

    fun publish(owner: String, repo: String, token: String, slug: String, html: String): String {
        val branch = repoBranch(owner, repo, token)
        val base = "https://api.github.com/repos/" + owner + "/" + repo
        try {
            call("POST", base + "/pages", token, JSONObject().put("source", JSONObject().put("branch", branch).put("path", "/")).toString())
        } catch (_: Exception) {
        }
        putFile(base, token, branch, slug + "/index.html", html.toByteArray(Charsets.UTF_8), "Birfort: " + slug)
        return urlFor(owner, repo, slug)
    }

    fun uploadFile(owner: String, repo: String, token: String, path: String, bytes: ByteArray) {
        val branch = repoBranch(owner, repo, token)
        putFile("https://api.github.com/repos/" + owner + "/" + repo, token, branch, path, bytes, "Birfort: " + path)
    }
}
