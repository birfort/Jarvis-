package com.jarvis.app.listen.room

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.broadcast
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.decodeRecord
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.realtime.track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Только транспорт: Postgrest + Realtime (Broadcast, Presence, Postgres Changes). */
class RoomSyncRepository(private val client: SupabaseClient) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var channel: RealtimeChannel? = null

    val userId: String get() = client.auth.currentUserOrNull()?.id ?: error("Войдите в аккаунт")

    suspend fun createRoom(name: String, display: String, maxMembers: Int?): Room {
        suspend fun call(withLimit: Boolean): Room = client.postgrest.rpc(
            "listen_create_room", buildJsonObject {
                put("p_name", name); put("p_display", display)
                if (withLimit) put("p_max_members", maxMembers)
            }
        ).decodeAs()
        return try {
            call(true)
        } catch (e: RestException) {
            // в БД ещё нет параметра p_max_members (PostgREST: функция с такой сигнатурой не найдена)
            val m = "${e.error} ${e.description} ${e.message}"
            if ("PGRST202" in m || "Could not find the function" in m || "p_max_members" in m) call(false) else throw e
        }
    }

    suspend fun joinRoom(code: String, display: String): Room = client.postgrest.rpc(
        "listen_join_room", buildJsonObject { put("p_code", code); put("p_display", display) }
    ).decodeAs()

    suspend fun serverNowMs(): Long = client.postgrest.rpc("listen_server_now_ms").decodeAs()

    suspend fun connect(
        scope: CoroutineScope,
        room: Room,
        me: Member,
        onState: (PlayerState) -> Unit,
        onClosed: () -> Unit,
        onMembers: (List<Member>) -> Unit,
        onSuggestion: (Suggestion) -> Unit,
        onSuggestionStatus: (id: String, status: String) -> Unit,
        onConnected: (Boolean) -> Unit
    ) {
        val ch = client.channel("listen:${room.id}") {
            isPrivate = true
            presence { key = me.userId }
        }
        channel = ch
        ch.broadcastFlow<JsonObject>("state")
            .onEach { runCatching { onState(json.decodeFromJsonElement(PlayerState.serializer(), it)) } }
            .launchIn(scope)
        ch.broadcastFlow<JsonObject>("closed").onEach { onClosed() }.launchIn(scope)
        // сначала leaves, потом joins: повторный track() с тем же ключом не должен «выкидывать» участника
        val present = LinkedHashMap<String, Member>()
        ch.presenceChangeFlow()
            .onEach { change ->
                change.leaves.keys.forEach { present.remove(it) }
                change.joins.forEach { (key, p) ->
                    runCatching { json.decodeFromJsonElement(Member.serializer(), p.state) }.onSuccess { present[key] = it }
                }
                onMembers(present.values.toList())
            }
            .launchIn(scope)
        ch.status.onEach { onConnected(it == RealtimeChannel.Status.SUBSCRIBED) }.launchIn(scope)
        ch.postgresChangeFlow<PostgresAction>("public") { table = "listen_suggestions" }
            .onEach { a ->
                when (a) {
                    is PostgresAction.Insert ->
                        runCatching { a.decodeRecord<Suggestion>() }.getOrNull()?.takeIf { it.roomId == room.id }?.let(onSuggestion)
                    // в UPDATE крупный payload может не прийти — берём только id и статус
                    is PostgresAction.Update -> {
                        val id = (a.record["id"] as? JsonPrimitive)?.content
                        val status = (a.record["status"] as? JsonPrimitive)?.content
                        if (id != null && status != null) onSuggestionStatus(id, status)
                    }
                    else -> Unit
                }
            }
            .launchIn(scope)
        ch.postgresChangeFlow<PostgresAction>("public") { table = "listen_rooms" }
            .filterIsInstance<PostgresAction.Update>()
            .onEach { a ->
                val r = runCatching { a.decodeRecord<Room>() }.getOrNull()
                if (r?.id == room.id && r.status == "closed") onClosed()
            }
            .launchIn(scope)
        ch.subscribe(blockUntilSubscribed = true)
        ch.track(me)
    }

    suspend fun isRoomOpen(roomId: String): Boolean =
        client.from("listen_rooms").select { filter { eq("id", roomId) } }
            .decodeList<Room>().firstOrNull()?.status == "open"

    /** Всё, что разрешает RLS: хосту — вся комната, гостю — свои предложения. */
    suspend fun visibleSuggestions(roomId: String): List<Suggestion> =
        client.from("listen_suggestions").select { filter { eq("room_id", roomId) } }.decodeList()

    suspend fun updatePresence(me: Member) { channel?.track(me) }

    suspend fun sendState(state: PlayerState) {
        channel?.broadcast("state", json.encodeToJsonElement(PlayerState.serializer(), state).jsonObject)
    }

    suspend fun pendingSuggestions(roomId: String): List<Suggestion> =
        client.from("listen_suggestions").select {
            filter { eq("room_id", roomId); eq("status", "pending") }
        }.decodeList()

    suspend fun suggest(roomId: String, type: String, payload: SuggestionPayload): Suggestion {
        return client.from("listen_suggestions").insert(buildJsonObject {
            put("room_id", roomId)
            put("type", type)
            put("payload", json.encodeToJsonElement(SuggestionPayload.serializer(), payload))
        }) { select() }.decodeSingle()
    }

    fun decodePayload(s: Suggestion): SuggestionPayload =
        json.decodeFromJsonElement(SuggestionPayload.serializer(), s.payload)

    suspend fun setSuggestionStatus(id: String, status: String) {
        client.from("listen_suggestions").update({ set("status", status) }) { filter { eq("id", id) } }
    }

    suspend fun setAutoAccept(roomId: String, on: Boolean) {
        client.from("listen_rooms").update({ set("auto_accept_suggestions", on) }) { filter { eq("id", roomId) } }
    }

    suspend fun closeRoom(roomId: String) {
        channel?.broadcast("closed", buildJsonObject { put("roomId", roomId) })
        client.from("listen_rooms").update({ set("status", "closed") }) { filter { eq("id", roomId) } }
    }

    suspend fun leaveRoom(roomId: String) {
        val uid = userId
        client.from("listen_room_members").delete { filter { eq("room_id", roomId); eq("user_id", uid) } }
    }

    suspend fun disconnect() {
        channel?.let { runCatching { it.untrack() }; runCatching { client.realtime.removeChannel(it) } }
        channel = null
    }
}
