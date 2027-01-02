package com.jarvis.app.ui.listen

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.MainActivity
import com.jarvis.app.island.IslandAction
import com.jarvis.app.island.IslandBus
import com.jarvis.app.island.IslandItem
import com.jarvis.app.island.Kind
import com.jarvis.app.island.Tone
import com.jarvis.app.listen.room.ListeningRoomManager
import com.jarvis.app.listen.room.RoomRole
import com.jarvis.app.listen.room.RoomUi
import com.jarvis.app.listen.room.Suggestion
import com.jarvis.app.v101.JarvisTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Открыта ли шторка комнаты. */
object ListenNav {
    var open by mutableStateOf(false)

    /** Код из приглашения, ждущий подтверждения. */
    var invite by mutableStateOf<String?>(null)

    fun confirm(code: String) {
        invite = code
        open = true
    }

    fun close() {
        invite = null
        open = false
    }
}

/** Переживает закрытие шторки: вход, выход и отправка не обрываются на середине. */
internal val roomScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

private fun RoomUi.listeners(): Int? = if (room == null) null else maxOf(1, members.size)

/** Число слушателей или null вне комнаты. Подписка только на это значение. */
@Composable
private fun rememberListeners(): Int? {
    val flow = remember { ListeningRoomManager.ui.map { it.listeners() }.distinctUntilChanged() }
    val value by flow.collectAsState(initial = ListeningRoomManager.ui.value.listeners())
    return value
}

@Composable
internal fun rememberIsRoomGuest(): Boolean {
    val flow = remember { ListeningRoomManager.ui.map { it.role == RoomRole.GUEST }.distinctUntilChanged() }
    val value by flow.collectAsState(initial = ListeningRoomManager.ui.value.role == RoomRole.GUEST)
    return value
}

internal fun suggestToRoom(ctx: Context, track: JarvisTrack) {
    val app = ctx.applicationContext
    roomScope.launch {
        val ok = ListeningRoomManager.suggestTrack(track).isSuccess
        Toast.makeText(app, if (ok) "Отправлено хосту" else "Не удалось отправить", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun CountPill(count: Int, accent: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.clip(shape).background(accent.copy(alpha = 0.18f)).border(1.dp, accent.copy(alpha = 0.45f), shape)
            .clickable { ListenNav.open = true }.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(Icons.Rounded.Groups, "Комната, слушателей: $count", tint = accent, modifier = Modifier.size(16.dp))
        Text(count.toString(), color = Color.White, fontSize = 12.sp)
    }
}

/** Индикатор в мини-плеере: виден только в комнате. */
@Composable
fun RoomBadge(accent: Color) {
    rememberListeners()?.let { CountPill(it, accent, Modifier.padding(horizontal = 4.dp)) }
}

/** Точка входа в верхней панели плеера. */
@Composable
fun RoomEntryButton(accent: Color) {
    val count = rememberListeners()
    if (count != null) CountPill(count, accent)
    else IconButton(onClick = { ListenNav.open = true }) {
        Icon(Icons.Rounded.Groups, "Слушать вместе", tint = Color.White)
    }
}

/** Карточка Острова, когда приложение не на экране. Только общая шина: Bip и «Карман» не затрагиваются. */
internal object RoomIsland {
    private const val ID = "room_suggestion"

    fun post(app: Context, s: Suggestion) {
        val p = ListeningRoomManager.payload(s) ?: return
        IslandBus.post(IslandItem(ID, Kind.MESSAGE).apply {
            title = "Предложение в комнату"
            subtitle = suggestionTitle(s, p.name, p.tracks.firstOrNull()?.title, p.tracks.size)
            body = subtitle
            ttlMs = 8_000L
            actions = listOf(
                IslandAction("Следующим", Tone.ACCENT) { ListeningRoomManager.playNext(s) },
                IslandAction("Открыть") { open(app) }
            )
            onTap = { open(app); true }
        })
    }

    fun clear() = IslandBus.remove(ID)

    private fun open(app: Context) {
        ListenNav.open = true
        runCatching {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }
}

internal fun suggestionTitle(s: Suggestion, name: String, first: String?, count: Int): String =
    if (s.type == "collection") "${name.ifBlank { "Плейлист" }} · треков: $count" else first ?: "Трек"
