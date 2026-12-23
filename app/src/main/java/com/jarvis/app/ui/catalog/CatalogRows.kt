package com.jarvis.app.ui.catalog

import androidx.compose.runtime.Immutable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.island.Feature
import com.jarvis.app.music.MusicAlbum
import com.jarvis.app.music.MusicArtist
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.music.TopHit
import com.jarvis.app.player.OfflineDownloads
import com.jarvis.app.player.OfflineState
import com.jarvis.app.ui.TierGate
import com.jarvis.app.ui.al
import com.jarvis.app.ui.glass
import com.jarvis.app.ui.theme.J

/** Действия над треком. Один стабильный объект на экран: строки списка не пересоздают лямбды и не перерисовываются зря. */
@Stable
interface TrackActions {
    fun play(track: MusicTrack)
    fun toggleLibrary(track: MusicTrack, currentlyInLibrary: Boolean)
    fun enqueue(track: MusicTrack)
    fun playNext(track: MusicTrack)

    /** Если не null — в меню ⋮ появляется пункт удаления (из истории и т.п.). */
    val removeLabel: String? get() = null
    fun remove(track: MusicTrack) {}

    /**
     * Скачать трек в офлайн-кэш / отменить загрузку / удалить скачанное — смотря по текущему состоянию.
     * Доступ по тарифу проверяет UI ([requestDownload]) до вызова.
     */
    fun toggleDownload(track: MusicTrack, state: OfflineState) {}
}

/**
 * Единая точка кнопки «Скачать»: сначала тариф (TierGate.check(Feature.OFFLINE_DOWNLOAD) — без CORE откроется плашка
 * тарифов, ничего не скачивается), потом само действие. Удаление уже скачанного и отмена идущей загрузки тариф не требуют:
 * пользователь должен мочь освободить место и после окончания подписки.
 */
internal fun requestDownload(track: MusicTrack, state: OfflineState, actions: TrackActions) {
    if (state is OfflineState.None && !TierGate.check(Feature.OFFLINE_DOWNLOAD)) return
    actions.toggleDownload(track, state)
}

/** Состояние офлайн-загрузки трека. Подписка точечная: от прогресса одного трека перерисовывается только его строка. */
@Composable
internal fun rememberOfflineState(trackId: String): OfflineState {
    val ctx = LocalContext.current.applicationContext
    val flow = remember(trackId) { OfflineDownloads.stateFlow(ctx, trackId) }
    val state by flow.collectAsState(initial = OfflineState.None)
    return state
}

// ───────────────────────── мелкие элементы ─────────────────────────

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val j = J()
    Row(modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        CText("✷", size = 22.sp, color = j.accent)
        Spacer(Modifier.width(8.dp))
        CText(text, size = 26.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) {
            CText(action, size = 14.sp, color = j.accent, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onAction).padding(8.dp))
        }
    }
}

@Composable
fun ExplicitBadge() {
    Box(Modifier.size(15.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        Text("E", color = Color(0xFF0B0E10), fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

/** [иконка источника] 2:16 — длительность с бейджем конкретного источника. */
@Composable
fun DurationPill(track: MusicTrack) {
    val j = J()
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.07f)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SourceIcon(track.source, 14.dp)
        CText(track.durationText, size = 13.sp, color = j.text.al(0.85f))
    }
}

@Composable
fun GlassSearchField(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    focusModifier: Modifier = Modifier
) {
    val j = J()
    val shape = RoundedCornerShape(50)
    Row(
        modifier.height(52.dp).glass(shape, dark = true, tint = j.accent.al(0.05f), strength = 0.45f).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, tint = j.text.al(0.9f), modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) CText(placeholder, size = 17.sp, color = j.muted)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = j.text, fontSize = 17.sp, fontFamily = LocalCatalogFont.current),
                cursorBrush = SolidColor(j.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }, onDone = { onSearch() }),
                modifier = Modifier.fillMaxWidth().then(focusModifier)
            )
        }
        AnimatedVisibility(value.isNotEmpty()) {
            IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, "Очистить", tint = j.text.al(0.85f), modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val j = J()
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) j.accent else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp)
    ) { CText(label, size = 16.sp, color = if (selected) j.onAccent else j.text.al(0.9f), weight = if (selected) FontWeight.SemiBold else null) }
}

