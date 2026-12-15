package com.jarvis.app.ui.catalog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.app.ui.al
import com.jarvis.app.ui.theme.J

/**
 * Экран поиска: строка + капсула источников, «Недавнее» до ввода, чипсы и выдача (Всё / Треки / Альбомы / Артисты).
 *
 * @param overlayBottomBars true — экран лежит под мини-плеером и навигацией (edge-to-edge): список сам оставляет под ними место.
 *                          false — хост (Scaffold.bottomBar) уже отдаёт padding.
 */
@Composable
fun MusicSearchScreen(
    modifier: Modifier = Modifier,
    overlayBottomBars: Boolean = true,
    vm: MusicSearchViewModel = viewModel()
) = CatalogHost {
    val j = J()
    val state by vm.state.collectAsStateWithLifecycle()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val libraryIds by vm.libraryIds.collectAsStateWithLifecycle()
    val bottomPad = rememberListBottomPadding(overlayBottomBars)

    var showSources by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    // новая выдача или другая вкладка — к началу списка
    LaunchedEffect(state.content?.query, state.tab) { listState.scrollToItem(0) }
    // прокрутка прячет клавиатуру
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { if (it) { keyboard?.hide(); focus.clearFocus() } }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassSearchField(
                value = vm.query,
                placeholder = "Поиск",
                onValueChange = vm::onQueryChange,
                onClear = vm::clearQuery,
                onSearch = { vm.submit(); keyboard?.hide() },
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            SourceCapsule(sources, onClick = { keyboard?.hide(); showSources = true })
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchTab.values().forEach { t -> FilterPill(t.label, state.tab == t) { vm.selectTab(t) } }
        }
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = j.accent, trackColor = Color.Transparent)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomPad)
        ) {
            val c = state.content
            when {
                // ── до ввода запроса: «Недавнее» ──
                c == null && !state.loading -> {
                    item(key = "recent-head") {
                        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            CText("Недавнее", size = 16.sp, color = j.muted, modifier = Modifier.weight(1f))
                            if (recent.isNotEmpty()) {
                                CText("Очистить", size = 16.sp, color = j.muted,
                                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = vm::clearRecent).padding(8.dp))
                            }
                        }
                    }
                    if (recent.isEmpty()) {
                        item(key = "recent-empty") { EmptyState("Пока пусто", "Здесь появятся твои запросы. Выбери источники справа и ищи.") }
                    } else {
                        items(recent, key = { "r:$it" }) { text -> RecentRow(text, onPick = { vm.pickRecent(text) }, onDelete = { vm.deleteRecent(text) }) }
                    }
                }

                c == null -> item(key = "first-loading") { EmptyState("Ищу…", "Опрашиваю: " + sources.joinToString { it.shortLabel() }) }

                else -> {
                    if (c.failures.isNotEmpty()) {
                        item(key = "failures") {
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                c.failures.forEach { CText(it, size = 12.sp, color = j.warn, maxLines = 2) }
                            }
                        }
                    }
                    if (c.isEmpty) {
                        item(key = "empty") { EmptyState("Ничего не нашлось", "Попробуй другой запрос или смени источники.") }
                    } else when (state.tab) {
                        SearchTab.ALL -> {
                            c.topHit?.let { hit ->
                                item(key = "top") {
                                    val inLib = (hit as? com.jarvis.app.music.TopHit.OfTrack)?.track?.id in libraryIds
                                    TopHitCard(hit, inLib, vm, onOpen = { vm.openHit(hit) })
                                }
                            }
                            if (c.previewTracks.isNotEmpty()) {
                                item(key = "h-tracks") {
                                    SectionTitle("Треки", action = if (c.tracks.size > c.previewTracks.size) "Все" else null, onAction = { vm.selectTab(SearchTab.TRACKS) })
                                }
                                items(c.previewTracks, key = { "t:${it.id}" }) { t -> TrackRow(t, t.id in libraryIds, vm) }
                            }
                            if (c.previewArtists.isNotEmpty()) {
                                item(key = "h-artists") {
                                    SectionTitle("Артисты", action = if (c.artists.size > c.previewArtists.size) "Все" else null, onAction = { vm.selectTab(SearchTab.ARTISTS) })
                                }
                                item(key = "row-artists") {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                                        items(c.previewArtists, key = { "a:${it.id}" }) { a -> ArtistCircleCard(a, onClick = { vm.openArtist(a) }) }
                                    }
                                }
                            }
                        }
                        SearchTab.TRACKS -> items(c.tracks, key = { "t:${it.id}" }) { t -> TrackRow(t, t.id in libraryIds, vm) }
                        SearchTab.ALBUMS -> {
                            if (c.albums.isEmpty()) item(key = "no-albums") { EmptyState("Альбомов нет", "Источник не вернул альбомы по этому запросу.") }
                            items(c.albums, key = { "al:${it.id}" }) { a -> AlbumRow(a, onClick = { vm.openAlbum(a) }) }
                        }
                        SearchTab.ARTISTS -> {
                            if (c.artists.isEmpty()) item(key = "no-artists") { EmptyState("Артистов нет", "Источник не вернул артистов по этому запросу.") }
                            items(c.artists, key = { "ar:${it.id}" }) { a -> ArtistRow(a, onClick = { vm.openArtist(a) }) }
                        }
                    }
                }
            }
        }
    }

    if (showSources) SourcePickerSheet(selected = sources, onChange = vm::setSources, onDismiss = { showSources = false })
}

@Composable
private fun RecentRow(text: String, onPick: () -> Unit, onDelete: () -> Unit) {
    val j = J()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onPick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.History, null, tint = j.muted, modifier = Modifier.padding(start = 4.dp).size(26.dp))
        Spacer(Modifier.width(16.dp))
        CText(text, size = 19.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = onDelete) { Icon(Icons.Rounded.Close, "Удалить из истории запросов", tint = j.muted) }
    }
}
