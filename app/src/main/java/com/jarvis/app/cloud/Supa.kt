package com.jarvis.app.cloud

import java.util.concurrent.ConcurrentHashMap
import com.jarvis.app.data.SecureStore
import android.content.Context
import com.jarvis.app.JarvisApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * anon-ключ публичный по дизайну Supabase: он ничего не открывает сам по себе,
 * всю защиту держат RLS-политики и проверки внутри RPC на сервере.
 */
object SupaConfig {
    const val URL = "https://ufyzbxjfkiseqzjhqzxd.supabase.co"
    const val ANON_KEY =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InVmeXpieGpma2lzZXF6amhxenhkIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTY2MTM1MTQsImV4cCI6MjExMjE4OTUxNH0.pe_9uLMwnIGVPFjC3Nf8ybiKV_8bclLBMWk7eZ2cN_M"
    val WS_URL: String
        get() = URL.replaceFirst("https://", "wss://") + "/realtime/v1/websocket?apikey=" + ANON_KEY + "&vsn=1.0.0"
}

class SupaException(val status: Int, val code: String, override val message: String) : Exception(message) {
    val isNetwork: Boolean get() = status == 0
}

data class Session(val access: String, val refresh: String, val userId: String, val expiresAtSec: Long)

/**
 * Единый источник сессии после входа по email: токены ведёт supabase-kt (JarvisCloudManager),
 * а старый слой Supa берёт их отсюда и сам НЕ обновляет refresh_token (иначе два клиента
 * по очереди «сжигают» одну и ту же ротацию и выкидывают друг друга).
 */
interface ExternalSession {
    fun accessToken(): String?
    fun userId(): String?
    fun expiresAtSec(): Long
    suspend fun refresh(): Boolean
}

/**
 * Токены лежат только в EncryptedSharedPreferences (SecureStore). Если хранилище недоступно —
 * держим их в памяти до конца процесса. В открытый XML ничего не пишется.
 */