@Composable
fun EmptyState(title: String, subtitle: String, modifier: Modifier = Modifier) {
    val j = J()
    Column(modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CText("✷", size = 34.sp, color = j.accent)
        CText(title, size = 18.sp, weight = FontWeight.SemiBold)
        CText(subtitle, size = 13.sp, color = j.muted, maxLines = 4)
    }
}

// ───────────────────────── меню ⋮ ─────────────────────────

@Composable
fun TrackMenuButton(track: MusicTrack, inLibrary: Boolean, actions: TrackActions) {
    val j = J()
    var open by remember { mutableStateOf(false) }
    // состояние читаем только пока меню открыто: закрытая кнопка ⋮ не подписывается на прогресс загрузки
    val offline = if (open) rememberOfflineState(track.id) else OfflineState.None
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.MoreVert, "Меню", tint = j.text.al(0.85f))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = Color(0xFF0B0E10).copy(alpha = 0.97f),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, j.accent.al(0.35f))
        ) {
            @Composable
            fun item(text: String, onClick: () -> Unit) = DropdownMenuItem(
                text = { CText(text, size = 15.sp, maxLines = 1) },
                onClick = { open = false; onClick() }
            )
            item(if (inLibrary) "Убрать из библиотеки" else "Добавить в библиотеку") { actions.toggleLibrary(track, inLibrary) }
            if (track.artist.isNotBlank()) item("Профиль артиста") { ArtistNav.open(track.artist) }
            item("В очередь") { actions.enqueue(track) }
            item("Играть следующим") { actions.playNext(track) }
            item(
                when (offline) {
                    is OfflineState.None -> "Скачать для офлайна"
                    is OfflineState.Downloading -> "Отменить загрузку"
                    is OfflineState.Done -> "Удалить из офлайна"
                }
            ) { requestDownload(track, offline, actions) }
            actions.removeLabel?.let { label -> item(label) { actions.remove(track) } }
        }
    }
}

// ───────────────────────── индикатор офлайна ─────────────────────────

/**
 * Аккуратный индикатор/кнопка скачивания в офлайн-кэш:
 *  - стрелка вниз — не скачан (тап: тариф CORE+, иначе плашка тарифов);
 *  - кольцо прогресса — качается (тап отменяет);
 *  - галочка в акцентном цвете — лежит на устройстве (тап удаляет из офлайна).
 */
@Composable
fun DownloadIndicator(track: MusicTrack, actions: TrackActions, modifier: Modifier = Modifier) {
    val j = J()
    val state = rememberOfflineState(track.id)
    val desc = when (state) {
        is OfflineState.None -> "Скачать для офлайна"
        is OfflineState.Downloading -> "Отменить загрузку"
        is OfflineState.Done -> "Скачано. Нажми, чтобы удалить из офлайна"
    }
    IconButton(
        onClick = { requestDownload(track, state, actions) },
        modifier = modifier.size(36.dp).semantics { contentDescription = desc }
    ) {
        when (state) {
            is OfflineState.None ->
                Icon(Icons.Rounded.Download, null, tint = j.text.al(0.55f), modifier = Modifier.size(20.dp))
            is OfflineState.Downloading ->
                if (state.progress in 0f..1f) {
                    CircularProgressIndicator(
                        progress = { state.progress.coerceAtLeast(0.04f) },
                        modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = j.accent, trackColor = j.accent.al(0.18f)
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = j.accent)
                }
            is OfflineState.Done ->
                Icon(Icons.Rounded.DownloadDone, null, tint = j.accent, modifier = Modifier.size(21.dp))
        }
    }
}

// ───────────────────────── строки ─────────────────────────

