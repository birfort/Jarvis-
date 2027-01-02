package com.jarvis.app.music

import android.content.Context
import android.util.LruCache
import com.jarvis.app.island.Entitlements
import com.jarvis.app.player.StreamResolver
import com.jarvis.app.ui.dotify.TrackArtworkCache
import com.jarvis.app.v101.JarvisTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Единый поисковый движок музыки + библиотека, история и кэш ссылок (Room).
 *
 * Поиск: от одного источника до всех сразу — сколько, решает тариф (FREE — 1, CORE — до 3, APEX — без лимита, см.
 * [MusicConfig.maxActiveFor]). Источники опрашиваются параллельно (coroutineScope + async), ленты объединяются по кругу
 * (A1, B1, C1, A2, B2...), полные дубликаты убираются, а у каждого трека остаётся его исходный [MusicTrack.source].
 * Сбой одного источника не рушит выдачу остальных: причина попадает в [SearchResultBundle.failures].
 *
 * Библиотека и история живут в Room и синхронизируются со старым хранилищем профиля (см. [LibrarySync]).
 *
 * Все обращения к Room выполняются на Dispatchers.IO, UI подписывается на Flow и не блокируется.
 */
class MultiSourceMusicRepository private constructor(context: Context) {

    private val app = context.applicationContext
    private val dao: MusicDao = MusicDb.get(app).music()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val config = MusicConfig(app)

    private val catalogs: Map<MusicSource, MusicCatalog> = listOf(
        youTubeCatalog(), soundCloudCatalog(), SpotifyCatalog(config), DeezerCatalog(), AppleCatalog(), YandexCatalog(config), VkCatalog(config), AudiusCatalog()
    ).associateBy { it.source }

    init {
        // перенос лайков и истории из старого хранилища в Room + двусторонняя синхронизация (идемпотентно)
        LibrarySync.start(app)
    }

