package com.jarvis.app.ui.catalog

import com.jarvis.app.ui.edgeFade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.app.island.Entitlements
import com.jarvis.app.island.Feature
import com.jarvis.app.music.MusicSource
import com.jarvis.app.ui.TierGate
import com.jarvis.app.ui.theme.J

/**
 * Экран поиска: строка + капсула источников, «Недавнее» до ввода, чипсы и выдача (Всё / Треки / Альбомы / Артисты).
 *
 * Что важно для ввода и фокуса:
 *  - текст запроса живёт во ViewModel (vm.query), поэтому переключение Поиск / Библиотека / История его не сбрасывает;
 *  - поле читает vm.query только внутри [SearchHeader]: от каждой буквы перерисовывается шапка, а не весь экран;
 *  - клавиатуру прячет только настоящая прокрутка пальцем. Раньше её прятал любой скролл, в том числе программный
 *    scrollToItem(0) при приходе новой выдачи, и фокус терялся прямо во время набора;
 *  - «X» очищает запрос и оставляет фокус в поле; Search на клавиатуре прячет её, снимает фокус и запускает поиск.
 *
 * Тарифы: поиск по одной площадке доступен всем. Выбор второй площадки — Feature.MULTI_SEARCH (CORE+); без тарифа вместо
 * молчаливого отказа открывается плашка CORE / APEX (TierGate).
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
    val searchFocus = remember { FocusRequester() }

    // Узкие «срезы» состояния: читаются только в своих маленьких composable, а не во всём экране.
    val tabState = remember { derivedStateOf { state.tab } }
    val loadingState = remember { derivedStateOf { state.loading } }

    // Новая выдача или другая вкладка — к началу списка. Но не при первом показе экрана: иначе, вернувшись из
    // «Библиотеки», пользователь каждый раз оказывался бы наверху вместо сохранённой позиции.
    val resultKey = state.content?.query to state.tab
    var shownKey by remember { mutableStateOf(resultKey) }
    LaunchedEffect(resultKey) {
        if (resultKey != shownKey) {
            shownKey = resultKey
            listState.scrollToItem(0)
        }
    }
    // Клавиатуру прячет только перетаскивание списка пальцем (а не программная прокрутка выше).
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) {
                keyboard?.hide()
                focus.clearFocus()
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        SearchHeader(
            vm = vm,
            sources = sources,
            focusRequester = searchFocus,
            onOpenSources = { keyboard?.hide(); showSources = true }
        )
        SearchTabsRow(tabState, onSelect = vm::selectTab)
        SearchProgress(loadingState, j.accent)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomPad)
        ) {
            val c = state.content
            when {
                // ── до ввода запроса: «Недавнее» ──
                c == null && !state.loading -> {
                    item(key = "wave") { com.jarvis.app.ui.WaveCard(Modifier.padding(top = 8.dp)) }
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
                        items(recent, key = { "r:$it" }, contentType = { "recent" }) { text -> RecentRow(text, onPick = { vm.pickRecent(text) }, onDelete = { vm.deleteRecent(text) }) }
                    }
                }

                c == null -> item(key = "first-loading") { SearchSkeleton() }

                else -> {
                    if (c.failures.isNotEmpty()) {
                        item(key = "failures") {
                            SourceStatusRow(c.failures, onRetry = vm::retry)
                        }
                    }
                    if (c.isEmpty && state.loading) {
                        item(key = "still-loading") { SearchSkeleton() }
                    } else if (c.isEmpty) {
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
                                items(c.previewTracks, key = { "t:${it.id}" }, contentType = { "track_row" }) { t -> TrackRow(t, t.id in libraryIds, vm) }
                            }
                            if (c.albums.isNotEmpty()) {
                                item(key = "h-albums") {
                                    SectionTitle("Альбомы", action = "Все", onAction = { vm.selectTab(SearchTab.ALBUMS) })
                                }
                                item(key = "row-albums") {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                                        items(c.albums.take(8), key = { "ac:${it.id}" }, contentType = { "album_card" }) { a ->
                                            Column(Modifier.width(120.dp).clip(RoundedCornerShape(14.dp)).clickable { vm.openAlbum(a) }) {
                                                CoverBox(a.coverUrl, a.artist, a.title, 120.dp, CoverShape12)
                                                CText(a.title, size = 14.sp)
                                                CText(a.artist, size = 12.sp, color = j.muted)
                                            }
                                        }
                                    }
                                }
                            }
                            if (c.previewArtists.isNotEmpty()) {
                                item(key = "h-artists") {
                                    SectionTitle("Артисты", action = if (c.artists.size > c.previewArtists.size) "Все" else null, onAction = { vm.selectTab(SearchTab.ARTISTS) })
                                }
                                item(key = "row-artists") {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                                        items(c.previewArtists, key = { "a:${it.id}" }, contentType = { "artist_card" }) { a -> ArtistCircleCard(a, onClick = { vm.openArtist(a) }) }
                                    }
                                }
                            }
                        }
                        SearchTab.TRACKS -> items(c.tracks, key = { "t:${it.id}" }, contentType = { "track_row" }) { t -> TrackRow(t, t.id in libraryIds, vm) }
                        SearchTab.ALBUMS -> {
                            if (c.albums.isEmpty()) item(key = "no-albums") { EmptyState("Альбомов нет", "Источник не вернул альбомы по этому запросу.") }
                            items(c.albums, key = { "al:${it.id}" }, contentType = { "album_row" }) { a -> AlbumRow(a, onClick = { vm.openAlbum(a) }) }
                        }
                        SearchTab.ARTISTS -> {
                            if (c.artists.isEmpty()) item(key = "no-artists") { EmptyState("Артистов нет", "Источник не вернул артистов по этому запросу.") }
                            items(c.artists, key = { "ar:${it.id}" }, contentType = { "artist_row" }) { a -> ArtistRow(a, onClick = { vm.openArtist(a) }) }
                        }
                    }
                }
            }
        }
    }

    if (showSources) {
        SourcePickerSheet(
            selected = sources,
            onChange = { next ->
                // Одна площадка — всем. Две и больше (мультипоиск) — по тарифу.
                if (next.size <= 1 || Entitlements.has(Feature.MULTI_SEARCH)) {
                    vm.setSources(next)
                } else {
                    // закрываем шторку источников, чтобы плашка тарифов не легла поверх второй шторки
                    showSources = false
                    TierGate.check(Feature.MULTI_SEARCH)
                }
            },
            onDismiss = { showSources = false }
        )
    }
}

/** Строка поиска + капсула источников. Единственное место, где читается vm.query: от набора перерисовывается только оно. */
@Composable
private fun SearchHeader(
    vm: MusicSearchViewModel,
    sources: List<MusicSource>,
    focusRequester: FocusRequester,
    onOpenSources: () -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val tapSource = remember { MutableInteractionSource() }

    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassSearchField(
            value = vm.query,
            placeholder = "Поиск",
            onValueChange = vm::onQueryChange,
            // «X»: чистим запрос, но фокус остаётся в поле и клавиатура не закрывается
            onClear = {
                vm.clearQuery()
                focusRequester.requestFocus()
                keyboard?.show()
            },
            // Search/Done: прячем клавиатуру, снимаем фокус и сразу ищем, не дожидаясь debounce
            onSearch = {
                vm.submit()
                keyboard?.hide()
                focus.clearFocus()
            },
            // тап по иконке лупы и полям вокруг текста тоже открывает клавиатуру, а не только тап ровно по тексту
            modifier = Modifier
                .weight(1f)
                .clickable(interactionSource = tapSource, indication = null) {
                    focusRequester.requestFocus()
                    keyboard?.show()
                },
            focusModifier = Modifier.focusRequester(focusRequester)
        )
        Spacer(Modifier.width(10.dp))
        SourceCapsule(sources, onClick = onOpenSources)
    }
}

@Composable
private fun SearchTabsRow(tab: State<SearchTab>, onSelect: (SearchTab) -> Unit) {
    val tabs = remember { SearchTab.values().toList() }
    val current = tab.value
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().edgeFade(scroll).horizontalScroll(scroll).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        tabs.forEach { t -> FilterPill(t.label, current == t) { onSelect(t) } }
    }
}

@Composable
private fun SearchProgress(loading: State<Boolean>, accent: Color) {
    Box(Modifier.fillMaxWidth().height(3.dp)) {
        if (loading.value) LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Color.Transparent)
    }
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
