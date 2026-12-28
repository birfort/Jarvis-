@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.jarvis.app.ui.listen

import com.jarvis.app.listen.room.RoomSave
import com.jarvis.app.listen.room.TrackRef
import com.jarvis.app.music.PlaylistEntity
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.jarvis.app.island.QrMaker
import com.jarvis.app.share.RoomLink
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.app.cloud.Cloud
import com.jarvis.app.cloud.Tier
import com.jarvis.app.island.Entitlements
import com.jarvis.app.listen.room.ListeningRoomManager
import com.jarvis.app.listen.room.PlayerState
import com.jarvis.app.listen.room.Room
import com.jarvis.app.listen.room.RoomRole
import com.jarvis.app.listen.room.RoomUi
import com.jarvis.app.listen.room.Suggestion
import com.jarvis.app.music.MusicDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Muted = Color.White.copy(alpha = 0.6f)
private val Danger = Color(0xFFFF6B81)

/** Единственная точка подключения в MainShell: шторка комнаты и плашка нового предложения. */
@Composable
fun BoxScope.ListeningRoomHost(accent: Color, onBrowse: (section: Int) -> Unit, onUpgrade: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var incoming by remember { mutableStateOf<Suggestion?>(null) }
    var shown by remember { mutableStateOf<Suggestion?>(null) }

    DisposableEffect(lifecycle) {
        ListeningRoomManager.notifier = { s ->
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                incoming = s
                shown = s
            } else RoomIsland.post(app, s)
        }
        ListeningRoomManager.onSuggestionGone = { s ->
            if (incoming?.id == s.id) incoming = null
            RoomIsland.clear()
        }
        onDispose {
            ListeningRoomManager.notifier = { s -> RoomIsland.post(app, s) }
            ListeningRoomManager.onSuggestionGone = { RoomIsland.clear() }
        }
    }
    LaunchedEffect(incoming?.id) { if (incoming != null) { delay(6_000); incoming = null } }

    AnimatedVisibility(
        visible = incoming != null && !ListenNav.open,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter).zIndex(35f).statusBarsPadding().padding(top = 52.dp, start = 16.dp, end = 16.dp)
    ) {
        val s = shown
        val p = remember(s?.id) { s?.let(ListeningRoomManager::payload) }
        if (s != null && p != null) {
            val shape = RoundedCornerShape(22.dp)
            Row(
                Modifier.widthIn(max = 520.dp).clip(shape).background(Color(0xF014161A))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), shape).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    suggestionTitle(s, p.name, p.tracks.firstOrNull()?.title, p.tracks.size),
                    Modifier.weight(1f).padding(start = 6.dp), color = Color.White, fontSize = 13.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Pill("Следующим", accent) { ListeningRoomManager.playNext(s); incoming = null }
                Pill("Открыть", Color.White) { ListenNav.open = true; incoming = null }
            }
        }
    }

    if (ListenNav.open) RoomSheet(accent, onBrowse, onUpgrade)
}

@Composable
private fun RoomSheet(accent: Color, onBrowse: (Int) -> Unit, onUpgrade: () -> Unit) {
    val ui by ListeningRoomManager.ui.collectAsState()
    ModalBottomSheet(
        onDismissRequest = { ListenNav.close(); ListeningRoomManager.clearError() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xF5111316),
        contentColor = Color.White
    ) {
        val room = ui.room
        val invite = ListenNav.invite
        if (invite != null && room?.code?.uppercase() != invite) InviteConfirm(invite, ui, accent)
        else if (room == null) Lobby(accent, ui.error)
        else ActiveRoom(
            ui, room, accent,
            onBrowse = { ListenNav.open = false; onBrowse(it) },
            onUpgrade = { ListenNav.open = false; onUpgrade() }
        )
    }
}

private fun displayName(): String =
    Cloud.state.value.me?.let { it.nickname.ifBlank { it.publicId } }?.ifBlank { null } ?: "Слушатель"

