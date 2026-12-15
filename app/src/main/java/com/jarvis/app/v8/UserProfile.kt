package com.jarvis.app.v8

import com.jarvis.app.JarvisApp
import org.json.JSONObject
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class ProfileRole { USER, PARTNER, ADMIN }

/**
 * v8.0: локальная модель профиля под будущую онлайн-систему.
 * id формата #000000; partnerId — id партнёра для парных рамок (пока пусто).
 */
data class UserProfile(
    val id: String,
    val nickname: String,
    val partnerId: String = "",
    val role: ProfileRole = ProfileRole.USER,
    val activeSkinId: String = "cyber",
    val activeFrameId: String = "rainbow",
    val streakDays: Int = 0,
    val lastActiveDay: String = ""
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("nickname", nickname).put("partnerId", partnerId).put("role", role.name)
        .put("activeSkinId", activeSkinId).put("activeFrameId", activeFrameId)
        .put("streakDays", streakDays).put("lastActiveDay", lastActiveDay)

    companion object {
        private val idRe = Regex("""^#\d{6}$""")

        fun isValidId(s: String) = idRe.matches(s)

        fun fromJson(o: JSONObject): UserProfile {
            val id = o.optString("id").let { if (isValidId(it)) it else newId() }
            return UserProfile(
                id = id,
                nickname = o.optString("nickname", "Пользователь").take(24).ifBlank { "Пользователь" },
                partnerId = o.optString("partnerId").let { if (it.isBlank() || isValidId(it)) it else "" },
                role = ProfileRole.entries.firstOrNull { it.name == o.optString("role") } ?: ProfileRole.USER,
                activeSkinId = o.optString("activeSkinId", "cyber"),
                activeFrameId = o.optString("activeFrameId", "rainbow"),
                streakDays = o.optInt("streakDays", 0).coerceAtLeast(0),
                lastActiveDay = o.optString("lastActiveDay")
            )
        }

        fun newId(): String = "#" + "%06d".format(SecureRandom().nextInt(1_000_000))
    }
}

/** Чистый интерфейс хранилища: сегодня локальное, завтра — облачная БД с тем же контрактом. */
interface ProfileRepository {
    fun load(): UserProfile
    fun save(profile: UserProfile)
}

class LocalProfileRepository(private val app: JarvisApp) : ProfileRepository {
    private val key = "user_profile_v8"

    override fun load(): UserProfile {
        val raw = app.prefs.rawString(key, "")
        val p = try {
            if (raw.isBlank()) null else UserProfile.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            null
        } ?: UserProfile(UserProfile.newId(), "Пользователь")
        if (raw.isBlank()) save(p)
        return p
    }

    override fun save(profile: UserProfile) {
        app.prefs.setRawString(key, profile.toJson().toString())
    }
}

/** Заготовка синхронизации: в следующем обновлении сюда придёт облако. Сейчас ничего не отправляет. */
interface ProfileSync {
    suspend fun push(profile: UserProfile): Boolean
    suspend fun pull(id: String): UserProfile?
}

object Profiles {
    @Volatile var repo: ProfileRepository? = null
    private var cached: UserProfile? = null

    fun init(app: JarvisApp) {
        repo = LocalProfileRepository(app)
        touchDaily(app)
    }

    @Synchronized
    fun get(): UserProfile {
        cached?.let { return it }
        val p = repo?.load() ?: UserProfile(UserProfile.newId(), "Пользователь")
        cached = p
        return p
    }

    @Synchronized
    fun update(app: JarvisApp, change: (UserProfile) -> UserProfile): UserProfile {
        val p = change(get())
        cached = p
        repo?.save(p)
        return p
    }

    fun setNickname(app: JarvisApp, name: String) {
        update(app) { it.copy(nickname = name.trim().take(24).ifBlank { it.nickname }) }
    }

    fun setSkin(app: JarvisApp, id: String) = update(app) { it.copy(activeSkinId = id) }

    fun setFrame(app: JarvisApp, id: String) = update(app) { it.copy(activeFrameId = id) }

    fun replace(app: JarvisApp, p: UserProfile) {
        cached = p
        repo?.save(p)
    }

    /** Серия дней подряд: +1, если последний заход был вчера; сброс в 1, если пропущен день. */
    private fun touchDaily(app: JarvisApp) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val today = fmt.format(Calendar.getInstance().time)
        val yest = fmt.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.time)
        update(app) { p ->
            when (p.lastActiveDay) {
                today -> p
                yest -> p.copy(streakDays = p.streakDays + 1, lastActiveDay = today)
                else -> p.copy(streakDays = 1, lastActiveDay = today)
            }
        }
    }
}
