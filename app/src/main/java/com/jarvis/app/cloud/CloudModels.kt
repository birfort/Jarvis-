package com.jarvis.app.cloud

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

// ---------- Помощники разбора JSON: одна колонка = один точный ключ (NULL даёт значение по умолчанию) ----------

private fun JSONObject.raw(key: String): Any? = if (has(key) && !isNull(key)) get(key) else null

internal fun JSONObject.str(key: String): String = raw(key)?.toString().orEmpty()

internal fun JSONObject.lng(key: String): Long = when (val v = raw(key)) {
    is Number -> v.toLong()
    is String -> v.toDoubleOrNull()?.toLong() ?: 0L
    else -> 0L
}

internal fun JSONObject.dbl(key: String): Double = when (val v = raw(key)) {
    is Number -> v.toDouble()
    is String -> v.toDoubleOrNull() ?: 0.0
    else -> 0.0
}

internal fun JSONObject.bool(key: String): Boolean = when (val v = raw(key)) {
    is Boolean -> v
    is String -> v.equals("true", true)
    is Number -> v.toInt() != 0
    else -> false
}

internal fun parseTs(s: String?): Long {
    if (s.isNullOrBlank()) return 0L
    var t = s.trim().replace(' ', 'T')
    if (Regex(".*[+-]\\d\\d$").matches(t) && t.contains('T')) t += ":00"
    return try {
        OffsetDateTime.parse(t).toInstant().toEpochMilli()
    } catch (_: Exception) {
        try {
            LocalDateTime.parse(t).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }
}

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

// ---------- Схема: единственное место, где живут имена таблиц и значения enum ----------

object Schema {
    const val PROFILES = "profiles"
    const val ORBITS = "orbits"
    const val CATALOG = "item_catalog"
    const val INVENTORY = "user_inventory"
    const val MARKET = "market_listings"
    const val REQUESTS = "access_requests"
    const val TREASURY = "treasury_ledger"

    const val ROOT_ID = "#000000"
    const val ST_PENDING = "PENDING"
    const val ST_ACTIVE = "ACTIVE"
    const val ST_APPROVED = "APPROVED"
    const val ST_REJECTED = "REJECTED"

    val REQUEST_TYPES = listOf("TRIAL_CORE", "TRIAL_APEX", "VIP_SLOT", "CUSTOM_TITLE")
    val ASSIGN_ROLES = listOf("PARTNER", "BRO", "VIP", "USER")
    val PROMO_TYPES = listOf("CRYSTALS", "SUBSCRIPTION")
}

// ---------- Модели (синхронизированы со схемой Supabase) ----------

/** public.profiles */
data class Profile(
    val userId: String, // profiles.id
    val publicId: String,
    val nickname: String,
    val role: String,
    val creatorBadge: String,
    val tier: String,
    val tierExpiresAt: Long,
    val trialUsed: Boolean,
    val crystals: Long,
    val xp: Long,
    val level: Long,
    val streakDays: Long,
    val tracksListened: Long,
    val activeSkin: String, // active_skin
    val activeFrame: String, // active_frame
    val activeTitleItem: String, // active_title
    val activeEmblemItem: String, // active_emblem
    val fameTarget: String, // item_catalog.code или ""
    val isBanned: Boolean,
    val isAdmin: Boolean = false
) {
    val isRoot: Boolean get() = (publicId.isNotBlank() && publicId == Schema.ROOT_ID) || isAdmin

    /** Подписка с истёкшим сроком считается FREE, даже если сервер ещё не обновил колонку. */
    fun effectiveTier(now: Long): String =
        if (tier != "FREE" && tierExpiresAt in 1..now) "FREE" else tier

    fun label(): String = listOf(publicId, nickname).filter { it.isNotBlank() }.joinToString(" · ")

    companion object {
        fun from(o: JSONObject) = Profile(
            userId = o.str("id"),
            publicId = o.str("public_id").ifBlank { "" },
            nickname = o.str("username").ifBlank { o.str("nickname") },
            role = o.str("role").ifBlank { "USER" },
            creatorBadge = o.str("creator_badge"),
            tier = o.str("tier").ifBlank { "FREE" }.uppercase(),
            tierExpiresAt = parseTs(o.str("tier_expires_at")),
            trialUsed = o.bool("trial_used"),
            crystals = o.lng("crystals"),
            xp = o.lng("xp"),
            level = o.lng("level").coerceAtLeast(1),
            streakDays = o.lng("streak_days"),
            tracksListened = o.lng("tracks_listened_total"),
            activeSkin = o.str("active_skin").ifBlank { o.str("active_skin_id") },
            activeFrame = o.str("active_frame").ifBlank { o.str("active_frame_id") },
            activeTitleItem = o.str("active_title").ifBlank { o.str("active_title_item_id") },
            activeEmblemItem = o.str("active_emblem").ifBlank { o.str("active_emblem_item_id") },
            fameTarget = o.str("fame_target_code"),
            isBanned = o.bool("is_banned"),
            isAdmin = o.bool("is_admin")
        )
    }
}

/** public.item_catalog */
data class ItemDef(
    val code: String,
    val category: String, // SKIN | FRAME | TITLE | EMBLEM | CASE
    val rarity: String, // COMMON | RARE | EPIC | MYTHIC | RELIC
    val title: String,
    val description: String,
    val price: Long, // price_crystals, NULL -> 0 (не продаётся в магазине)
    val fameTracks: Long, // fame_tracks_required, NULL -> 0
    val durationDays: Long, // duration_days, NULL -> 0 (бессрочно)
    val maxSupply: Long, // max_supply, NULL -> 0 (без лимита тиража)
    val minted: Long,
    val storeLimit: Long, // store_limit_per_user, <= 0 -> без лимита
    val tradable: Boolean
) {
    val slot: String
        get() = when (category) {
            "SKIN" -> "skin"
            "FRAME" -> "frame"
            "TITLE" -> "title"
            "EMBLEM" -> "emblem"
            else -> ""
        }
    val limited: Boolean get() = maxSupply > 0

    companion object {
        fun from(o: JSONObject): ItemDef {
            val code = o.str("code").ifBlank { o.str("id") }
            return ItemDef(
                code = code,
                category = o.str("category"),
                rarity = o.str("rarity"),
                title = o.str("title").ifBlank { code },
                description = o.str("description"),
                price = o.lng("price_crystals"),
                fameTracks = o.lng("fame_tracks_required"),
                durationDays = o.lng("duration_days"),
                maxSupply = o.lng("max_supply"),
                minted = o.lng("minted_count"),
                storeLimit = o.lng("store_limit_per_user"),
                tradable = o.bool("is_tradable")
            )
        }
    }
}

/** public.user_inventory */
data class InvItem(
    val id: String,
    val userId: String,
    val itemCode: String,
    val mintNumber: Long,
    val customText: String,
    val acquiredVia: String,
    val expiresAt: Long,
    val locked: Boolean // is_locked_in_market
) {
    companion object {
        fun from(o: JSONObject) = InvItem(
            id = o.str("id"),
            userId = o.str("user_id"),
            itemCode = o.str("item_id").ifBlank { o.str("item_code") },
            mintNumber = o.lng("mint_number"),
            customText = o.str("custom_text"),
            acquiredVia = o.str("acquired_via").ifBlank { o.str("source") },
            expiresAt = parseTs(o.str("expires_at")),
            locked = o.bool("is_locked_in_market")
        )
    }
}

/** public.market_listings */
data class Listing(
    val id: String,
    val sellerId: String,
    val inventoryItemId: String,
    val itemCode: String,
    val mintNumber: Long,
    val price: Long,
    val status: String
) {
    val open: Boolean get() = status == "ACTIVE"

    companion object {
        fun from(o: JSONObject) = Listing(
            id = o.str("id"),
            sellerId = o.str("seller_id"),
            inventoryItemId = o.str("inventory_item_id"),
            itemCode = o.str("item_code").ifBlank { o.str("item_id") },
            mintNumber = o.lng("mint_number"),
            price = o.lng("price_crystals"),
            status = o.str("status")
        )
    }
}

/** public.orbits. user_a — автор заявки, user_b — получатель. */
data class Orbit(
    val id: String,
    val userA: String,
    val userB: String,
    val kind: String, // orbit_type: PARTNER | BRO | SQUAD | FRIEND
    val status: String, // PENDING | ACTIVE
    val lastPulseMs: Long,
    val lastPulseFrom: String,
    val whisperText: String,
    val whisperFrom: String,
    val whisperExpMs: Long,
    val trackTitle: String,
    val trackArtist: String
) {
    val accepted: Boolean get() = status == Schema.ST_ACTIVE
    val pending: Boolean get() = status == Schema.ST_PENDING
    val whisperKey: String get() = whisperText + "|" + whisperExpMs
    fun peer(me: String): String = if (userA == me) userB else userA
    fun involves(me: String): Boolean = userA == me || userB == me

    companion object {
        fun from(o: JSONObject) = Orbit(
            id = o.str("id"),
            userA = o.str("user_a"),
            userB = o.str("user_b"),
            kind = o.str("orbit_type"),
            status = o.str("status"),
            lastPulseMs = parseTs(o.str("last_pulse_at")),
            lastPulseFrom = o.str("last_pulse_from"),
            whisperText = o.str("whisper_text"),
            whisperFrom = o.str("whisper_from"),
            whisperExpMs = parseTs(o.str("whisper_expires_at")),
            trackTitle = o.str("sync_track_title"),
            trackArtist = o.str("sync_track_artist")
        )
    }
}

/** public.access_requests */
data class AccessReq(
    val id: String,
    val userId: String,
    val kind: String, // request_type
    val status: String,
    val payload: String,
    val grantedMinutes: Long,
    val createdAt: Long
) {
    val pending: Boolean get() = status == Schema.ST_PENDING

    companion object {
        fun from(o: JSONObject) = AccessReq(
            id = o.str("id"),
            userId = o.str("user_id"),
            kind = o.str("request_type"),
            status = o.str("status"),
            payload = o.str("payload"),
            grantedMinutes = o.lng("granted_minutes"),
            createdAt = parseTs(o.str("created_at"))
        )
    }
}

/** public.treasury_ledger */
data class TreasuryRow(val id: String, val source: String, val crystals: Long, val uah: Double, val createdAt: Long) {
    companion object {
        fun from(o: JSONObject) = TreasuryRow(
            id = o.str("id"),
            source = o.str("source"),
            crystals = o.lng("amount_crystals"),
            uah = o.dbl("amount_uah"),
            createdAt = parseTs(o.str("created_at"))
        )
    }
}