@Composable
private fun InviteConfirm(code: String, ui: RoomUi, accent: Color) {
    val ctx = LocalContext.current.applicationContext
    var busy by remember { mutableStateOf(false) }
    val inRoom = ui.room != null
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Подключиться к комнате?", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(code, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, color = accent)
        if (inRoom) Text(
            if (ui.role == RoomRole.HOST) "Твоя текущая комната закроется для всех участников."
            else "Ты выйдешь из текущей комнаты.",
            fontSize = 13.sp, color = Muted
        )
        val label = when {
            busy -> "Подключаемся…"
            inRoom -> "Перейти в эту комнату"
            else -> "Подключиться"
        }
        Pill(label, accent, Modifier.fillMaxWidth(), filled = true, enabled = !busy) {
            busy = true
            roomScope.launch {
                if (inRoom) ListeningRoomManager.leave()
                // при ошибке приглашение сбрасывается, и лобби показывает её текст
                ListeningRoomManager.join(ctx, code, displayName())
                if (ListenNav.invite == code) ListenNav.invite = null
                busy = false
            }
        }
        Pill("Отмена", Color.White, Modifier.fillMaxWidth(), enabled = !busy) { ListenNav.close() }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Lobby(accent: Color, error: String?) {
    val ctx = LocalContext.current.applicationContext
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val clipboard = LocalClipboardManager.current

    fun connect(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        roomScope.launch { try { block() } finally { busy = false } }
    }

    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Слушать вместе", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Одна музыка на всех. Гости предлагают треки, решает хост.", fontSize = 13.sp, color = Muted)
        Pill(if (busy) "Подключаемся…" else "Создать комнату", accent, Modifier.fillMaxWidth(), filled = true, enabled = !busy) {
            val name = displayName()
            connect { ListeningRoomManager.create(ctx, "Комната $name".take(60), name) }
        }
        OutlinedTextField(
            value = code, onValueChange = { code = it.take(200) }, singleLine = true,
            label = { Text("Код комнаты или приглашение") }, modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                Pill("Вставить", accent, Modifier.padding(end = 8.dp)) {
                    val text = clipboard.getText()?.text.orEmpty()
                    val found = RoomLink.find(text)
                    if (found != null) code = found
                    else Toast.makeText(ctx, "В буфере нет кода комнаты", Toast.LENGTH_SHORT).show()
                }
            }
        )
        val parsed = remember(code) { RoomLink.find(code) }
        Pill("Войти по коду", accent, Modifier.fillMaxWidth(), enabled = !busy && parsed != null) {
            val target = parsed ?: return@Pill
            connect { ListeningRoomManager.join(ctx, target, displayName()) }
        }
        if (error != null) Text(error, color = Danger, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ActiveRoom(ui: RoomUi, room: Room, accent: Color, onBrowse: (Int) -> Unit, onUpgrade: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val tier by Entitlements.tierFlow.collectAsState()
    val host = ui.role == RoomRole.HOST
    val hostName = ui.members.firstOrNull { it.role == "host" }?.displayName ?: "хостом"
    val names = remember(ui.members) { ui.members.associate { it.userId to it.displayName } }
    val split = remember(ui.suggestions) { ui.suggestions.partition { it.type == "collection" } }
    val count = maxOf(1, ui.members.size)
    val limit = ui.limit
    var picking by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item("header", "header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (host) "Ты хост" else "Слушаешь с $hostName", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                val mode = when {
                    ui.queueMode == PlayerState.MODE_GUEST -> "Коллекция гостя"
                    host -> "Моя очередь"
                    else -> "Очередь хоста"
                }
                Text(mode + if (ui.connected) "" else " · переподключение…", color = accent, fontSize = 12.sp)
                Text(room.code, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                var showQr by remember { mutableStateOf(false) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Скопировать код", accent, Modifier.weight(1f)) {
                        clipboard.setText(AnnotatedString(room.code))
                        Toast.makeText(ctx, "Код скопирован", Toast.LENGTH_SHORT).show()
                    }
                    Pill("QR", accent, filled = showQr) { showQr = !showQr }
                }
                Pill("Поделиться приглашением", accent, Modifier.fillMaxWidth()) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, RoomLink.invite(room.code))
                    runCatching { ctx.startActivity(Intent.createChooser(send, null)) }
                }
                if (showQr) RoomQr(room.code)
                Text("Участники: $count / ${limit ?: "∞"}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        ui.shared?.let { ref -> item("shared", "shared") { SharedTrack(ref, accent) } }
        if (!host || !ui.connected) item("catch_up", "controls") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ui.interrupted) Text("Звук на паузе только у тебя — комната играет дальше", color = Muted, fontSize = 12.sp)
                Pill(
                    if (host) "Переподключиться" else "Догнать хоста", accent, Modifier.fillMaxWidth(),
                    filled = ui.interrupted || !ui.connected
                ) { if (host) ListeningRoomManager.reconnect() else ListeningRoomManager.catchUp() }
            }
        }
        items(ui.members, key = { "m_${it.userId}" }, contentType = { "member" }) { m ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (ui.connected) Color(0xFF4ADE80) else Muted))
                Spacer(Modifier.width(10.dp))
                Text(m.displayName + if (m.userId == ListeningRoomManager.myUserId) " (ты)" else "", Modifier.weight(1f), maxLines = 1)
                if (m.role == "host") Text("хост  ", color = accent, fontSize = 12.sp)
                if (m.pingMs > 0) Text("${m.pingMs} мс", color = Muted, fontSize = 12.sp)
            }
        }
        if (host && limit != null && count >= limit && tier != Tier.APEX) item("upsell", "upsell") {
            GlassCard(Modifier.clickable(onClick = onUpgrade)) {
                Text("Комната заполнена. Расширить с ${if (tier == Tier.FREE) "CORE" else "APEX"} →", color = accent, fontSize = 13.sp)
            }
        }
        if (host) {
            item("controls", "controls") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Вернуть мою очередь", accent, Modifier.fillMaxWidth(), filled = ui.canRestore, enabled = ui.canRestore) {
                        ListeningRoomManager.restoreMyQueue()
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Автодобавлять предложения", Modifier.weight(1f), fontSize = 14.sp)
                        Switch(
                            checked = room.autoAccept,
                            onCheckedChange = { ListeningRoomManager.setAutoAccept(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = accent)
                        )
                    }
                }
            }
            val (lists, singles) = split
            if (ui.collections.isNotEmpty()) item("saved_title", "title") { Section("Коллекции гостей") }
            items(ui.collections, key = { "c_${it.id}" }, contentType = { "collection" }) { CollectionCard(it, accent) }
            item("s_title", "title") { Section("Предложения (${ui.suggestions.size})") }
            if (ui.suggestions.isEmpty()) item("s_empty", "hint") { Text("Пока пусто", color = Muted, fontSize = 13.sp) }
            if (singles.isNotEmpty()) item("s_tracks", "sub") { Text("Треки · ${singles.size}", color = Muted, fontSize = 12.sp) }
            items(singles, key = { "s_${it.id}" }, contentType = { "suggestion" }) { SuggestionRow(it, names[it.senderId], accent, true) }
            if (lists.isNotEmpty()) item("s_lists", "sub") { Text("Плейлисты и лайки · ${lists.size}", color = Muted, fontSize = 12.sp) }
            items(lists, key = { "s_${it.id}" }, contentType = { "suggestion" }) { SuggestionRow(it, names[it.senderId], accent, true) }
        } else {
            item("guest", "controls") {
                Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Предложить трек: меню ⋮ у трека → «Предложить в комнату»", color = Muted, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Из поиска", accent, Modifier.weight(1f), filled = true) { onBrowse(0) }
                        Pill("Из библиотеки", accent, Modifier.weight(1f)) { onBrowse(1) }
                    }
                    Pill("Предложить мои лайки / плейлист", accent, Modifier.fillMaxWidth()) { picking = !picking }
                    if (picking) CollectionPicker(accent) { picking = false }
                }
            }
            if (ui.sent.isNotEmpty()) item("sent_title", "title") { Section("Отправленные") }
            items(ui.sent, key = { "p_${it.id}" }, contentType = { "sent" }) { SuggestionRow(it, null, accent, false) }
        }
        item("exit", "exit") {
            var confirm by remember { mutableStateOf(false) }
            val label = when {
                !host -> "Выйти из комнаты"
                confirm -> "Точно закрыть для всех?"
                else -> "Закрыть комнату"
            }
            Pill(label, Danger, Modifier.fillMaxWidth()) {
                if (host && !confirm) confirm = true else roomScope.launch { ListeningRoomManager.leave() }
            }
        }
        ui.error?.let { e -> item("error", "hint") { Text(e, color = Danger, fontSize = 13.sp) } }
    }
}

