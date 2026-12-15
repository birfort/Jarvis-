package com.jarvis.app.cloud

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Supabase Realtime (протокол Phoenix, vsn 1.0.0) поверх OkHttp WebSocket.
 * На каждую таблицу свой канал: если у одной таблицы не включена публикация,
 * вторая продолжает работать. Переподключение с нарастающей паузой.
 */
internal object Realtime {
    private val tables = listOf(Schema.ORBITS, Schema.PROFILES)
    private val ref = AtomicInteger(0)
    private val live = ConcurrentHashMap.newKeySet<String>()
    private var job: Job? = null
    @Volatile private var socket: WebSocket? = null

    fun isLive(table: String): Boolean = live.contains(table)

    fun stop() {
        job?.cancel()
        job = null
        socket?.cancel()
        socket = null
        live.clear()
    }

    fun start(
        scope: CoroutineScope,
        onEvent: (table: String, type: String, record: JSONObject) -> Unit,
        onStatus: (String) -> Unit
    ) {
        stop()
        job = scope.launch {
            var backoff = 2000L
            while (isActive) {
                val closed = CompletableDeferred<Unit>()
                var sentToken = ""
                onStatus("connecting")
                val ws = Supa.wsClient().newWebSocket(
                    Request.Builder().url(SupaConfig.WS_URL).build(),
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            for (t in tables) webSocket.send(joinMessage(t, Supa.accessToken()))
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            try {
                                handle(JSONObject(text), onEvent, onStatus, closed)
                            } catch (_: Exception) {
                            }
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            closed.complete(Unit)
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            closed.complete(Unit)
                        }
                    }
                )
                socket = ws
                sentToken = Supa.accessToken()
                var tick = 0
                while (isActive && !closed.isCompleted) {
                    delay(1000)
                    tick++
                    if (tick % 25 == 0) {
                        ws.send(JSONObject().put("topic", "phoenix").put("event", "heartbeat").put("payload", JSONObject()).put("ref", nextRef()).toString())
                        try {
                            Supa.ensureSession()
                        } catch (_: Exception) {
                        }
                        val tok = Supa.accessToken()
                        if (tok.isNotBlank() && tok != sentToken) {
                            sentToken = tok
                            for (t in tables) {
                                ws.send(
                                    JSONObject().put("topic", topic(t)).put("event", "access_token")
                                        .put("payload", JSONObject().put("access_token", tok)).put("ref", nextRef()).toString()
                                )
                            }
                        }
                    }
                    if (tick == 8 && live.isNotEmpty()) backoff = 2000L
                }
                ws.cancel()
                socket = null
                live.clear()
                onStatus("off")
                if (!isActive) break
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
    }

    private fun nextRef(): String = ref.incrementAndGet().toString()

    private fun topic(table: String) = "realtime:jarvis-$table"

    private fun joinMessage(table: String, token: String): String {
        val change = JSONObject().put("event", "*").put("schema", "public").put("table", table)
        val config = JSONObject()
            .put("broadcast", JSONObject().put("ack", false).put("self", false))
            .put("presence", JSONObject().put("key", ""))
            .put("postgres_changes", JSONArray().put(change))
        val payload = JSONObject().put("config", config).put("access_token", token)
        return JSONObject().put("topic", topic(table)).put("event", "phx_join").put("payload", payload).put("ref", nextRef()).toString()
    }

    private fun handle(
        msg: JSONObject,
        onEvent: (String, String, JSONObject) -> Unit,
        onStatus: (String) -> Unit,
        closed: CompletableDeferred<Unit>
    ) {
        val tp = msg.optString("topic")
        val payload = msg.optJSONObject("payload") ?: JSONObject()
        when (msg.optString("event")) {
            "phx_reply" -> {
                val table = tables.firstOrNull { topic(it) == tp } ?: return
                if (payload.optString("status") == "ok") {
                    live.add(table)
                    onStatus("live")
                } else {
                    live.remove(table)
                    onStatus("error")
                }
            }
            "postgres_changes" -> {
                val data = payload.optJSONObject("data") ?: return
                val rec = data.optJSONObject("record") ?: data.optJSONObject("old_record") ?: return
                onEvent(data.optString("table"), data.optString("type"), rec)
            }
            "phx_error", "phx_close" -> closed.complete(Unit)
        }
    }
}
