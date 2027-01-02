package com.jarvis.app.ui.catalog

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.app.music.LibrarySync
import com.jarvis.app.music.MultiSourceMusicRepository
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.player.JarvisAudioPlayer
import com.jarvis.app.player.OfflineDownloads
import com.jarvis.app.player.OfflineState
import com.jarvis.app.ui.dotify.TrackArtworkCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jarvis.app.player.AudioCache

/** Окно очереди: ExoPlayer грузит весь плейлист в главном потоке, поэтому библиотеку на 3000 треков целиком не отдаём. */
internal object CatalogPlayback {
    const val WINDOW = 100

    fun window(list: List<MusicTrack>, trackId: String): Pair<List<MusicTrack>, Int> {
        val i = list.indexOfFirst { it.id == trackId }
        if (i < 0) return list.take(1) to 0
        val from = (i - WINDOW / 4).coerceAtLeast(0)
        val to = (from + WINDOW).coerceAtMost(list.size)
        return list.subList(from, to) to (i - from)
    }
}

/**
 * Общая часть экранов поиска, библиотеки и истории: воспроизведение, очередь, библиотека, офлайн-загрузки.
 * Все записи в Room идут на Dispatchers.IO; состояние «в библиотеке» обновляется оптимистично,
 * поэтому сердечко/меню реагируют мгновенно, не дожидаясь Room.
 *
 * Единая библиотека: при создании любой из ViewModel запускается [LibrarySync.start] — лайки и история из старого
 * хранилища профиля переносятся в Room (один раз, в фоне), а дальше лайк/дизлайк и история в любом месте приложения
 * отражаются в обоих хранилищах сразу (см. LibrarySync и MultiSourceMusicRepository.addToLibrary и др.).
 */
abstract class CatalogBaseViewModel(app: Application) : AndroidViewModel(app), TrackActions {

    protected val repo: MultiSourceMusicRepository = MultiSourceMusicRepository.get(app)

    private val dbLibraryIds: StateFlow<Set<String>> = repo.library
        .map { list -> HashSet<String>(list.size * 2).also { s -> list.forEach { s.add(it.id) } } as Set<String> }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** id -> желаемое состояние, пока Room ещё не догнал. */
    private val optimistic = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    val libraryIds: StateFlow<Set<String>> = combine(dbLibraryIds, optimistic) { db, opt ->
        if (opt.isEmpty()) db else HashSet(db).also { s -> opt.forEach { (id, want) -> if (want) s.add(id) else s.remove(id) } }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    init {
        LibrarySync.start(app)
        // как только Room совпал с ожиданием — оптимистичную запись снимаем
        viewModelScope.launch(Dispatchers.Default) {
            dbLibraryIds.collect { ids -> optimistic.update { m -> m.filter { (id, want) -> (id in ids) != want } } }
        }
    }

    /** Треки, среди которых играет нажатый (результаты поиска, библиотека или история). */
    protected abstract fun queueContext(track: MusicTrack): List<MusicTrack>

    protected fun rememberArt(list: List<MusicTrack>) {
        for (t in list) TrackArtworkCache.registerCover(t.artist, t.title, t.coverUrl)
    }

    override fun play(track: MusicTrack) {
        viewModelScope.launch(Dispatchers.Default) {
            val (win, start) = CatalogPlayback.window(queueContext(track), track.id)
            rememberArt(win)
            repo.remember(win) // метаданные и обложки в Room заранее: история и библиотека откроются без сети
            JarvisAudioPlayer.playQueue(win.map { it.toJarvisTrack() }, start, getApplication<Application>())
        }
    }

    override fun enqueue(track: MusicTrack) {
        rememberArt(listOf(track))
        repo.remember(listOf(track))
        JarvisAudioPlayer.enqueue(track.toJarvisTrack(), playNext = false, ctx = getApplication<Application>())
        toast("Добавлено в очередь")
    }

    override fun playNext(track: MusicTrack) {
        rememberArt(listOf(track))
        repo.remember(listOf(track))
        JarvisAudioPlayer.enqueue(track.toJarvisTrack(), playNext = true, ctx = getApplication<Application>())
        toast("Сыграет следующим")
    }

    override fun toggleLibrary(track: MusicTrack, currentlyInLibrary: Boolean) {
        val want = !currentlyInLibrary
        optimistic.update { it + (track.id to want) }
        viewModelScope.launch {
            try {
                if (want) repo.addToLibrary(track) else repo.removeFromLibrary(track.id)
                onLibraryChanged(track, want)
            } catch (e: Exception) {
                optimistic.update { it - track.id }
                toast("Не удалось сохранить")
            }
        }
    }

    protected open fun onLibraryChanged(track: MusicTrack, inLibrary: Boolean) {}

    /** Скачать / отменить / удалить офлайн-копию. Тариф уже проверен в UI (requestDownload). */
    override fun toggleDownload(track: MusicTrack, state: OfflineState) {
        val app = getApplication<Application>()
        when (state) {
            is OfflineState.None -> {
                rememberArt(listOf(track))
                repo.remember(listOf(track))
                OfflineDownloads.download(app, track)
                toast("Скачиваю: ${track.title}")
            }
            is OfflineState.Downloading -> OfflineDownloads.cancel(track)
            is OfflineState.Done -> OfflineDownloads.remove(app, track)
        }
    }

    protected fun toast(msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(getApplication<Application>(), msg, Toast.LENGTH_SHORT).show() }
    }
}