@Composable
private fun SuggestionRow(s: Suggestion, sender: String?, accent: Color, host: Boolean) {
    val p = remember(s.id) { ListeningRoomManager.payload(s) } ?: return
    GlassCard {
        Text(
            suggestionTitle(s, p.name, p.tracks.firstOrNull()?.title, p.tracks.size),
            maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold
        )
        val artist = if (s.type == "track") p.tracks.firstOrNull()?.artist.orEmpty() else ""
        val line = listOfNotNull(artist.ifBlank { null }, sender?.let { "от $it" }).joinToString(" · ")
        if (line.isNotEmpty()) Text(line, color = Muted, fontSize = 12.sp, maxLines = 1)
        if (s.type == "collection") SaveListPill(p.name, p.tracks, accent)
        if (host) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Врубить сейчас", accent, Modifier.weight(1.3f), filled = true) { ListeningRoomManager.playNow(s) }
                Pill("Следующим", accent, Modifier.weight(1f)) { ListeningRoomManager.playNext(s) }
                Pill("Отклонить", Color.White, Modifier.weight(1f)) { ListeningRoomManager.reject(s) }
            }
        } else {
            val status = when (s.status) {
                "accepted" -> "Добавлено"
                "rejected" -> "Отклонено"
                else -> "Ожидает"
            }
            Text(status, color = if (s.status == "rejected") Danger else accent, fontSize = 12.sp)
        }
    }
}

