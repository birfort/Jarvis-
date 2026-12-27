package com.jarvis.app.ui.profile

import android.content.Context
import android.content.SharedPreferences
import com.jarvis.app.cloud.CloudBridge
import com.jarvis.app.cloud.Profile
import com.jarvis.app.cloud.Schema
import com.jarvis.app.ui.dotify.FameCipherEngine
import com.jarvis.app.v101.JarvisV101
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Хранилище оформления профиля (аватар, баннер, фон, акцент, шапка, ссылки, витрина) + сборка ProfileState
 * из облачного профиля, локальной «О себе» (jarvis_profile_local) и счётчика прослушиваний Фейма.
 */
object ProfileStore {
    private const val PREFS = "birfort_profile_v11"
    private const val LOCAL_PREFS = "jarvis_profile_local"

    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun lp(c: Context) = c.applicationContext.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)

    private fun registeredText(c: Context): String {
        val pr = lp(c)
        var t = pr.getLong("first_seen", 0L)
        if (t <= 0L) {
            t = System.currentTimeMillis()
            pr.edit().putLong("first_seen", t).apply()
        }
        return SimpleDateFormat("d MMMM yyyy 'г.'", Locale("ru")).format(Date(t))
    }

    private fun slug(s: String): String =
        s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it == '_' }.ifBlank { "user" }

    // Старые версии хранили порядковые номера прежних enum'ов — переносим их в новые значения.
    private fun loadHeader(sp: SharedPreferences): HeaderStyle {
        sp.getString("header_v3", null)?.let { n -> HeaderStyle.entries.firstOrNull { it.name == n }?.let { return it } }
        return when (sp.getInt("header", 0)) {
            1 -> HeaderStyle.ON_BANNER
            2 -> HeaderStyle.CENTERED
            else -> HeaderStyle.AVATAR
        }
    }

    private fun loadFont(sp: SharedPreferences): NickFont {
        sp.getString("nick_font_v3", null)?.let { n -> NickFont.entries.firstOrNull { it.name == n }?.let { return it } }
        return when (sp.getInt("nick_font", 0)) {
            1 -> NickFont.PIXEL
            3 -> NickFont.HANDWRITTEN
            else -> NickFont.DEFAULT
        }
    }

    private fun loadEffect(sp: SharedPreferences): NickEffect {
        sp.getString("nick_effect_v3", null)?.let { n -> NickEffect.entries.firstOrNull { it.name == n }?.let { return it } }
        return when (sp.getInt("nick_effect", 1)) {
            0 -> NickEffect.NONE
            2 -> NickEffect.FLOW
            3 -> NickEffect.FLOW
            else -> NickEffect.NEON
        }
    }

    private fun loadFrameEffect(sp: SharedPreferences): FrameEffect =
        sp.getString("frame_effect_v1", null)?.let { n -> FrameEffect.entries.firstOrNull { it.name == n } } ?: FrameEffect.NEON

    /** Закреплённые треки витрины, уже приведённые к SHOWCASE_SLOTS слотам. */
    fun loadShowcase(ctx: Context): List<ShowcaseSlot> = parseShowcase(p(ctx).getString("showcase", "[]").orEmpty())

    fun load(ctx: Context, me: Profile?): ProfileState {
        val sp = p(ctx)
        val email = runCatching { CloudBridge.currentEmail() }.getOrNull()
        val name = me?.nickname?.ifBlank { me.publicId }
            ?: email?.substringBefore("@")
            ?: "Локальный профиль"
        val cleanName = (sp.getString("name", null)?.takeIf { it.isNotBlank() } ?: name).removePrefix("#")
        val curve = levelFromXp(XpStore.sync(ctx, me))
        val level = curve.level
        val tracks = maxOf((me?.tracksListened ?: 0L).toInt(), FameCipherEngine.getTotalPlays(ctx))
        val defaults = ProfileState()
        // приватность: облачное значение (v10.1) главнее локальной копии
        val cloudV101 = runCatching { JarvisV101.cloud.currentUser.value }.getOrNull()
        val gems = (me?.crystals ?: FameCipherEngine.getGems(ctx).toLong()).toInt()
        return ProfileState(
            name = cleanName,
            username = sp.getString("username", null)?.takeIf { it.isNotBlank() } ?: slug(cleanName),
            publicId = me?.publicId?.takeIf { it.isNotBlank() }?.removePrefix("#") ?: "—",
            registeredAt = registeredText(ctx),
            bio = lp(ctx).getString("bio", "").orEmpty(),
            status = sp.getString("status", "").orEmpty(),
            badge = sp.getString("badge", defaults.badge).orEmpty(),
            avatarUri = sp.getString("avatar", null)?.takeIf { it.isNotBlank() },
            bannerUri = sp.getString("banner", null)?.takeIf { it.isNotBlank() },
            backgroundUri = sp.getString("background", null)?.takeIf { it.isNotBlank() },
            accentArgb = sp.getLong("accent", defaults.accentArgb),
            headerStyle = loadHeader(sp),
            nickFont = loadFont(sp),
            nickEffect = loadEffect(sp),
            links = parseLinks(sp.getString("links", "[]").orEmpty()),
            showcase = parseShowcase(sp.getString("showcase", "[]").orEmpty()),
            frameEffect = loadFrameEffect(sp),
            isPublic = cloudV101?.isPublic ?: sp.getBoolean("priv_public", true),
            showNowPlaying = cloudV101?.showNowPlaying ?: sp.getBoolean("priv_now_playing", true),
            allowOrbitRequests = cloudV101?.allowOrbitRequests ?: sp.getBoolean("priv_orbits", true),
            level = level,
            xp = curve.xpInLevel,
            xpToNext = level * 500,
            tracksCount = tracks,
            crystals = gems,
            streakDays = (me?.streakDays ?: 0L).toInt()
        )
    }

    /** Сохраняет оформление. Био хранится там же, где и раньше (jarvis_profile_local), чтобы старый экран видел то же значение. */
    fun save(ctx: Context, s: ProfileState) {
        lp(ctx).edit().putString("bio", s.bio).apply()
        p(ctx).edit()
            .putString("name", s.name)
            .putString("status", s.status)
            .putString("username", s.username)
            .putString("badge", s.badge)
            .putString("avatar", s.avatarUri.orEmpty())
            .putString("banner", s.bannerUri.orEmpty())
            .putString("background", s.backgroundUri.orEmpty())
            .putLong("accent", s.accentArgb)
            .putString("header_v3", s.headerStyle.name)
            .putString("nick_font_v3", s.nickFont.name)
            .putString("nick_effect_v3", s.nickEffect.name)
            .putString("frame_effect_v1", s.frameEffect.name)
            .putBoolean("priv_public", s.isPublic)
            .putBoolean("priv_now_playing", s.showNowPlaying)
            .putBoolean("priv_orbits", s.allowOrbitRequests)
            .putString("links", linksJson(s.links))
            .putString("showcase", showcaseJson(s.showcase))
            .apply()
    }

    private fun linksJson(l: List<ProfileLink>): String {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("t", it.title).put("u", it.url)) }
        return a.toString()
    }

    private fun parseLinks(raw: String): List<ProfileLink> = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("u")
            if (u.isBlank()) null else ProfileLink(o.optString("t").ifBlank { u }, u)
        }
    }.getOrDefault(emptyList())

    private fun showcaseJson(l: List<ShowcaseSlot>): String {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("i", it.index).put("t", it.title).put("a", it.artist)) }
        return a.toString()
    }

    private fun parseShowcase(raw: String): List<ShowcaseSlot> {
        val parsed = runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val artist = o.optString("a").ifBlank { o.optString("s") }
                ShowcaseSlot(o.optInt("i", i), o.optString("t"), artist)
            }
        }.getOrDefault(emptyList())
        return List(SHOWCASE_SLOTS) { idx -> parsed.firstOrNull { it.index == idx } ?: ShowcaseSlot(idx) }
    }
}
