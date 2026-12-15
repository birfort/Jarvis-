package com.jarvis.app.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

@Serializable
enum class SubscriptionTier {
    @SerialName("FREE") FREE,
    @SerialName("CORE") CORE,
    @SerialName("APEX") APEX
}

@Serializable
data class TrackSnapshotJson(
    @SerialName("title") val title: String = "",
    @SerialName("artist") val artist: String = "",
    @SerialName("album") val album: String? = null,
    @SerialName("artwork_url") val artworkUrl: String? = null,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    @SerialName("position_ms") val positionMs: Long = 0L,
    @SerialName("is_playing") val isPlaying: Boolean = false
)

@Serializable
data class UserProfileDto(
    @SerialName("id") val id: String,
    @SerialName("username") val username: String = "User",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("active_title") val activeTitle: String? = null,
    @SerialName("active_emblem") val activeEmblem: String? = null,
    @SerialName("active_skin") val activeSkin: String? = null,
    @SerialName("crystals") val crystals: Int = 0,
    @SerialName("orbit_status") val orbitStatus: String = "online",
    @SerialName("current_track") val currentTrack: TrackSnapshotJson? = null,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class UserSubscriptionDto(
    @SerialName("user_id") val userId: String,
    @SerialName("tier") val tier: SubscriptionTier = SubscriptionTier.FREE,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class InventoryItemDto(
    @SerialName("id") val id: String? = null,
    @SerialName("user_id") val userId: String,
    @SerialName("item_id") val itemId: String,
    @SerialName("item_type") val itemType: String, // "title" | "emblem" | "skin"
    @SerialName("unlocked_at") val unlockedAt: String? = null
)

@Serializable
data class UserAchievementDto(
    @SerialName("id") val id: String? = null,
    @SerialName("user_id") val userId: String,
    @SerialName("achievement_id") val achievementId: String,
    @SerialName("progress") val progress: Int = 0,
    @SerialName("is_unlocked") val isUnlocked: Boolean = false,
    @SerialName("reward_claimed") val rewardClaimed: Boolean = false,
    @SerialName("unlocked_at") val unlockedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class ListeningStatsDto(
    @SerialName("user_id") val userId: String,
    @SerialName("total_plays") val totalPlays: Int = 0,
    @SerialName("total_minutes") val totalMinutes: Int = 0,
    @SerialName("top_artist") val topArtist: String? = null,
    @SerialName("top_track") val topTrack: String? = null,
    @SerialName("taste_json") val tasteJson: JsonObject = buildJsonObject {},
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class OrbitRoomDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("invite_code") val inviteCode: String,
    @SerialName("is_private") val isPrivate: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null
)

@Serializable
data class OrbitMemberDto(
    @SerialName("orbit_id") val orbitId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("role") val role: String = "member",
    @SerialName("joined_at") val joinedAt: String? = null
)

@Serializable
data class OrbitMessageDto(
    @SerialName("id") val id: String? = null,
    @SerialName("orbit_id") val orbitId: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("content") val content: String,
    @SerialName("track_attachment") val trackAttachment: TrackSnapshotJson? = null,
    @SerialName("created_at") val createdAt: String? = null
)

@Serializable
data class ClaimRewardRpcResponse(
    @SerialName("success") val success: Boolean = false,
    @SerialName("crystals") val crystals: Int? = null,
    @SerialName("error") val error: String? = null
)

@Serializable
data class RedeemPromoRpcResponse(
    @SerialName("success") val success: Boolean = false,
    @SerialName("crystals") val crystals: Int? = null,
    @SerialName("tier") val tier: SubscriptionTier? = null,
    @SerialName("item_id") val itemId: String? = null,
    @SerialName("error") val error: String? = null
)

data class UserCloudSnapshot(
    val profile: UserProfileDto,
    val subscription: UserSubscriptionDto,
    val inventory: List<InventoryItemDto>,
    val achievements: List<UserAchievementDto>,
    val stats: ListeningStatsDto
)
