package com.jarvis.app.ui.catalog

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.viewModelScope
import com.jarvis.app.music.MusicAlbum
import com.jarvis.app.music.MusicArtist
import com.jarvis.app.music.MusicSource
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.music.SearchResultBundle
import com.jarvis.app.music.TopHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SearchTab(val label: String) { ALL("Всё"), TRACKS("Треки"), ALBUMS("Альбомы"), ARTISTS("Артисты") }

/** Всё, что экран рисует из выдачи. Срезы считаются заранее (вне композиции). */
@Immutable
data class SearchContent(
    val query: String,
    val topHit: TopHit?,
    val tracks: List<MusicTrack>,
    val previewTracks: List<MusicTrack>,
    val albums: List<MusicAlbum>,
    val artists: List<MusicArtist>,
    val previewArtists: List<MusicArtist>,
    val failures: List<String>
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()
}

@Immutable
data class SearchUiState(
    val tab: SearchTab = SearchTab.ALL,
    /** Идёт запрос; прошлая выдача остаётся на экране, чтобы список не мигал. */
    val loading: Boolean = false,
    val content: SearchContent? = null
) {
    val isIdle: Boolean get() = content == null && !loading
}

class MusicSearchViewModel(app: Application) : CatalogBaseViewModel(app) {

    /** Текст поля живёт в Compose-состоянии: ввод никогда не ждёт корутины. */
    var query by mutableStateOf("")
        private set

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state

    val sources: StateFlow<List<MusicSource>> = repo.activeSources

    val recent: StateFlow<List<String>> = repo.recentQueries(30)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val submits = MutableSharedFlow<String>(extraBufferCapacity = 1)

    @OptIn(FlowPreview::class)
    private val typed = snapshotFlow { query }.debounce { if (it.isBlank()) 0L else 280L }

    init {
        viewModelScope.launch {
            combine(merge(typed, submits).map { it.trim() }, repo.activeSources) { q, s -> q to s }
                .collectLatest { (q, s) -> runSearch(q, s) }
        }
    }

    private suspend fun runSearch(q: String, srcs: List<MusicSource>) {
        if (q.isEmpty()) {
            _state.update { it.copy(loading = false, content = null) }
            return
        }
        _state.update { it.copy(loading = true) }
        try {
            // репозиторий склеивает и дедуплицирует выдачу в вызывающем контексте, поэтому уводим всё с главного потока
            val content = withContext(Dispatchers.Default) {
                val b = repo.search(q, srcs, onPartial = { part ->
                    if (!part.isEmpty || part.failures.isNotEmpty()) _state.update { it.copy(content = toContent(part)) }
                })
                rememberArt(b.tracks)
                repo.remember(b.tracks.take(40))
                toContent(b)
            }
            _state.update { it.copy(loading = false, content = content) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false) }
            toast("Поиск не удался: ${e.message ?: "ошибка сети"}")
        }
    }

    private fun toContent(b: SearchResultBundle): SearchContent {
        val tracks = b.tracks.distinctBy { it.id }
        return SearchContent(
            query = b.query,
            topHit = b.topHit,
            tracks = tracks,
            previewTracks = tracks.take(PREVIEW_TRACKS),
            albums = b.albums,
            artists = b.artists,
            previewArtists = b.artists.take(12),
            failures = b.failures.map { (s, msg) -> "${s.shortLabel()}: $msg" }
        )
    }

    /** Кнопка «Повторить»: выдачи с ошибками не кэшируются, поэтому запрос снова идёт в сеть. */
    fun retry() = submit()

    // ── ввод ──

    fun onQueryChange(text: String) { query = text }

    fun clearQuery() { query = "" }

    /** Кнопка «Поиск» на клавиатуре: без ожидания debounce. */
    fun submit() { submits.tryEmit(query) }

    fun selectTab(tab: SearchTab) = _state.update { it.copy(tab = tab) }

    // ── недавние запросы ──

    fun pickRecent(text: String) {
        query = text
        submit()
    }

    fun deleteRecent(text: String) { viewModelScope.launch { repo.deleteQuery(text) } }

    fun clearRecent() { viewModelScope.launch { repo.clearQueries() } }

    // ── выбор источников ──

    fun setSources(list: List<MusicSource>) = repo.setActiveSources(list)

    // ── переходы из карточек ──

    fun openArtist(a: MusicArtist) = ArtistNav.open(a)

    /** Альбом без отдельной страницы: ищем его треки. */

    fun openAlbum(a: MusicAlbum) = searchFor("${a.artist} ${a.title}", SearchTab.TRACKS)

    fun openHit(hit: TopHit) {
        when (hit) {
            is TopHit.OfTrack -> play(hit.track)
            is TopHit.OfAlbum -> openAlbum(hit.album)
            is TopHit.OfArtist -> openArtist(hit.artist)
        }
    }

    private fun searchFor(text: String, tab: SearchTab) {
        selectTab(tab)
        query = text
        submit()
    }

    override fun queueContext(track: MusicTrack): List<MusicTrack> = _state.value.content?.tracks.orEmpty()

    companion object {
        const val PREVIEW_TRACKS = 5
    }
}
