package com.jarvis.app.music

import android.content.Context
import com.jarvis.app.player.MediaHttp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Каталог одного источника: поиск метаданных. Полный поток при Play подбирается отдельно (StreamLinkResolver). */
interface MusicCatalog {
    val source: MusicSource

    /** Блокирующий вызов в корутине: выполняется на Dispatchers.IO репозитория. */
    @Throws(IOException::class)
    suspend fun search(query: String, limit: Int): CatalogResult
}

/**
 * Настройки источников. Выбранные источники (1 или 2) и необязательные ключи: часть каталогов закрыта без авторизации.
 *  - Spotify: анонимный токен веб-плеера может не выдаваться (Spotify закрывает его); запасной путь — свои Client ID / Secret
 *    с developer.spotify.com (client credentials).
 *  - Яндекс: токен OAuth нужен не всегда (зависит от региона и нагрузки).
 *  - VK: audio.search работает только с токеном пользователя; без него источник честно сообщает «нужен токен».
 */
class MusicConfig(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("jarvis_music_cfg", Context.MODE_PRIVATE)

    private val _sources = MutableStateFlow(loadSources())
    val activeSources: StateFlow<List<MusicSource>> = _sources.asStateFlow()

    var spotifyClientId: String
        get() = prefs.getString("spotify_id", "").orEmpty()
        set(v) { prefs.edit().putString("spotify_id", v.trim()).apply() }
    var spotifyClientSecret: String
        get() = prefs.getString("spotify_secret", "").orEmpty()
        set(v) { prefs.edit().putString("spotify_secret", v.trim()).apply() }
    var yandexToken: String
        get() = prefs.getString("yandex_token", "").orEmpty()
        set(v) { prefs.edit().putString("yandex_token", v.trim()).apply() }
    var vkToken: String
        get() = prefs.getString("vk_token", "").orEmpty()
        set(v) { prefs.edit().putString("vk_token", v.trim()).apply() }

    /** Один или два источника, без повторов. Пустой список заменяется на YouTube. */
    fun setActiveSources(list: List<MusicSource>) {
        val clean = list.distinct().take(MAX_ACTIVE).ifEmpty { listOf(MusicSource.YOUTUBE) }
        prefs.edit().putString("sources", clean.joinToString(",") { it.name }).apply()
        _sources.value = clean
    }

    private fun loadSources(): List<MusicSource> =
        prefs.getString("sources", null).orEmpty().split(',')
            .mapNotNull { n -> MusicSource.values().firstOrNull { it.name == n.trim() } }
            .distinct().take(MAX_ACTIVE).ifEmpty { listOf(MusicSource.YOUTUBE) }

    companion object {
        const val MAX_ACTIVE = 2
    }
}

/** Общие помощники REST-каталогов. */
internal object CatalogHttp {
    /** Тот же пул соединений, что у плеера, но с общим таймаутом на вызов: поиск не должен висеть. */
    private val client by lazy {
        MediaHttp.client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun getJson(url: String, headers: Map<String, String> = emptyMap()): JSONObject {
        val b = Request.Builder().url(url).header("User-Agent", MediaHttp.USER_AGENT)
        for ((k, v) in headers) b.header(k, v)
        return execute(b.build())
    }

    fun postForm(url: String, form: Map<String, String>, headers: Map<String, String> = emptyMap()): JSONObject {
        val body = okhttp3.FormBody.Builder().apply { for ((k, v) in form) add(k, v) }.build()
        val b = Request.Builder().url(url).post(body).header("User-Agent", MediaHttp.USER_AGENT)
        for ((k, v) in headers) b.header(k, v)
        return execute(b.build())
    }

    private fun execute(req: Request): JSONObject =
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw HttpFailure(resp.code, text.take(200))
            try {
                JSONObject(text)
            } catch (e: Exception) {
                throw IOException("Некорректный ответ сервера", e)
            }
        }
}

internal class HttpFailure(val code: Int, val body: String) : IOException("HTTP $code")

internal fun JSONObject.str(name: String): String = optString(name, "").let { if (it == "null") "" else it }