// ───────────────────────── библиотека ─────────────────────────

enum class LibrarySection { LIKED, OFFLINE }

class LibraryViewModel(app: Application) : CatalogBaseViewModel(app) {

    var filter by mutableStateOf("")

    /** Скрываем удалённые сразу; запись снимается, когда Room перестал отдавать этот трек. */
    private val hidden = MutableStateFlow<Set<String>>(emptySet())

    @OptIn(FlowPreview::class)
    private val filterFlow = snapshotFlow { filter }.debounce { if (it.isBlank()) 0L else 260L }.map { it.trim().lowercase() }.distinctUntilChanged()

    /** null — первая загрузка (рисуем скелет, а не «пусто»). */
    val tracks: StateFlow<List<MusicTrack>?> = combine(
        repo.library.onEach { rememberArt(it) }, filterFlow, hidden, LibrarySync.ready
    ) { all, q, hide, ready ->
        // пока идёт перенос из старого хранилища, пустой список — это «ещё грузим», а не «Библиотека пуста»
        if (!ready && all.isEmpty()) null
        else all.filter { t ->
            t.id !in hide && (q.isEmpty() || t.title.lowercase().contains(q) || t.artist.lowercase().contains(q))
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch(Dispatchers.Default) {
            repo.library.collect { all ->
                val ids = all.mapTo(HashSet()) { it.id }
                hidden.update { it intersect ids }
            }
        }
    }

    /** Все лайки без учёта фильтра: для визитки. */
    private val liked: StateFlow<List<MusicTrack>> = combine(repo.library, hidden) { all, hide -> all.filter { it.id !in hide } }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> =
        distinctUntilChanged().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    val likedCount = liked.map { it.size }.state(0)
    val likedTotalDurationMs = liked.map { l -> l.sumOf { it.durationMs } }.state(0L)
    val likedCovers = liked.map { l -> l.asSequence().mapNotNull { t -> t.coverUrl?.takeIf { it.isNotBlank() } }.take(4).toList() }
        .state(emptyList())
    val recentLiked = liked.map { it.take(6) }.state(emptyList())

    private val allOffline: StateFlow<List<MusicTrack>> = repo.downloadedIds
        .map { repo.downloadedTracks() }
        .onEach { rememberArt(it) }
        .state(emptyList())

    val offlineTracks: StateFlow<List<MusicTrack>> = combine(allOffline, filterFlow) { all, q ->
        all.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
    }.state(emptyList())

    val downloadedCount = repo.downloadedIds.map { it.size }.state(0)
    val offlineTotalDurationMs = allOffline.map { l -> l.sumOf { it.durationMs } }.state(0L)
    val offlineBytes = repo.downloadedIds.map {
        withContext(Dispatchers.IO) {
            AudioCache.offline(getApplication<Application>())
            AudioCache.offlineUsedBytes()
        }
    }.state(0L)

    /** Открытый подэкран; от него зависит очередь при тапе по треку. */
    var section by mutableStateOf<LibrarySection?>(null)
        private set

    fun open(s: LibrarySection?) {
        filter = ""
        section = s
    }

    override fun queueContext(track: MusicTrack): List<MusicTrack> =
        if (section == LibrarySection.OFFLINE) offlineTracks.value
        else tracks.value.orEmpty().takeIf { l -> l.any { it.id == track.id } } ?: liked.value

    override fun toggleLibrary(track: MusicTrack, currentlyInLibrary: Boolean) {
        if (currentlyInLibrary) hidden.update { it + track.id }
        super.toggleLibrary(track, currentlyInLibrary)
    }

    override fun onLibraryChanged(track: MusicTrack, inLibrary: Boolean) {
        if (inLibrary) hidden.update { it - track.id }
    }

    fun playAll(shuffle: Boolean) = playList(if (filter.isBlank()) liked.value else tracks.value.orEmpty(), shuffle)

    fun playOfflineAll(shuffle: Boolean) = playList(offlineTracks.value, shuffle)

    private fun playList(all: List<MusicTrack>, shuffle: Boolean) {
        if (all.isEmpty()) return
        viewModelScope.launch(Dispatchers.Default) {
            val list = if (shuffle) all.shuffled().take(CatalogPlayback.WINDOW) else all.take(CatalogPlayback.WINDOW)
            rememberArt(list)
            JarvisAudioPlayer.playQueue(list.map { it.toJarvisTrack() }, 0, getApplication<Application>())
        }
    }
}

// ───────────────────────── история ─────────────────────────

enum class HistoryMode(val label: String) { RECENT("Недавние"), TOP("Часто слушаю") }

class HistoryViewModel(app: Application) : CatalogBaseViewModel(app) {