internal class TokenStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val memory = ConcurrentHashMap<String, String>()
    private var migrated = false

    private fun secure(): SecureStore? = try {
        (app as? JarvisApp)?.secure?.takeIf { it.encryptionError == null }
    } catch (_: Exception) {
        null
    }

    /** Разовый перенос старых открытых значений; файл чистится, только если всё записалось. */
    private fun migrate(store: SecureStore) {
        if (migrated) return
        try {
            val old = app.getSharedPreferences("jarvis_cloud_fb", Context.MODE_PRIVATE)
            var ok = true
            for ((key, value) in old.all) {
                if (value is String && value.isNotBlank() && !store.setSecret(key, value)) ok = false
            }
            if (ok) {
                old.edit().clear().commit()
                migrated = true
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun get(key: String): String {
        val store = secure()
        if (store != null) migrate(store)
        // значение из памяти новее того, что на диске (в том числе «удалено» = пустая строка)
        memory[key]?.let { return it }
        return try {
            store?.secret(key).orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    @Synchronized
    fun put(key: String, value: String) {
        val store = secure()
        if (store != null) migrate(store)
        val saved = try {
            store?.setSecret(key, value) == true
        } catch (_: Exception) {
            false
        }
        if (saved) memory.remove(key) else memory[key] = value
    }

    fun remove(key: String) = put(key, "")
}

object Supa {
    private val JSON_MT = "application/json; charset=utf-8".toMediaType()
    private val http: OkHttpClient = SharedHttp.base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
    private val authLock = Mutex()
    private var store: TokenStore? = null

    @Volatile
    private var session: Session? = null

    /** Сессия от JarvisAuthGate / JarvisCloudManager. Пока null — работаем по старой (локальной) сессии. */
    @Volatile
    var external: ExternalSession? = null

    /** Приложение теперь требует вход по email: новых анонимных пользователей больше не создаём. */
    @Volatile
    var anonymousAllowed: Boolean = false

    fun init(ctx: Context) {
        if (store != null) return
        val s = TokenStore(ctx)
        store = s
        val access = s.get("sb_access")
        val uid = s.get("sb_uid")
        if (access.isNotBlank() && uid.isNotBlank()) {
            session = Session(access, s.get("sb_refresh"), uid, s.get("sb_exp").toLongOrNull() ?: 0L)
        }
    }

    /** Полная очистка локальной и внешней сессии при выходе из аккаунта. */
    fun clearSession() {
        session = null
        external = null
        store?.let {
            it.remove("sb_access")
            it.remove("sb_refresh")
            it.remove("sb_uid")
            it.remove("sb_exp")
            it.remove("kv_fp_bound")
        }
    }

    fun userId(): String = external?.userId() ?: session?.userId.orEmpty()
    fun accessToken(): String = external?.accessToken() ?: session?.access.orEmpty()
    fun kv(key: String): String = store?.get("kv_$key").orEmpty()
    fun setKv(key: String, value: String) { store?.put("kv_$key", value) }

    /** Клиент для WebSocket: без таймаута чтения, с ping. */
    fun wsClient(): OkHttpClient = http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build()

    fun url(path: String, vararg q: Pair<String, String>): HttpUrl {
        val b = (SupaConfig.URL + "/" + path.trimStart('/')).toHttpUrl().newBuilder()
        for ((k, v) in q) b.addQueryParameter(k, v)
        return b.build()
    }

    // ---------- Авторизация ----------

    private fun save(s: Session): Session {
        session = s
        store?.let {
            it.put("sb_access", s.access)
            it.put("sb_refresh", s.refresh)
            it.put("sb_uid", s.userId)
            it.put("sb_exp", s.expiresAtSec.toString())
        }
        return s
    }

    private fun parseAuth(text: String): Session {
        try {
            val o = JSONObject(text)
            val access = o.getString("access_token")
            val now = System.currentTimeMillis() / 1000
            val exp = if (o.has("expires_at")) o.optLong("expires_at") else now + o.optLong("expires_in", 3600L)
            val uid = o.optJSONObject("user")?.optString("id").orEmpty().ifBlank { session?.userId.orEmpty() }
            return Session(access, o.optString("refresh_token"), uid, exp)
        } catch (_: Exception) {
            throw SupaException(400, "auth_no_session", "Сервер не выдал сессию. Включи Anonymous Sign-Ins в Supabase: Authentication → Sign In / Providers.")
        }
    }

    /** Тихий анонимный вход при первом запуске, дальше — обновление токена по refresh_token. */
    suspend fun ensureSession(force: Boolean = false): Session = authLock.withLock {
        external?.let { ext ->
            val uid = ext.userId()
            if (uid != null && ext.accessToken() != null) {
                val nowSec = System.currentTimeMillis() / 1000
                if (force || ext.expiresAtSec() - nowSec <= 60) ext.refresh()
                val tok = ext.accessToken()
                if (tok != null) return@withLock Session(tok, "", uid, ext.expiresAtSec())
            }
        }
        val cur = session
        val now = System.currentTimeMillis() / 1000
        if (cur != null && !force && cur.expiresAtSec - now > 60) return@withLock cur
        if (cur != null && cur.refresh.isNotBlank()) {
            try {
                val body = JSONObject().put("refresh_token", cur.refresh).toString()
                return@withLock save(parseAuth(exec("POST", url("auth/v1/token", "grant_type" to "refresh_token"), body, null, null)))
            } catch (e: SupaException) {
                // сеть, 429 и 5xx — не создаём нового пользователя, просто пробуем позже
                if (e.status !in 400..404) throw e
            }
        }
        if (!anonymousAllowed) throw SupaException(401, "no_session", "Войдите в аккаунт")
        save(parseAuth(exec("POST", url("auth/v1/signup"), "{}", null, null)))
    }

    // ---------- Транспорт ----------

    private fun parseError(status: Int, text: String): SupaException {
        var code = status.toString()
        var msg = text.take(200).ifBlank { "HTTP $status" }
        try {
            val o = JSONObject(text)
            code = listOf("code", "error_code", "error").map { o.optString(it) }.firstOrNull { it.isNotBlank() } ?: code
            msg = listOf("message", "msg", "error_description", "error").map { o.optString(it) }.firstOrNull { it.isNotBlank() } ?: msg
        } catch (_: Exception) {
        }
        return SupaException(status, code, msg)
    }

    private suspend fun exec(method: String, url: HttpUrl, body: String?, token: String?, prefer: String?): String =
        withContext(Dispatchers.IO) {
            val rb = when {
                body != null -> body.toRequestBody(JSON_MT)
                method == "POST" || method == "PATCH" || method == "PUT" -> "{}".toRequestBody(JSON_MT)
                else -> null
            }
            val rq = Request.Builder().url(url).method(method, rb)
                .header("apikey", SupaConfig.ANON_KEY)
                .header("Authorization", "Bearer " + (token ?: SupaConfig.ANON_KEY))
                .header("Accept", "application/json")
            if (prefer != null) rq.header("Prefer", prefer)
            try {
                http.newCall(rq.build()).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    if (!r.isSuccessful) throw parseError(r.code, text)
                    text
                }
            } catch (e: SupaException) {
                throw e
            } catch (e: IOException) {
                throw SupaException(0, "network", "Нет связи с сервером")
            }
        }

    private suspend fun authed(method: String, url: HttpUrl, body: String?, prefer: String?): String {
        var s = ensureSession()
        try {
            return exec(method, url, body, s.access, prefer)
        } catch (e: SupaException) {
            val expired = e.status == 401 || e.code == "PGRST301" || e.message.contains("JWT", true)
            if (!expired) throw e
            s = ensureSession(force = true)
            return exec(method, url, body, s.access, prefer)
        }
    }

    private fun arr(text: String): JSONArray = try {
        if (text.isBlank()) JSONArray() else JSONArray(text)
    } catch (_: Exception) {
        JSONArray()
    }

    // ---------- REST ----------

    suspend fun get(table: String, vararg q: Pair<String, String>): JSONArray =
        arr(authed("GET", url("rest/v1/$table", *q), null, null))

    suspend fun insert(table: String, body: JSONObject) {
        authed("POST", url("rest/v1/$table"), body.toString(), "return=minimal")
    }

    suspend fun patch(table: String, filters: List<Pair<String, String>>, body: JSONObject): JSONArray =
        arr(authed("PATCH", url("rest/v1/$table", *filters.toTypedArray()), body.toString(), "return=representation"))

    suspend fun delete(table: String, vararg filters: Pair<String, String>) {
        authed("DELETE", url("rest/v1/$table", *filters), null, "return=minimal")
    }

    // ---------- RPC ----------

    /** message — человеческий текст, raw — точный текст поля error/message с сервера (для тестов). */
    class RpcResult(val ok: Boolean, val message: String, val data: JSONObject?, val raw: String = "")

    suspend fun rpc(name: String, args: JSONObject): RpcResult {
        val text = try {
            authed("POST", url("rest/v1/rpc/$name"), args.toString(), null)
        } catch (e: SupaException) {
            return RpcResult(false, Humanize.err(e), null, if (e.isNetwork) "" else e.message)
        }
        val raw: Any? = try {
            if (text.isBlank()) null else JSONTokener(text).nextValue()
        } catch (_: Exception) {
            text
        }
        val obj: JSONObject? = when (raw) {
            is JSONObject -> raw
            is JSONArray -> raw.optJSONObject(0)
            else -> null
        }
        if (obj != null) {
            val failed = (obj.has("ok") && !obj.optBoolean("ok", true)) ||
                (obj.has("success") && !obj.optBoolean("success", true)) ||
                (!obj.has("ok") && !obj.has("success") && !obj.isNull("error") && obj.optString("error").isNotBlank())
            val msg = listOf("message", "error", "status", "result", "reason").map { obj.optString(it) }
                .firstOrNull { it.isNotBlank() && it != "null" }.orEmpty()
            return if (failed) RpcResult(false, Humanize.text(msg.ifBlank { "Сервер отказал" }), obj, msg)
            else RpcResult(true, msg, obj)
        }
        val s = (raw as? String).orEmpty()
        return RpcResult(true, if (s == "null") "" else s, null)
    }
}

/** Человеческие тексты для ошибок сервера. Порядок проверок важен. */
object Humanize {
    fun err(e: SupaException): String {
        if (e.isNetwork) return "Нет связи с сервером"
        if (e.code == "42501" || e.message.contains("row-level security", true)) return "Нет прав на это действие"
        return text(e.message)
    }

    fun text(msg: String): String {
        val m = msg.lowercase()
        fun has(vararg k: String) = k.any { m.contains(it) }
        return when {
            has("not_admin", "admin only", "only admin", "forbidden", "permission denied", "not authorized", "not_authorized") -> "Нет прав: действие только для #000000"
            has("already_redeemed", "already redeemed", "already_used", "already used", "уже активирован") -> "Ты уже активировал этот код"
            has("max_uses", "max uses", "limit reached", "exhausted", "uses_exceeded") -> "Лимит активаций кода исчерпан"
            has("expired", "истек", "истёк") -> "Срок действия истёк"
            has("invalid_code", "invalid code", "code_not_found", "promo_not_found", "promo not found") -> "Такого кода нет"
            has("insufficient", "not_enough", "not enough", "недостаточно") -> "Не хватает кристаллов ◈"
            has("already_owned", "already own", "one_per", "already_have", "already have") -> "У тебя уже есть этот предмет («1 в руки»)"
            has("sold_out", "sold out", "mint_limit", "supply", "out_of_stock") -> "Тираж раскуплен"
            has("own_listing", "own listing", "cannot_buy_own", "self_buy", "own lot") -> "Нельзя купить свой лот"
            has("listing_not_active", "not_active", "already sold", "already_sold", "cancelled", "listing_not_found", "listing not found") -> "Лот уже недоступен"
            has("device") && has("bound", "already", "another", "taken", "mismatch") -> "Это устройство уже привязано к другому аккаунту"
            has("item_not_found", "item not found", "unknown item") -> "Предмет не найден в каталоге"
            has("public_id", "id_taken", "id taken", "duplicate key") -> "Этот ID уже занят"
            has("jwt") -> "Сессия обновляется, повтори через секунду"
            else -> msg
        }
    }
}
