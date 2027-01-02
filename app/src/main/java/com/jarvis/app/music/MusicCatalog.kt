package com.jarvis.app.music

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jarvis.app.cloud.Tier
import com.jarvis.app.island.Entitlements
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
 * Настройки источников. Выбранные источники (сколько — зависит от тарифа) и необязательные ключи: часть каталогов закрыта без авторизации.
 *  - Spotify: анонимный токен веб-плеера может не выдаваться (Spotify закрывает его); запасной путь — свои Client ID / Secret
 *    с developer.spotify.com (client credentials).
 *  - Яндекс: токен OAuth нужен не всегда (зависит от региона и нагрузки).
 *  - VK: audio.search работает только с токеном пользователя; без него источник честно сообщает «нужен токен».
 */
class MusicConfig(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("jarvis_music_cfg", Context.MODE_PRIVATE)

    /** Предпочитать оригиналы без цензуры. */
    val preferUncensored: StateFlow<Boolean> = uncensored.asStateFlow()

    init {
        uncensored.value = prefs.getBoolean("prefer_uncensored", true)
    }

    fun setPreferUncensored(on: Boolean) {
        prefs.edit().putBoolean("prefer_uncensored", on).apply()
        uncensored.value = on
    }

    private val _sources = MutableStateFlow(loadSources())
    val activeSources: StateFlow<List<MusicSource>> = _sources.asStateFlow()

    /**
     * Ключи (Spotify Client ID / Secret, токены Яндекса и VK) лежат в зашифрованном хранилище (как ключ ИИ в SecureStore).
     * Если шифрование на устройстве недоступно, остаётся обычное: источники продолжают работать, ключи не теряются.
     * Старые значения из открытых настроек переносятся при первом запуске и удаляются оттуда.
     */
    private val secure: SharedPreferences = try {
        val key = MasterKey.Builder(context.applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context.applicationContext, "jarvis_music_keys", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        prefs
    }

    init {
        if (secure !== prefs) {
            val ed = secure.edit()
            val old = prefs.edit()
            for (k in KEY_NAMES) {
                val v = prefs.getString(k, null)
                if (!v.isNullOrEmpty()) {
                    if (secure.getString(k, null).isNullOrEmpty()) ed.putString(k, v)
                    old.remove(k)
                }
            }
            ed.apply()
            old.apply()
        }
    }

    private val _keysVersion = MutableStateFlow(0)

    /** Растёт при каждом сохранении ключей: каталоги по нему сбрасывают кэшированные токены. */
    val keysVersion: StateFlow<Int> = _keysVersion.asStateFlow()

    private fun get(k: String) = secure.getString(k, "").orEmpty()

    private fun put(k: String, v: String) {
        secure.edit().putString(k, v.trim()).apply()
        _keysVersion.value = _keysVersion.value + 1
    }

    var spotifyClientId: String
        get() = get("spotify_id")
        set(v) = put("spotify_id", v)
    var spotifyClientSecret: String
        get() = get("spotify_secret")
        set(v) = put("spotify_secret", v)
    var yandexToken: String
        get() = get("yandex_token")
        set(v) = put("yandex_token", v)
    var vkToken: String
        get() = get("vk_token")
        set(v) = put("vk_token", v)

    val hasSpotifyKeys: Boolean get() = spotifyClientId.isNotEmpty() && spotifyClientSecret.isNotEmpty()

    /** Источники с обязательным ключом показываются только когда он задан. */
    fun isAvailable(s: MusicSource): Boolean = when (s) {
        MusicSource.SPOTIFY -> hasSpotifyKeys
        MusicSource.VK -> vkToken.isNotEmpty()
        MusicSource.YANDEX -> yandexToken.isNotEmpty()
        MusicSource.LOCAL -> false
        else -> true
    }

    val availableSources: List<MusicSource> get() = MusicSource.searchables.filter(::isAvailable)

    /**
     * Выбранные источники без повторов, не больше лимита текущего тарифа ([maxActiveFor]).
     * Пустой список заменяется на YouTube.
     */
    fun setActiveSources(list: List<MusicSource>) {
        val clean = list.filter { it.searchable }.distinct().take(maxActiveFor(Entitlements.tier))
            .ifEmpty { listOf(MusicSource.YOUTUBE) }
        prefs.edit().putString("sources", clean.joinToString(",") { it.name }).apply()
        _sources.value = clean
    }

    /**
     * Сохранённый выбор читается БЕЗ усечения по тарифу: при запуске тариф ещё не пришёл из облака (там FREE),
     * и усечение стёрло бы выбор CORE/APEX. Лимит применяется на лету: см. [limited].
     */
    private fun loadSources(): List<MusicSource> =
        prefs.getString("sources", null).orEmpty().split(',')
            .mapNotNull { n -> MusicSource.searchables.firstOrNull { it.name == n.trim() } }
            .distinct().ifEmpty { listOf(MusicSource.YOUTUBE) }

    companion object {
        /** Один на процесс: читается и из подбора потока, где нет Context. */
        private val uncensored = MutableStateFlow(true)
        val uncensoredNow: Boolean get() = uncensored.value

        private val KEY_NAMES = listOf("spotify_id", "spotify_secret", "yandex_token", "vk_token")

        /**
         * Сколько площадок можно опрашивать одновременно:
         * FREE — одна, CORE — до трёх, APEX — без ограничений (все доступные).
         */
        fun maxActiveFor(tier: Tier): Int = when (tier) {
            Tier.FREE -> 1
            Tier.CORE -> 3
            Tier.APEX -> Int.MAX_VALUE
        }

        /** Список, урезанный до лимита тарифа (порядок выбора сохраняется), минимум один источник. */
        fun limited(list: List<MusicSource>, tier: Tier): List<MusicSource> =
            list.filter { it.searchable }.distinct().take(maxActiveFor(tier)).ifEmpty { listOf(MusicSource.YOUTUBE) }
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