/** id == null — лайки. */
private data class Choice(val id: Long?, val name: String, val count: Int)

@Composable
private fun CollectionPicker(accent: Color, onDone: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val choices by produceState<List<Choice>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val db = MusicDb.get(app)
                listOf(Choice(null, "Мои лайки", db.music().libraryNow().size)) +
                    db.playlists().all().map { Choice(it.id, it.name, db.playlists().tracks(it.id).size) }
            }.getOrDefault(emptyList())
        }
    }
    GlassCard {
        val list = choices
        if (list == null) Text("Загружаем…", color = Muted, fontSize = 13.sp)
        else list.forEach { c ->
            key(c.id) {
                Row(
                    Modifier.fillMaxWidth().alpha(if (c.count > 0) 1f else 0.4f).clickable(enabled = c.count > 0) {
                        roomScope.launch {
                            val id = c.id
                            val result = if (id == null) ListeningRoomManager.suggestLiked()
                            else ListeningRoomManager.suggestPlaylist(id, c.name)
                            Toast.makeText(app, if (result.isSuccess) "Отправлено хосту" else "Не удалось отправить", Toast.LENGTH_SHORT).show()
                        }
                        onDone()
                    }.padding(vertical = 8.dp)
                ) {
                    Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${c.count}", color = accent)
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape).then(modifier).padding(12.dp),
        content = content
    )
}

@Composable
private fun Pill(
    text: String, color: Color, modifier: Modifier = Modifier,
    filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.alpha(if (enabled) 1f else 0.4f).clip(shape).background(if (filled) color else color.copy(alpha = 0.14f))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, color = if (filled) Color(0xFF04140D) else color, fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RoomQr(code: String) {
    val qr by produceState<ImageBitmap?>(initialValue = null, code) {
        value = withContext(Dispatchers.Default) { QrMaker.make(RoomLink.of(code))?.asImageBitmap() }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(220.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(10.dp)) {
            qr?.let { Image(it, "QR-код комнаты $code", Modifier.fillMaxSize()) }
        }
    }
}

@Composable
private fun SharedTrack(ref: TrackRef, accent: Color) {
    val app = LocalContext.current.applicationContext
    var choosing by remember(ref.sourceKey) { mutableStateOf(false) }
    val lists by produceState(initialValue = emptyList<PlaylistEntity>(), choosing) {
        if (choosing) value = runCatching { RoomSave.playlists(app) }.getOrDefault(emptyList())
    }
    fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
    fun add(id: Long?) {
        choosing = false
        roomScope.launch {
            val added = runCatching { RoomSave.toPlaylist(app, id, "Из комнаты", listOf(ref)) }
            toast(added.map { if (it > 0) "Добавлено в плейлист" else "Уже в плейлисте" }.getOrDefault("Не удалось сохранить"))
        }
    }
    GlassCard {
        Text("От гостя: ${ref.title}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
        Text(ref.artist, color = Muted, fontSize = 12.sp, maxLines = 1)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("В лайки", accent, Modifier.weight(1f), filled = true) {
                roomScope.launch {
                    val result = runCatching { RoomSave.like(app, ref) }
                    toast(result.map { if (it) "Добавлено в лайки" else "Уже в лайках" }.getOrDefault("Не удалось сохранить"))
                }
            }
            Pill("В плейлист", accent, Modifier.weight(1f)) { choosing = !choosing }
        }
        if (choosing) {
            Text("«Из комнаты»", color = accent, modifier = Modifier.fillMaxWidth().clickable { add(null) }.padding(vertical = 10.dp))
            lists.filterNot { it.name.equals("Из комнаты", true) }.forEach { p ->
                Text(p.name, maxLines = 1, modifier = Modifier.fillMaxWidth().clickable { add(p.id) }.padding(vertical = 10.dp))
            }
        }
    }
}

@Composable
private fun SaveListPill(name: String, tracks: List<TrackRef>, accent: Color) {
    val app = LocalContext.current.applicationContext
    Pill("Сохранить весь список себе", accent, Modifier.fillMaxWidth().padding(top = 8.dp)) {
        roomScope.launch {
            val result = runCatching { RoomSave.toPlaylist(app, null, name.ifBlank { "Из комнаты" }, tracks) }
            val text = result.map { if (it > 0) "Сохранено треков: $it" else "Всё уже сохранено" }.getOrDefault("Не удалось сохранить")
            Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun CollectionCard(s: Suggestion, accent: Color) {
    val p = remember(s.id) { ListeningRoomManager.payload(s) } ?: return
    GlassCard {
        Text(suggestionTitle(s, p.name, null, p.tracks.size), maxLines = 1, overflow = TextOverflow.Ellipsis)
        SaveListPill(p.name, p.tracks, accent)
    }
}