    var mode by mutableStateOf(HistoryMode.RECENT)
        private set

    fun selectMode(m: HistoryMode) { mode = m }

    private val hidden = MutableStateFlow<Set<String>>(emptySet())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val source: Flow<List<MusicTrack>> = snapshotFlow { mode }.distinctUntilChanged().flatMapLatest { m ->
        when (m) {
            HistoryMode.RECENT -> repo.history(200)
            HistoryMode.TOP -> repo.mostPlayed(100)
        }
    }.onEach { rememberArt(it) }

    val tracks: StateFlow<List<MusicTrack>?> = combine(source, hidden, LibrarySync.ready) { all, hide, ready ->
        if (!ready && all.isEmpty()) null
        else if (hide.isEmpty()) all else all.filter { it.id !in hide }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch(Dispatchers.Default) {
            repo.history(200).collect { all ->
                val ids = all.mapTo(HashSet()) { it.id }
                hidden.update { it intersect ids }
            }
        }
    }

    override fun queueContext(track: MusicTrack): List<MusicTrack> = tracks.value.orEmpty()

    // «Убрать из истории» есть только в режиме «Недавние»: в «Часто» список строится по счётчику, а не по дате
    override val removeLabel: String? get() = if (mode == HistoryMode.RECENT) "Убрать из истории" else null

    override fun remove(track: MusicTrack) {
        hidden.update { it + track.id }
        viewModelScope.launch {
            try { repo.removeFromHistory(track.id) } catch (e: Exception) {
                hidden.update { it - track.id }
                toast("Не удалось удалить")
            }
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            val ids = tracks.value.orEmpty().mapTo(HashSet()) { it.id }
            hidden.update { it + ids }
            try { repo.clearHistory() } catch (e: Exception) {
                hidden.update { it - ids }
                toast("Не удалось очистить")
            }
        }
    }
}