    /** Выбранные источники, урезанные до лимита текущего тарифа: подписка истекла — лишние площадки перестают опрашиваться. */
    val activeSources: StateFlow<List<MusicSource>> = combine(config.activeSources, Entitlements.tierFlow, config.keysVersion) { list, tier, _ ->
        usable(list, tier)
    }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, usable(config.activeSources.value, Entitlements.tier))

    /** Без источников, чей ключ удалён; сохранённый выбор при этом не стирается. */
    private fun usable(list: List<MusicSource>, tier: com.jarvis.app.cloud.Tier) =
        MusicConfig.limited(list.filter(config::isAvailable), tier)

    fun setActiveSources(list: List<MusicSource>) = config.setActiveSources(list)

    /** После смены ключей: прежние выдачи (в т.ч. частичные) больше не актуальны. */
    fun clearSearchCache() = searchCache.evictAll()

    // ── поиск ──

    private class CachedBundle(val bundle: SearchResultBundle, val at: Long)

    /** Повторный запрос с теми же источниками в течение 5 минут отдаётся из памяти мгновенно. */
    private val searchCache = LruCache<String, CachedBundle>(24)

    /**
     * Поиск для вкладок «Всё / Треки / Альбомы / Артисты». [sources] по умолчанию — выбранные в настройках;
     * число площадок ограничено тарифом (у APEX лимита нет). [limit] — на тип сущности и на источник.
     */
    suspend fun search(
        query: String,
        sources: List<MusicSource> = activeSources.value,
        limit: Int = DEFAULT_LIMIT,
        /** Промежуточная выдача: вызывается по мере ответов источников. */
        onPartial: ((SearchResultBundle) -> Unit)? = null,
        /** false — служебный поиск («Волна»): не попадает в историю запросов. */
        record: Boolean = true
    ): SearchResultBundle {
        val q = query.trim()
        val srcs = usable(sources, Entitlements.tier)
        if (q.isEmpty()) return SearchResultBundle.empty(q, srcs)

        val cacheKey = q.lowercase() + "|" + srcs.joinToString(",") { it.name } + "|" + limit + "|" + MusicConfig.uncensoredNow
        searchCache.get(cacheKey)?.let { if (System.currentTimeMillis() - it.at < SEARCH_CACHE_TTL_MS) return it.bundle }

        if (record) scope.launch { runCatching { dao.recordQuery(q, System.currentTimeMillis()); dao.trimQueries(MAX_QUERIES) } }

        val done = HashMap<MusicSource, Result<CatalogResult>>()
        coroutineScope {
            val answers = Channel<Pair<MusicSource, Result<CatalogResult>>>(srcs.size)
            srcs.forEach { s -> launch { answers.send(s to safeSearch(s, q, limit)) } }
            repeat(srcs.size) {
                val (s, r) = answers.receive()
                done[s] = r
                if (done.size < srcs.size) onPartial?.invoke(merge(q, srcs, done))
            }
        }
        val bundle = merge(q, srcs, done)
        // обложки пришли вместе с метаданными: плеер не должен искать их заново в iTunes/Deezer
        for (t in bundle.tracks) TrackArtworkCache.registerCover(t.artist, t.title, t.coverUrl)
        val failures = bundle.failures

        // ошибочные ответы не кэшируем: следующая попытка должна идти в сеть
        if (failures.isEmpty()) searchCache.put(cacheKey, CachedBundle(bundle, System.currentTimeMillis()))
        return bundle
    }

    /** Тестовый поиск на 1 трек для кнопки «Проверить». null — работает, иначе текст ошибки. */
    suspend fun testSource(source: MusicSource): String? = withContext(Dispatchers.IO) {
        safeSearch(source, "test", 1).exceptionOrNull()?.let { it.message ?: "временно не работает" }
    }

    private fun merge(q: String, srcs: List<MusicSource>, done: Map<MusicSource, Result<CatalogResult>>): SearchResultBundle {
        val failures = LinkedHashMap<MusicSource, String>()
        val ok = ArrayList<CatalogResult>()
        for (s in srcs) {
            val r = done[s] ?: continue
            r.onSuccess { ok.add(it) }.onFailure { failures[s] = it.message ?: "временно не работает" }
        }
        val tracks = dedupeTracks(interleave(ok.map { it.tracks }))
        val albums = dedupeAlbums(interleave(ok.map { it.albums }))
        val artists = dedupeArtists(interleave(ok.map { it.artists }))
        return SearchResultBundle(q, srcs, pickTopHit(q, tracks, albums, artists), tracks, albums, artists, failures)
    }

    /**
     * Сетевые вызовы каталогов блокирующие, отменить их по таймауту нельзя: поэтому запрос идёт отдельной задачей,
     * а ждём мы её не дольше [SOURCE_TIMEOUT_MS]. Опоздавший ответ просто отбрасывается.
     */
    private suspend fun safeSearch(source: MusicSource, q: String, limit: Int): Result<CatalogResult> {
        val catalog = catalogs[source] ?: return Result.failure(java.io.IOException("не подключён"))
        val job = scope.async { runCatching { catalog.search(q, limit) } }
        return try {
            val r = withTimeoutOrNull(SOURCE_TIMEOUT_MS) { job.await() }
                ?: return Result.failure(java.io.IOException("не ответил вовремя"))
            r.fold({ Result.success(it) }, { Result.failure(java.io.IOException(friendly(it))) })
        } finally {
            job.cancel()
        }
    }

    private fun friendly(e: Throwable): String = when {
        e is SourceUnavailableException -> e.message?.substringAfter(": ") ?: "недоступен"
        e is HttpFailure && e.code == 429 -> "слишком много запросов, попробуйте позже"
        e is HttpFailure && (e.code == 401 || e.code == 403) -> "доступ временно закрыт"
        e is HttpFailure -> "ошибка сервера (${e.code})"
        e is java.net.UnknownHostException || e is java.net.ConnectException -> "нет связи"
        e is java.io.InterruptedIOException -> "не ответил вовремя"
        else -> "временно не работает"
    }

    // ── объединение и дубликаты ──

    private fun <T> interleave(lists: List<List<T>>): List<T> {
        if (lists.size == 1) return lists[0]
        val out = ArrayList<T>(lists.sumOf { it.size })
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) for (l in lists) if (i < l.size) out.add(l[i])
        return out
    }

    private fun norm(s: String) = StreamResolver.norm(s)

    /** Дубликат трека: тот же артист и название, длительность отличается не больше чем на 3 секунды (или неизвестна). */
    private fun dedupeTracks(list: List<MusicTrack>): List<MusicTrack> {
        val seen = HashMap<String, MutableList<Int>>()
        val out = ArrayList<MusicTrack>(list.size)
        for (t in list) {
            val key = dedupeKey(t.artist) + "|" + dedupeKey(t.title)
            val indexes = seen.getOrPut(key) { ArrayList() }
            val at = indexes.firstOrNull { i ->
                val d = out[i].durationMs
                d <= 0L || t.durationMs <= 0L || abs(d - t.durationMs) <= 3_000L
            }
            if (at == null) {
                indexes.add(out.size)
                out.add(t)
                continue
            }
            val old = out[at]
            val main = if (rankMain(t) > rankMain(old)) t else old
            val cover = listOf(old, t).filter { !it.coverUrl.isNullOrBlank() }
                .maxByOrNull { coverRank(it) }?.coverUrl
            val all = (listOf(old.source) + old.alsoIn + t.source).distinct()
            out[at] = main.copy(coverUrl = cover, alsoIn = all - main.source, isExplicit = old.isExplicit || t.isExplicit)
        }
        return out
    }

    /** Убирает только безвредные пометки; live / remix / clean / «часть 2» остаются и различают версии. */
    private fun dedupeKey(s: String): String = s.lowercase()
        .replace(HARMLESS_TAGS, " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    /** Чей трек оставить основным при склейке. */
    private fun rankMain(t: MusicTrack): Int {
        val own = if (t.source.hasOwnStreams) 2 else 0
        if (!MusicConfig.uncensoredNow) return own
        return (if (t.isExplicit) 4 else 0) + own + (if (t.source == MusicSource.SOUNDCLOUD) 1 else 0)
    }

    /** Квадратные обложки каталогов лучше превью видео. */
    private fun coverRank(t: MusicTrack): Int = when {
        t.coverUrl?.contains("mzstatic.com") == true || t.coverUrl?.contains("dzcdn.net") == true -> 3
        t.source == MusicSource.YOUTUBE -> 1
        else -> 2
    }

    private fun dedupeAlbums(list: List<MusicAlbum>): List<MusicAlbum> =
        list.distinctBy { norm(it.artist) + "|" + norm(it.title) }

    private fun dedupeArtists(list: List<MusicArtist>): List<MusicArtist> =
        list.distinctBy { norm(it.name) }

    /** Лучшее совпадение для вкладки «Всё»: артист, альбом или трек, который больше всего похож на запрос. */
    private fun pickTopHit(q: String, tracks: List<MusicTrack>, albums: List<MusicAlbum>, artists: List<MusicArtist>): TopHit? {
        val nq = norm(q)
        if (nq.isEmpty()) return null
        fun sim(text: String): Int {
            val n = norm(text)
            return when {
                n.isEmpty() -> 0
                n == nq -> 100
                n.startsWith(nq) -> 80
                n.contains(nq) || nq.contains(n) -> 65
                else -> {
                    val a = nq.split(' ').toSet()
                    val b = n.split(' ').toSet()
                    (50f * a.intersect(b).size / maxOf(a.size, b.size).coerceAtLeast(1)).toInt()
                }
            }
        }
        var best: TopHit? = null
        var bestScore = -1
        fun consider(hit: TopHit, score: Int) {
            if (score > bestScore) { best = hit; bestScore = score }
        }
        artists.firstOrNull()?.let { consider(TopHit.OfArtist(it), sim(it.name) + 3) }
        tracks.firstOrNull()?.let { consider(TopHit.OfTrack(it), maxOf(sim(it.title), sim("${it.artist} ${it.title}"))) }
        albums.firstOrNull()?.let { consider(TopHit.OfAlbum(it), sim(it.title) - 2) }
        return best
    }

    // ── история запросов ──

    fun recentQueries(limit: Int = 20): Flow<List<String>> =
        dao.recentQueriesFlow(limit).map { rows -> rows.map { it.text } }.distinctUntilChanged()

    suspend fun suggestions(prefix: String, limit: Int = 8): List<String> = withContext(Dispatchers.IO) {
        val p = prefix.trim()
        if (p.isEmpty()) return@withContext emptyList()
        val escaped = p.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        dao.suggestions("$escaped%", limit).map { it.text }
    }

    suspend fun deleteQuery(text: String) = withContext(Dispatchers.IO) { dao.deleteQuery(text); Unit }

    suspend fun clearQueries() = withContext(Dispatchers.IO) { dao.clearQueries(); Unit }

    // ── библиотека и история прослушиваний ──

    val library: Flow<List<MusicTrack>> = dao.libraryFlow().map { rows -> rows.map { it.toMusicTrack() } }

    fun history(limit: Int = 100): Flow<List<MusicTrack>> =
        dao.historyFlow(limit).map { rows -> rows.map { it.toMusicTrack() } }

    fun mostPlayed(limit: Int = 50): Flow<List<MusicTrack>> =
        dao.mostPlayedFlow(limit).map { rows -> rows.map { it.toMusicTrack() } }

    fun isInLibrary(trackId: String): Flow<Boolean> =
        dao.inLibraryFlow(trackId).map { it == true }.distinctUntilChanged()

    /** В библиотеку: Room + старое хранилище лайков (сердечко в плеере и острове загорается сразу). */
    suspend fun addToLibrary(track: MusicTrack) = withContext(Dispatchers.IO) {
        dao.addToLibrary(track.toEntity(), System.currentTimeMillis())
        LibrarySync.mirrorLike(app, track.artist, track.title, true)
    }

    /** Из библиотеки: снимаем и в Room (все копии трека с тем же «артист|название»), и в старом хранилище. */
    suspend fun removeFromLibrary(trackId: String) = withContext(Dispatchers.IO) {
        val row = dao.byId(trackId)
        dao.setInLibrary(trackId, false, 0L)
        if (row != null) {
            dao.setInLibraryByKey(row.likeKey.ifEmpty { likeKeyOf(row.artist, row.title) }, false, 0L)
            LibrarySync.mirrorLike(app, row.artist, row.title, false)
        }
        Unit
    }

    /** «Не нравится» (по умолчанию выключено): Room + старый флаг «dis». */
    suspend fun setDisliked(track: MusicTrack, disliked: Boolean) = withContext(Dispatchers.IO) {
        dao.dislikeByKey(track.artist, track.title, disliked)
        LibrarySync.mirrorDislike(app, track.artist, track.title, disliked)
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        dao.clearHistory()
        LibrarySync.mirrorHistoryCleared(app)
        Unit
    }

    suspend fun removeFromHistory(trackId: String) = withContext(Dispatchers.IO) {
        val row = dao.byId(trackId)
        dao.removeFromHistory(trackId)
        if (row != null) {
            dao.removeFromHistoryByKey(row.likeKey.ifEmpty { likeKeyOf(row.artist, row.title) })
            LibrarySync.mirrorHistoryRemoved(app, row.title, row.artist)
        }
        Unit
    }

    // ── офлайн ──

    /** id треков, целиком скачанных в офлайн-кэш. */
    val downloadedIds: Flow<Set<String>> = dao.downloadedIdsFlow().map { it.toHashSet() as Set<String> }.distinctUntilChanged()

    /** Отметка в Room: трек полностью лежит в офлайн-кэше (at > 0) или загрузка снята (at = 0). */
    suspend fun markDownloaded(track: MusicTrack, at: Long) = withContext(Dispatchers.IO) {
        dao.upsertMeta(track.toEntity())
        dao.setDownloaded(track.id, at)
        Unit
    }

    /** Все скачанные треки (для сверки с диском). */
    suspend fun downloadedTracks(): List<MusicTrack> = withContext(Dispatchers.IO) { dao.downloadedNow().map { it.toMusicTrack() } }

    /** Трек из строки Room по id (для UI и менеджера загрузок). */
    suspend fun trackById(id: String): MusicTrack? = withContext(Dispatchers.IO) { dao.byId(id)?.toMusicTrack() }

    /** Сохраняет метаданные выдачи (обложки, длительность) заранее, чтобы библиотека и история открывались без сети. */
    fun remember(tracks: List<MusicTrack>) {
        scope.launch { runCatching { dao.upsertMeta(tracks.map { it.toEntity() }) } }
    }

    // ── воспроизведение ──

    /**
     * Реальный старт воспроизведения: один атомарный `playCount = playCount + 1` в SQLite.
     * Вызывает только плеер (JarvisAudioPlayer) на переходе в isPlaying для нового элемента очереди; экраны и Compose
     * этот метод не вызывают, поэтому пересборка UI и повторное открытие экрана счётчик не накручивают.
     * Возвращает новый счётчик прослушиваний.
     */
    suspend fun recordPlayStart(track: JarvisTrack): Int = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val count = dao.registerPlayStart(entityOf(track), now)
        // старая шторка «Библиотека и история» читает TrackHistory: зеркалим прослушивание и туда
        LibrarySync.mirrorHistoryPlay(app, track.title, track.artist, now)
        count
    }

    /** Без ожидания результата: для вызова из главного потока плеера. */
    fun recordPlayStartAsync(track: JarvisTrack) {
        scope.launch { runCatching { recordPlayStart(track) } }
    }

    private fun entityOf(t: JarvisTrack): TrackEntity {
        val parsed = t.streamUri?.let(::parseTrackUri)
        // трек без площадки (по запросу агента, из старой шторки): LOCAL с тем же id, что у старых лайков и истории
        if (parsed == null) return localEntity(t.artist, t.title).copy(durationMs = t.durationMs)
        return TrackEntity(
            id = t.id,
            source = parsed.first,
            externalId = parsed.second,
            title = t.title,
            artist = t.artist,
            durationMs = if (parsed.third > 0L) parsed.third else t.durationMs,
            likeKey = likeKeyOf(t.artist, t.title)
        )
    }

    /** Чистка в фоне: протухшие ссылки и строки, которые не нужны ни библиотеке, ни истории. Раз в запуск. */
    fun housekeeping() {
        scope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                dao.dropExpiredLinks(now)
                dao.purgeUnused(now)
            }
            // отметка «скачан» без файла на диске (кэш почистили) не должна врать
            runCatching { com.jarvis.app.player.OfflineDownloads.verify(app) }
        }
    }

    companion object {
        const val DEFAULT_LIMIT = 20
        private val HARMLESS_TAGS = Regex("[(\\[]\\s*(explicit|uncensored|без цензуры|official[^)\\]]*|feat\\.?[^)\\]]*|ft\\.[^)\\]]*)[)\\]]")
        private const val SOURCE_TIMEOUT_MS = 7_000L
        private const val SEARCH_CACHE_TTL_MS = 5 * 60_000L
        private const val MAX_QUERIES = 100

        @Volatile
        private var inst: MultiSourceMusicRepository? = null

        fun get(context: Context): MultiSourceMusicRepository =
            inst ?: synchronized(this) {
                inst ?: MultiSourceMusicRepository(context).also {
                    inst = it
                    MusicStreamResolver.init(context)
                    it.housekeeping()
                }
            }
    }
}
