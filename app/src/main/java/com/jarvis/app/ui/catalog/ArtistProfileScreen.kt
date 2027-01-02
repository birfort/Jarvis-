package com.jarvis.app.ui.catalog

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.app.music.ArtistProfile
import com.jarvis.app.music.ArtistRepository
import com.jarvis.app.music.MusicAlbum
import com.jarvis.app.music.MusicArtist
import com.jarvis.app.music.MusicDb
import com.jarvis.app.music.MusicSource
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.ui.dotify.TasteStatsTracker
import com.jarvis.app.ui.dotify.TasteWeight
import com.jarvis.app.ui.theme.J
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Стек открытых профилей: «Назад» возвращает к предыдущему артисту. */
object ArtistNav {
    val stack = MutableStateFlow<List<MusicArtist>>(emptyList())

    fun open(artist: MusicArtist) {
        if (artist.name.isNotBlank() && stack.value.lastOrNull()?.name != artist.name) stack.update { it + artist }
    }

    /** По строке исполнителя из трека. */
    fun open(credit: String) {
        val name = ArtistRepository.primaryName(credit)
        open(MusicArtist(MusicSource.LOCAL, name, name))
    }

    fun back() = stack.update { it.dropLast(1) }
    fun closeAll() { stack.value = emptyList() }
}

class ArtistViewModel(app: Application) : CatalogBaseViewModel(app) {
    /** Очередь, из которой играет нажатый трек. */
    var queue: List<MusicTrack> = emptyList()

    override fun queueContext(track: MusicTrack): List<MusicTrack> =
        queue.takeIf { q -> q.any { it.id == track.id } } ?: listOf(track)

    fun playAll(tracks: List<MusicTrack>, shuffle: Boolean) {
        if (tracks.isEmpty()) return
        queue = if (shuffle) tracks.shuffled() else tracks
        play(queue.first())
    }

    fun playAlbum(album: MusicAlbum) {
        viewModelScope.launch {
            val tracks = ArtistRepository.albumTracks(album)
            if (tracks.isEmpty()) toast("Не удалось открыть альбом") else playAll(tracks, false)
        }
    }
}

@Composable
fun ArtistProfileHost() {
    val stack by ArtistNav.stack.collectAsStateWithLifecycle()
    val artist = stack.lastOrNull() ?: return
    Dialog(
        onDismissRequest = ArtistNav::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        CatalogHost { key(artist.name) { ArtistPage(artist) } }
    }
}

@Composable
private fun ArtistPage(artist: MusicArtist, vm: ArtistViewModel = viewModel()) {
    val j = J()
    val ctx = LocalContext.current.applicationContext
    val libraryIds by vm.libraryIds.collectAsStateWithLifecycle()
    var data by remember { mutableStateOf(ArtistProfile(imageUrl = artist.imageUrl)) }
    var loading by remember { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    var allTracks by remember { mutableStateOf(false) }
    var plays by remember { mutableIntStateOf(0) }
    var weight by remember { mutableStateOf(TasteWeight.MEDIUM) }
    val listState = rememberLazyListState()

    LaunchedEffect(attempt) {
        loading = true
        data = ArtistRepository.load(artist.name, artist.imageUrl) { data = it }
        loading = false
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            weight = TasteStatsTracker.getWeight(ctx, artist.name)
            val tracked = TasteStatsTracker.getAllTimeArtists(ctx)
                .filterKeys { ArtistRepository.isBy(it, artist.name) }.values.sum()
            val room = runCatching {
                MusicDb.get(ctx).music().playedBetween(0L, Long.MAX_VALUE)
                    .filter { ArtistRepository.isBy(it.artist, artist.name) }.sumOf { it.playCount }
            }.getOrDefault(0)
            // это два счётчика одних и тех же прослушиваний: берём больший, не складываем
            plays = maxOf(tracked, room)
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0A0F12))) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item(key = "banner") {
                Box(Modifier.fillMaxWidth().height(320.dp)) {
                    val img = rememberCover(data.imageUrl, "", artist.name, 1000, false)
                    if (img != null) Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(Color.Transparent, j.accent.copy(alpha = 0.18f), Color(0xFF0A0F12)))
                        )
                    )
                    Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CText(artist.name, size = 34.sp, color = Color.White, weight = FontWeight.Black, maxLines = 2)
                        val sources = data.tracks.map { it.source.label }.distinct().joinToString(" · ")
                        if (sources.isNotEmpty()) CText(sources, size = 13.sp, color = Color.White.copy(alpha = 0.7f))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilterPill("▶ Слушать", true) { vm.playAll(data.tracks, false) }
                            FilterPill("Перемешать", false) { vm.playAll(data.tracks, true) }
                        }
                    }
                }
            }
            item(key = "stats") {
                Column(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(20.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CText("Моя статистика", size = 16.sp, weight = FontWeight.Bold)
                    CText("Прослушиваний: $plays", size = 14.sp, color = j.muted)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(TasteWeight.values().toList(), key = { it.name }, contentType = { "weight" }) { w ->
                            FilterPill(w.label, w == weight) {
                                weight = w
                                TasteStatsTracker.setWeight(ctx, listOf(artist.name), w)
                            }
                        }
                    }
                }
            }
            if (data.tracks.isNotEmpty()) {
                item(key = "h-tracks") {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        SectionTitle(
                            "Популярные треки",
                            action = if (!allTracks && data.tracks.size > 8) "Все" else null,
                            onAction = { allTracks = true }
                        )
                    }
                }
                items(if (allTracks) data.tracks else data.tracks.take(8), key = { "t:${it.id}" }, contentType = { "row" }) { t ->
                    val actions = remember(t.id) {
                        object : TrackActions by vm {
                            override fun play(track: MusicTrack) {
                                vm.queue = data.tracks
                                vm.play(track)
                            }
                        }
                    }
                    TrackRow(t, t.id in libraryIds, actions, Modifier.padding(horizontal = 16.dp))
                }
            }
            if (data.albums.isNotEmpty()) {
                item(key = "h-albums") { Box(Modifier.padding(horizontal = 16.dp)) { SectionTitle("Альбомы и релизы") } }
                items(data.albums.take(12), key = { "al:${it.id}" }, contentType = { "row" }) { a ->
                    AlbumRow(a, onClick = { vm.playAlbum(a) }, modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
            if (data.similar.isNotEmpty()) {
                item(key = "h-similar") { Box(Modifier.padding(horizontal = 16.dp)) { SectionTitle("Похожие") } }
                item(key = "similar") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(data.similar, key = { it.id }, contentType = { "row" }) { a -> ArtistCircleCard(a) { ArtistNav.open(a) } }
                    }
                }
            }
            if (loading) item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = j.accent)
                }
            } else if (data.tracks.isEmpty()) item(key = "error") {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState("Треки не загрузились", "Проверь интернет и попробуй ещё раз.")
                    FilterPill("Повторить", true) { attempt++ }
                }
            }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            FilterPill("← Назад", false, ArtistNav::back)
            FilterPill("✕", false, ArtistNav::closeAll)
        }
    }
}