@Composable
fun TrackRow(track: MusicTrack, inLibrary: Boolean, actions: TrackActions, modifier: Modifier = Modifier) {
    val j = J()
    Row(
        modifier.padding(vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.045f)).border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(16.dp)).clickable { actions.play(track) }.padding(start = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverBox(track.coverUrl, track.artist, track.title, 56.dp, CoverShape12)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            CText(track.title, size = 18.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (track.isExplicit) ExplicitBadge()
                CText(track.artist, size = 15.sp, color = j.muted, modifier = Modifier.weight(1f, fill = false))
                if (track.alsoIn.isNotEmpty()) (listOf(track.source) + track.alsoIn).forEach { SourceIcon(it, 13.dp) }
            }
        }
        Spacer(Modifier.width(8.dp))
        DurationPill(track)
        DownloadIndicator(track, actions)
        TrackMenuButton(track, inLibrary, actions)
    }
}

@Composable
fun AlbumRow(album: MusicAlbum, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val j = J()
    Row(modifier.padding(vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.045f)).border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        CoverBox(album.coverUrl, album.artist, album.title, 56.dp, CoverShape12, trackFallback = false)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            CText(album.title, size = 18.sp)
            val meta = buildList {
                add(album.artist)
                if (album.year > 0) add(album.year.toString())
                if (album.trackCount > 0) add("${album.trackCount} тр.")
            }.joinToString(" · ")
            CText(meta, size = 14.sp, color = j.muted)
        }
        SourceIcon(album.source, 18.dp, Modifier.padding(horizontal = 12.dp))
    }
}

@Composable
fun ArtistRow(artist: MusicArtist, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val j = J()
    Row(modifier.padding(vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.045f)).border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        CoverBox(artist.imageUrl, "", artist.name, 56.dp, CircleShape, trackFallback = false)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            CText(artist.name, size = 18.sp)
            if (artist.followers > 0) CText(formatFollowers(artist.followers), size = 14.sp, color = j.muted)
        }
        SourceIcon(artist.source, 18.dp, Modifier.padding(horizontal = 12.dp))
    }
}

/** Круглая карточка артиста для горизонтального ряда на вкладке «Всё». */
@Composable
fun ArtistCircleCard(artist: MusicArtist, onClick: () -> Unit) {
    Column(
        Modifier.width(96.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CoverBox(artist.imageUrl, "", artist.name, 88.dp, CircleShape, trackFallback = false)
        CText(artist.name, size = 13.sp, maxLines = 2, modifier = Modifier.fillMaxWidth(), color = J().text.al(0.92f), align = TextAlign.Center)
    }
}

/** Лучшее совпадение: крупная обложка слева, название, артист, меню ⋮. */
@Composable
fun TopHitCard(hit: TopHit, inLibrary: Boolean, actions: TrackActions, onOpen: () -> Unit) {
    val j = J()
    val shape = RoundedCornerShape(26.dp)
    val (url, title, subtitle, artistForCover, circle) = when (hit) {
        is TopHit.OfTrack -> TopHitView(hit.track.coverUrl, hit.track.title, hit.track.artist, hit.track.artist, false)
        is TopHit.OfAlbum -> TopHitView(hit.album.coverUrl, hit.album.title, hit.album.artist + " · альбом", hit.album.artist, false)
        is TopHit.OfArtist -> TopHitView(hit.artist.imageUrl, hit.artist.name, "Артист", "", true)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .glass(shape, dark = true, tint = j.accent.al(0.05f), strength = 0.4f)
            .clickable(onClick = onOpen)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverBox(
            url, artistForCover, if (hit is TopHit.OfArtist) hit.artist.name else title, 104.dp,
            if (circle) CircleShape else CoverShape22, trackFallback = hit is TopHit.OfTrack
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CText(title, size = 22.sp, weight = FontWeight.Bold, maxLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceIcon(hit.source, 14.dp)
                CText(subtitle, size = 14.sp, color = j.muted, modifier = Modifier.weight(1f, fill = false))
            }
        }
        if (hit is TopHit.OfTrack) TrackMenuButton(hit.track, inLibrary, actions)
    }
}

@Immutable
private data class TopHitView(val url: String?, val title: String, val subtitle: String, val artist: String, val circle: Boolean)

private fun formatFollowers(n: Long): String = when {
    n >= 1_000_000 -> "%.1f млн подписчиков".format(n / 1_000_000.0)
    n >= 1_000 -> "${n / 1_000} тыс. подписчиков"
    else -> "$n подписчиков"
}
