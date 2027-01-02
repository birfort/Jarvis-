package com.jarvis.app.listen.room

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

enum class RoomRole { HOST, GUEST }

/** Лёгкий снимок трека: только метаданные, без ссылок на поток и чужую базу. sourceKey = "SOURCE:externalId". */
@Serializable
data class TrackRef(
    val sourceKey: String,
    val title: String,
    val artist: String,
    val durationMs: Long = 0L,
    val coverUrl: String? = null
)

@Serializable
data class SuggestionPayload(val name: String = "", val tracks: List<TrackRef>)

@Serializable
data class PlayerState(
    val trackId: String,
    val sourceKey: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val coverUrl: String? = null,
    val isPlaying: Boolean,
    val positionMs: Long,
    val serverUpdatedAtMs: Long,
    val hostId: String,
    val queueMode: String = MODE_HOST,
    /** Следующий трек хоста — гость готовит его заранее. Старые клиенты поле игнорируют. */
    val nextTrack: TrackRef? = null,
    /** Сейчас играет трек из предложения гостя. */
    val fromGuest: Boolean = false
) {
    companion object {
        const val MODE_HOST = "host"
        const val MODE_GUEST = "guest_collection"
    }
}

@Serializable
data class Room(
    val id: String,
    val code: String,
    @SerialName("host_id") val hostId: String,
    val name: String,
    val status: String,
    @SerialName("auto_accept_suggestions") val autoAccept: Boolean = false,
    /** null — без лимита. Если колонки в БД нет, остаётся дефолт; реальный лимит хост сообщает через Presence. */
    @SerialName("max_members") val maxMembers: Int? = 3
)

@Serializable
data class Suggestion(
    val id: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("sender_id") val senderId: String,
    val type: String,
    val payload: JsonObject,
    val status: String
)

@Serializable
data class Member(
    val userId: String,
    val displayName: String,
    val role: String,
    val joinedAtMs: Long = 0L,
    val pingMs: Long = 0L,
    /** Заполняет только хост: 0 — неизвестно, -1 — без лимита. */
    val limit: Int = 0
)
