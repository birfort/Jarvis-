package com.jarvis.app.cloud

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.decodeRecord
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

class JarvisCloudManager(
    val client: SupabaseClient
) {
    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun createDefaultClient(
            supabaseUrl: String,
            supabaseAnonKey: String
        ): SupabaseClient = createSupabaseClient(
            supabaseUrl = supabaseUrl,
            supabaseKey = supabaseAnonKey
        ) {
            install(Auth) {
                alwaysAutoRefresh = true
                autoLoadFromStorage = true
            }
            install(Postgrest)
            install(Realtime)
        }
    }

    val sessionStatus: StateFlow<SessionStatus>
        get() = client.auth.sessionStatus

    fun currentUserId(): String? = client.auth.currentUserOrNull()?.id

    fun currentUserEmail(): String? = client.auth.currentUserOrNull()?.email

    // =========================================================================
    // AUTH (EMAIL + PASSWORD)
    // =========================================================================

    suspend fun signInWithEmail(
        emailInput: String,
        passwordInput: String
    ): Result<String> = runCatching {
        val cleanEmail = emailInput.trim()
        require(cleanEmail.isNotBlank()) { "Введите Email" }
        require(passwordInput.length >= 6) { "Пароль должен быть не короче 6 символов" }

        // Сбрасываем анонимную сессию, если она была открыта ранее
        if (client.auth.currentUserOrNull()?.email.isNullOrBlank()) {
            runCatching { client.auth.signOut() }
        }

        client.auth.signInWith(Email) {
            email = cleanEmail
            password = passwordInput
        }

        client.auth.currentUserOrNull()?.id
            ?: error("Сессия создана, но UID не получен")
    }

    suspend fun signUpWithEmail(
        emailInput: String,
        passwordInput: String,
        usernameInput: String
    ): Result<String> = runCatching {
        val cleanEmail = emailInput.trim()
        val cleanName = usernameInput.trim().ifBlank { cleanEmail.substringBefore("@") }
        require(cleanEmail.isNotBlank()) { "Введите Email" }
        require(passwordInput.length >= 6) { "Пароль должен быть не короче 6 символов" }

        if (client.auth.currentUserOrNull()?.email.isNullOrBlank()) {
            runCatching { client.auth.signOut() }
        }

        // Триггер on_auth_user_created в БД сам создаст записи в profiles, subscriptions (FREE) и listening_stats
        client.auth.signUpWith(Email) {
            email = cleanEmail
            password = passwordInput
            data = buildJsonObject {
                put("username", cleanName)
            }
        }

        // Если сессия не поднялась автоматически, пробуем сразу войти
        if (client.auth.currentUserOrNull() == null) {
            client.auth.signInWith(Email) {
                email = cleanEmail
                password = passwordInput
            }
        }

        client.auth.currentUserOrNull()?.id
            ?: error("Аккаунт создан, но не удалось войти. Проверьте настройку Confirm email в Supabase.")
    }

    suspend fun signOut(): Result<Unit> = runCatching {
        client.auth.signOut()
    }

    // =========================================================================
    // FULL USER SNAPSHOT (PROFILE + SUBSCRIPTION + INVENTORY + FAME + STATS)
    // =========================================================================

    suspend fun loadFullUserSnapshot(userId: String = currentUserId().orEmpty()): Result<UserCloudSnapshot> =
        runCatching {
            require(userId.isNotBlank()) { "Пользователь не авторизован" }

            val profile = client.from("profiles")
                .select { filter { eq("id", userId) } }
                .decodeSingleOrNull<UserProfileDto>()
                ?: UserProfileDto(
                    id = userId,
                    username = currentUserEmail()?.substringBefore("@") ?: "User"
                )

            val subscription = client.from("subscriptions")
                .select { filter { eq("user_id", userId) } }
                .decodeSingleOrNull<UserSubscriptionDto>()
                ?: UserSubscriptionDto(userId = userId, tier = SubscriptionTier.FREE)

            val inventory = client.from("user_inventory")
                .select { filter { eq("user_id", userId) } }
                .decodeList<InventoryItemDto>()

            val achievements = client.from("user_achievements")
                .select { filter { eq("user_id", userId) } }
                .decodeList<UserAchievementDto>()

            val stats = client.from("listening_stats")
                .select { filter { eq("user_id", userId) } }
                .decodeSingleOrNull<ListeningStatsDto>()
                ?: ListeningStatsDto(userId = userId)

            UserCloudSnapshot(
                profile = profile,
                subscription = subscription,
                inventory = inventory,
                achievements = achievements,
                stats = stats
            )
        }

    // =========================================================================
    // PROFILE & LIVE TRACK PRESENCE
    // =========================================================================

    suspend fun updateProfile(
        userId: String = currentUserId().orEmpty(),
        username: String? = null,
        avatarUrl: String? = null,
        activeTitle: String? = null,
        activeEmblem: String? = null,
        activeSkin: String? = null,
        orbitStatus: String? = null,
        currentTrack: TrackSnapshotJson? = null,
        clearCurrentTrack: Boolean = false
    ): Result<Unit> = runCatching {
        require(userId.isNotBlank()) { "Пользователь не авторизован" }

        val patch = buildJsonObject {
            username?.let { put("username", it) }
            avatarUrl?.let { put("avatar_url", it) }
            activeTitle?.let { put("active_title", it) }
            activeEmblem?.let { put("active_emblem", it) }
            activeSkin?.let { put("active_skin", it) }
            orbitStatus?.let { put("orbit_status", it) }
            if (clearCurrentTrack) {
                put("current_track", kotlinx.serialization.json.JsonNull)
            } else if (currentTrack != null) {
                put("current_track", json.encodeToJsonElement(currentTrack))
            }
        }

        if (patch.isNotEmpty()) {
            client.from("profiles").update(patch) {
                filter { eq("id", userId) }
            }
        }
    }

    // =========================================================================
    // FAME ACHIEVEMENTS & ATOMIC REWARD CLAIM (RPC)
    // =========================================================================

    suspend fun syncAchievementProgress(
        userId: String = currentUserId().orEmpty(),
        achievementId: String,
        progress: Int,
        isUnlocked: Boolean
    ): Result<Unit> = runCatching {
        require(userId.isNotBlank()) { "Пользователь не авторизован" }

        val payload = UserAchievementDto(
            userId = userId,
            achievementId = achievementId,
            progress = progress.coerceAtLeast(0),
            isUnlocked = isUnlocked
        )

        client.from("user_achievements").upsert(payload) {
            onConflict = "user_id,achievement_id"
        }
    }

    suspend fun claimAchievementReward(
        achievementId: String,
        rewardCrystals: Int
    ): Result<Int> = runCatching {
        val params = buildJsonObject {
            put("p_achievement_id", achievementId)
            put("p_reward_crystals", rewardCrystals)
        }
        val response = client.postgrest
            .rpc("claim_achievement_reward", params)
            .decodeAs<ClaimRewardRpcResponse>()

        if (!response.success) {
            error(response.error ?: "Не удалось забрать награду")
        }
        response.crystals ?: 0
    }

    // =========================================================================
    // LISTENING STATS (TasteStatsTracker)
    // =========================================================================

    suspend fun syncListeningStats(
        userId: String = currentUserId().orEmpty(),
        totalPlays: Int,
        totalMinutes: Int,
        topArtist: String?,
        topTrack: String?,
        tasteJson: JsonObject
    ): Result<Unit> = runCatching {
        require(userId.isNotBlank()) { "Пользователь не авторизован" }

        val dto = ListeningStatsDto(
            userId = userId,
            totalPlays = totalPlays.coerceAtLeast(0),
            totalMinutes = totalMinutes.coerceAtLeast(0),
            topArtist = topArtist,
            topTrack = topTrack,
            tasteJson = tasteJson
        )

        client.from("listening_stats").upsert(dto) {
            onConflict = "user_id"
        }
    }

    // =========================================================================
    // PROMO CODES (RPC)
    // =========================================================================

    suspend fun redeemPromoCode(code: String): Result<RedeemPromoRpcResponse> = runCatching {
        val cleanCode = code.trim()
        require(cleanCode.isNotBlank()) { "Введите промокод" }

        val params = buildJsonObject {
            put("p_code", cleanCode)
        }
        val response = client.postgrest
            .rpc("redeem_promo_code", params)
            .decodeAs<RedeemPromoRpcResponse>()

        if (!response.success) {
            error(response.error ?: "Промокод недействителен")
        }
        response
    }

    // =========================================================================
    // ORBITS & REALTIME CHAT
    // =========================================================================

    suspend fun fetchOrbitMessages(
        orbitId: String,
        limit: Long = 50L
    ): Result<List<OrbitMessageDto>> = runCatching {
        client.from("orbit_messages")
            .select {
                filter { eq("orbit_id", orbitId) }
                order("created_at", Order.DESCENDING)
                limit(limit)
            }
            .decodeList<OrbitMessageDto>()
            .reversed()
    }

    suspend fun sendOrbitMessage(
        orbitId: String,
        content: String,
        trackAttachment: TrackSnapshotJson? = null,
        senderId: String = currentUserId().orEmpty()
    ): Result<Unit> = runCatching {
        require(senderId.isNotBlank()) { "Пользователь не авторизован" }
        val cleanText = content.trim()
        require(cleanText.isNotEmpty() || trackAttachment != null) { "Пустое сообщение" }

        val dto = OrbitMessageDto(
            orbitId = orbitId,
            senderId = senderId,
            content = cleanText,
            trackAttachment = trackAttachment
        )
        client.from("orbit_messages").insert(dto)
    }

    suspend fun subscribeToOrbitMessages(orbitId: String): Flow<OrbitMessageDto> {
        val channel = client.realtime.channel("orbit_messages_$orbitId")
        val flow = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
            table = "orbit_messages"
        }.mapNotNull { action ->
            runCatching { action.decodeRecord<OrbitMessageDto>() }
                .getOrNull()
                ?.takeIf { it.orbitId == orbitId }
        }
        channel.subscribe()
        return flow
    }
}
