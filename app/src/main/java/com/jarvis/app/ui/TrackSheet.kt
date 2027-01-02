package com.jarvis.app.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.island.Feature
import com.jarvis.app.music.LibrarySync
import com.jarvis.app.music.MusicSource
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.music.likeKeyOf
import com.jarvis.app.player.JarvisAudioPlayer
import com.jarvis.app.player.OfflineState
import com.jarvis.app.player.StreamResolver
import com.jarvis.app.player.WaveEngine
import com.jarvis.app.player.WaveMood
import com.jarvis.app.ui.catalog.ArtistNav
import com.jarvis.app.ui.catalog.TrackActions
import com.jarvis.app.ui.catalog.rememberOfflineState
import com.jarvis.app.ui.catalog.requestDownload
import com.jarvis.app.ui.dotify.SystemMediaBridge
import com.jarvis.app.ui.theme.J
import com.jarvis.app.v101.JarvisTrack

/** Трек по «артист — название»: берём из очереди плеера, иначе поток найдётся по названию. */
internal fun waveSeedTrack(artist: String, title: String): JarvisTrack {
    val current = JarvisAudioPlayer.currentTrack.value
    if (current.title == title && current.artist == artist) return current
    val id = "seed:" + likeKeyOf(artist, title).hashCode().toUInt().toString(16)
    return JarvisTrack(
        id = id, title = title, artist = artist, durationMs = 0L, durationText = "--:--",
        streamUri = StreamResolver.metaUri(id, artist, title)
    )
}

internal fun isLikedTrack(ctx: Context, artist: String, title: String): Boolean =
    ctx.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)
        .getBoolean("like:${likeKeyOf(artist, title)}", false)

/** «Не интересно»: дизлайк, бан в волне и пропуск, если трек сейчас играет. */
internal fun dislikeTrack(ctx: Context, t: JarvisTrack) {
    LibrarySync.mirrorDislike(ctx, t.artist, t.title, true)
    WaveEngine.dislike(t)
    val current = JarvisAudioPlayer.currentTrack.value
    if (current.title == t.title && current.artist == t.artist) JarvisAudioPlayer.next()
    Toast.makeText(ctx, "Больше не предложу в волне", Toast.LENGTH_SHORT).show()
}

private fun catalogTrack(t: JarvisTrack): MusicTrack? {
    val source = MusicSource.values().firstOrNull { it.name == t.id.substringBefore(':') } ?: return null
    return MusicTrack(source, t.id.substringAfter(':'), t.title, t.artist,
        coverUrl = t.artworkUrl, durationMs = t.durationMs, isExplicit = t.isExplicit)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackSheet(
    track: JarvisTrack,
    onDismiss: () -> Unit,
    liked: Boolean? = null,
    onLike: (() -> Unit)? = null,
    onQueue: (() -> Unit)? = null,
    onArtist: () -> Unit = {},
    download: Pair<MusicTrack, TrackActions>? = null,
    extra: List<Pair<String, () -> Unit>> = emptyList()
) {
    val ctx = LocalContext.current
    var isLiked by remember(track.id) { mutableStateOf(liked ?: isLikedTrack(ctx, track.artist, track.title)) }
    var timer by remember { mutableStateOf(false) }
    val sleep by JarvisAudioPlayer.sleepMinutes.collectAsState()
    val accent = J().accent
    fun close(action: () -> Unit) { onDismiss(); action() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF0B0E10).copy(alpha = 0.97f),
        contentColor = Color.White,
        scrimColor = Color.Black.copy(alpha = 0.6f)
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            Text(track.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f), maxLines = 1)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))) {
                Capsule(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Лайк", if (isLiked) accent else Color.White) {
                    if (onLike != null) onLike()
                    else SystemMediaBridge.setLikedTrack(ctx.applicationContext, track.artist, track.title, !isLiked)
                    isLiked = !isLiked
                }
                Capsule(Icons.Rounded.Add, "В очередь", Color.White) {
                    close { if (onQueue != null) onQueue() else JarvisAudioPlayer.enqueue(track, ctx = ctx.applicationContext) }
                }
                Capsule(Icons.Rounded.Share, "Поделиться", Color.White) {
                    close {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "${track.artist} — ${track.title}".removePrefix(" — "))
                        runCatching { ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (com.jarvis.app.ui.listen.rememberIsRoomGuest()) {
                SheetRow(Icons.Rounded.Groups, "Предложить в комнату") {
                    close { com.jarvis.app.ui.listen.suggestToRoom(ctx, track) }
                }
            }
            SheetRow(Icons.Rounded.Waves, "Волна по треку") {
                close { JarvisAudioPlayer.startWave(WaveMood.ALL, seedTrack = track, ctx = ctx.applicationContext) }
            }
            SheetRow(Icons.Rounded.Explicit, "Найти без цензуры") {
                close { JarvisAudioPlayer.findUncensored(ctx.applicationContext, track) }
            }
            SheetRow(Icons.Rounded.ThumbDown, "Не интересно") { close { dislikeTrack(ctx, track) } }
            if (track.artist.isNotBlank()) SheetRow(Icons.Rounded.Person, "Перейти к артисту") {
                close { ArtistNav.open(track.artist); onArtist() }
            }
            val music = download?.first ?: catalogTrack(track)
            if (music != null) {
                val state = rememberOfflineState(music.id)
                val label = when (state) {
                    is OfflineState.None -> "Скачать"
                    is OfflineState.Downloading -> "Отменить загрузку"
                    is OfflineState.Done -> "Удалить из офлайна"
                }
                // из плеера без каталога качаем напрямую, тариф проверяется так же
                SheetRow(Icons.Rounded.Download, label) {
                    close {
                        if (download != null) requestDownload(music, state, download.second)
                        else if (state !is OfflineState.None || TierGate.check(Feature.OFFLINE_DOWNLOAD)) {
                            val app = ctx.applicationContext
                            when (state) {
                                is OfflineState.None -> com.jarvis.app.player.OfflineDownloads.download(app, music)
                                is OfflineState.Downloading -> com.jarvis.app.player.OfflineDownloads.cancel(music)
                                is OfflineState.Done -> com.jarvis.app.player.OfflineDownloads.remove(app, music)
                            }
                        }
                    }
                }
            }
            SheetRow(Icons.Rounded.Bedtime, if (sleep > 0) "Таймер сна: $sleep мин" else "Таймер сна") { timer = !timer }
            if (timer) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(0, 15, 30, 60).forEach { m ->
                    TextButton(onClick = { close { JarvisAudioPlayer.setSleepTimer(m) } }) {
                        Text(if (m == 0) "Выкл" else "$m мин", color = accent)
                    }
                }
            }
            if (extra.isNotEmpty()) HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
            extra.forEach { (label, action) -> SheetRow(null, label) { close(action) } }
        }
    }
}

@Composable
private fun RowScope.Capsule(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Column(Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = tint)
        Text(label, fontSize = 11.sp, color = Color.White.copy(alpha = 0.75f))
    }
}

@Composable
private fun SheetRow(icon: ImageVector?, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp))
        Text(label, fontSize = 15.sp)
    }
}
