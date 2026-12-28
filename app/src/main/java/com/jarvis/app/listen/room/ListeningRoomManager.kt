package com.jarvis.app.listen.room

import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.content.Context
import android.os.SystemClock
import com.jarvis.app.cloud.Cloud
import com.jarvis.app.cloud.CloudBridge
import com.jarvis.app.cloud.roomMemberLimit
import com.jarvis.app.island.Entitlements
import com.jarvis.app.music.MusicDb
import com.jarvis.app.music.MusicSource
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.player.JarvisAudioPlayer
import com.jarvis.app.v101.JarvisTrack
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class RoomUi(
    val room: Room? = null,
    val role: RoomRole? = null,
    val members: List<Member> = emptyList(),
    val suggestions: List<Suggestion> = emptyList(),
    val queueMode: String = PlayerState.MODE_HOST,
    val canRestore: Boolean = false,
    /** Лимит участников по тарифу хоста, null — без лимита. */
    val limit: Int? = 3,
    /** Отправленные гостем предложения. */
    val sent: List<Suggestion> = emptyList(),
    val connected: Boolean = true,
    /** Трек из предложения гостя, который сейчас играет. */
    val shared: TrackRef? = null,
    /** Локальный звук гостя прерван (звонок, наушники). */
    val interrupted: Boolean = false,
    /** Коллекции гостей у хоста — остаются после «Врубить»/«Отклонить», чтобы их можно было сохранить. */
    val collections: List<Suggestion> = emptyList(),
    val error: String? = null
)

/** Все публичные методы вызываются с главного потока (плеер живёт на нём). */
object ListeningRoomManager {
    private const val MAX_COLLECTION = 200
    private const val STATE_EVERY_MS = 3_000L
    private const val HOST_LOST_MS = 60_000L
    private const val SEEK_COOLDOWN_MS = 4_000L

    private val repo by lazy { RoomSyncRepository(CloudBridge.manager().client) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: CoroutineScope? = null
    private var app: Context? = null
    private val player = JarvisAudioPlayer
    private val gate = Mutex()

    private val _ui = MutableStateFlow(RoomUi())
    val ui = _ui.asStateFlow()

    const val FULL_MESSAGE = "Комната заполнена (лимит хоста)"

    /** Живое новое предложение (для уведомления хоста). */
    var notifier: ((Suggestion) -> Unit)? = null
    var onSuggestionGone: ((Suggestion) -> Unit)? = null

    private var me: Member? = null
    private var conn: CoroutineScope? = null
    private var reconnectJob: Job? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var network: Network? = null
    private var disconnectedAt = 0L
    private var interruptedAt = 0L
    private var limitChecked = false

    private var offsetMs = 0L
    private var snapshot: QueueSnapshot<JarvisTrack>? = null
    private val foreign = mutableSetOf<String>()
    private val handled = mutableSetOf<String>()
    private var lastState: PlayerState? = null
    private var lastStateAt = 0L
    private var lastSeekAt = 0L

    /** Монотонные часы: перевод системного времени не ломает синхронизацию. */
    private fun local() = SystemClock.elapsedRealtime()
    private fun now() = local() + offsetMs

    suspend fun create(ctx: Context, name: String, displayName: String) =
        enter(ctx, displayName) { repo.createRoom(name, displayName, myLimit()) }

    suspend fun join(ctx: Context, code: String, displayName: String) =
        enter(ctx, displayName) { repo.joinRoom(code, displayName) }

    private fun myLimit(): Int? = roomMemberLimit(Entitlements.tier, Cloud.state.value.me?.publicId)

    fun clearError() { _ui.value = _ui.value.copy(error = null) }

    private fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            "room_full" in m -> FULL_MESSAGE
            "room_not_found" in m -> "Комната не найдена или уже закрыта"
            "no_session" in m -> "Войдите в аккаунт"
            else -> m.lineSequence().firstOrNull()?.take(160).orEmpty().ifBlank { "Не удалось подключиться" }
        }
    }

    private suspend fun enter(ctx: Context, display: String, open: suspend () -> Room): Result<Room> = gate.withLock {
        if (_ui.value.room != null) return Result.failure(IllegalStateException("Сначала выйди из комнаты"))
        try {
            app = ctx.applicationContext
            val rtt = measureOffset()
            val room = open()
            val role = if (room.hostId == repo.userId) RoomRole.HOST else RoomRole.GUEST
            val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            session = s
            snapshot = if (role == RoomRole.GUEST && player.hasStarted.value) {
                QueueSnapshot(player.queue.value, player.currentIndex.value, player.positionMs.value)
            } else null
            foreign.clear(); handled.clear(); lastState = null; lastStateAt = local(); lastSeekAt = 0L
            val host = role == RoomRole.HOST
            val limit = if (host) myLimit() else room.maxMembers
            val mine = Member(
                repo.userId, display, role.name.lowercase(), joinedAtMs = now(),
                pingMs = rtt, limit = if (host) limit ?: -1 else 0
            )
            me = mine
            limitChecked = host
            _ui.value = RoomUi(room = room, role = role, limit = limit)
            connectChannel(s, room)
            if (role == RoomRole.HOST) s.launch { hostLoop(room) }
            else {
                s.launch { guestLoop() }
                s.launch { player.interruption.collect { onInterruption(it) } }
            }
            watchNetwork()
            Result.success(room)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = friendly(e)
            reset(message)
            Result.failure(IllegalStateException(message, e))
        }
    }

    private fun members(list: List<Member>) {
        val unique = list.associateBy { it.userId }.values
            .sortedWith(compareBy<Member>({ it.role != "host" }, { it.joinedAtMs }, { it.userId }))
        val host = unique.firstOrNull { it.role == "host" }
        val limit = when {
            _ui.value.role == RoomRole.HOST -> _ui.value.limit
            host == null || host.limit == 0 -> _ui.value.limit
            host.limit < 0 -> null
            else -> host.limit
        }
        _ui.value = _ui.value.copy(members = unique, limit = limit)
        // мягкая проверка на клиенте, пока сервер не знает о лимите: только один раз, при входе
        if (limitChecked || host == null || host.limit == 0) return
        val position = unique.indexOfFirst { it.userId == me?.userId }
        if (position < 0) return
        limitChecked = true
        if (limit != null && position >= limit) {
            val id = _ui.value.room?.id ?: return
            scope.launch {
                runCatching { repo.leaveRoom(id) }
                finish(FULL_MESSAGE)
            }
        }
    }

    private suspend fun measureOffset(): Long {
        val samples = List(3) {
            val t0 = local()
            val server = repo.serverNowMs()
            Triple(t0, server, local())
        }
        offsetMs = RoomSync.bestOffset(samples)
        return samples.minOf { it.third - it.first }
    }

    /** Подписка на канал в своей дочерней области, чтобы переподключаться, не теряя комнату. */
    private suspend fun connectChannel(s: CoroutineScope, room: Room) {
        conn?.cancel()
        val c = CoroutineScope(SupervisorJob(s.coroutineContext[Job]) + Dispatchers.Main.immediate)
        conn = c
        val host = _ui.value.role == RoomRole.HOST
        repo.connect(
            c, room, me ?: return,
            onState = { if (!host) apply(it) },
            onClosed = { if (!host) scope.launch { finish("Хост закрыл комнату") } },
            onMembers = ::members,
            onSuggestion = { if (host) receive(it, live = true) },
            onSuggestionStatus = { id, status ->
                _ui.value = _ui.value.copy(sent = _ui.value.sent.map { if (it.id == id) it.copy(status = status) else it })
            },
            onConnected = {
                if (!it && _ui.value.connected) disconnectedAt = local()
                _ui.value = _ui.value.copy(connected = it)
            }
        )
        // то, что могли пропустить без связи
        val rows = repo.visibleSuggestions(room.id)
        if (host) rows.forEach { receive(it, live = false) }
        else _ui.value = _ui.value.copy(sent = rows.filter { it.senderId == me?.userId }.reversed())
        _ui.value = _ui.value.copy(connected = true)
    }

    /** Полное переподключение с пересчётом часов; повторяется, пока не получится. */
    fun reconnect() {
        val room = _ui.value.room ?: return
        val s = session ?: return
        if (reconnectJob?.isActive == true) return
        reconnectJob = s.launch {
            var attempt = 0
            while (isActive) {
                _ui.value = _ui.value.copy(connected = false)
                try {
                    val open = gate.withLock {
                        withTimeout(20_000) {
                            conn?.cancel()
                            repo.disconnect()
                            val rtt = measureOffset()
                            if (!repo.isRoomOpen(room.id)) return@withTimeout false
                            me = me?.copy(pingMs = rtt)
                            connectChannel(s, room)
                            true
                        }
                    }
                    if (!open) {
                        scope.launch { finish("Комната закрыта") }
                        return@launch
                    }
                    lastStateAt = local()
                    lastSeekAt = 0L
                    if (_ui.value.role == RoomRole.GUEST) lastState?.let { apply(it) }
                    return@launch
                } catch (e: Exception) {
                    // таймаут — повторяем; настоящую отмену (выход из комнаты) пробрасываем
                    ensureActive()
                    delay(RoomSync.backoffMs(attempt++))
                }
            }
        }
    }

    /** Кнопка «Догнать хоста». */
    fun catchUp() {
        player.clearInterruption()
        lastSeekAt = 0L
        lastState?.let { apply(it) }
        // живой канал не рвём без нужды
        if (!_ui.value.connected || local() - lastStateAt > STATE_EVERY_MS * 2) reconnect()
    }

    /** Приложение вернулось из фона. */
    fun onForeground() {
        val stale = _ui.value.role == RoomRole.GUEST && local() - lastStateAt > STATE_EVERY_MS * 2
        if (_ui.value.room != null && (!_ui.value.connected || stale)) reconnect()
    }

    private fun watchNetwork() {
        val cm = app?.getSystemService(ConnectivityManager::class.java) ?: return
        network = cm.activeNetwork
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                scope.launch {
                    if (n != network) {
                        network = n
                        reconnectJob?.cancel()
                        reconnect()
                    }
                }
            }

            override fun onLost(n: Network) {
                scope.launch {
                    if (n == network) {
                        network = null
                        _ui.value = _ui.value.copy(connected = false)
                    }
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback); netCallback = callback }
    }

    private fun onInterruption(state: JarvisAudioPlayer.Interruption) {
        val was = _ui.value.interrupted
        val now = state != JarvisAudioPlayer.Interruption.NONE
        if (now && !was) interruptedAt = local()
        _ui.value = _ui.value.copy(interrupted = now)
        // фокус вернулся: сразу на позицию хоста
        if (was && !now) {
            lastSeekAt = 0L
            lastState?.let { apply(it) }
        }
    }

    /** При окончательной потере фокуса Android не сообщает о возврате — проверяем сами (не дольше 2 минут). */
    private fun recoverLostFocus() {
        if (player.interruption.value != JarvisAudioPlayer.Interruption.LOST) return
        val elapsed = local() - interruptedAt
        if (elapsed !in 3_000L..120_000L) return
        val audio = app?.getSystemService(AudioManager::class.java) ?: return
        if (audio.mode == AudioManager.MODE_NORMAL && !audio.isMusicActive) player.clearInterruption()
    }

    /** Гость выходит, хост закрывает комнату. */
    suspend fun leave() {
        val room = _ui.value.room ?: return
        reconnectJob?.cancel()
        runCatching {
            if (_ui.value.role == RoomRole.HOST) repo.closeRoom(room.id) else repo.leaveRoom(room.id)
        }
        finish(null)
    }

    private suspend fun finish(message: String?) {
        reconnectJob?.cancel()
        finishLocked(message)
    }

    private suspend fun finishLocked(message: String?) = gate.withLock {
        if (_ui.value.room == null) return@withLock
        // гостю возвращаем его очередь на паузе
        if (_ui.value.role == RoomRole.GUEST) {
            player.pause()
            snapshot?.let { load(it, play = false) }
        }
        reset(message)
    }

    private suspend fun reset(message: String?) {
        session?.cancel(); session = null
        conn = null; reconnectJob = null
        netCallback?.let { c -> runCatching { app?.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(c) } }
        netCallback = null
        RoomPrefetch.cancel()
        repo.disconnect()
        snapshot = null; foreign.clear(); lastState = null
        _ui.value = RoomUi(error = message)
    }

    // ── хост ──

    private suspend fun hostLoop(room: Room) {
        var sent: PlayerState? = null
        var sentAt = 0L
        while (currentCoroutineContext().isActive) {
            // тариф мог измениться прямо во время комнаты (апгрейд расширяет её сразу)
            val limit = myLimit()
            if (limit != _ui.value.limit) {
                _ui.value = _ui.value.copy(limit = limit)
                me = me?.copy(limit = limit ?: -1)
                me?.let { runCatching { repo.updatePresence(it) } }
            }
            val s = hostState(room)
            val prev = sent
            val changed = s != null && (prev == null || prev.trackId != s.trackId || prev.isPlaying != s.isPlaying ||
                prev.queueMode != s.queueMode || prev.nextTrack != s.nextTrack || prev.fromGuest != s.fromGuest || RoomSync.seekTarget(prev, s.positionMs, now()) != null)
            val shared = s?.takeIf { it.fromGuest }?.let { TrackRef(it.sourceKey, it.title, it.artist, it.durationMs, it.coverUrl) }
            if (shared != _ui.value.shared) _ui.value = _ui.value.copy(shared = shared)
            if (!_ui.value.connected && local() - disconnectedAt > 8_000) reconnect()
            if (s != null && (changed || local() - sentAt >= STATE_EVERY_MS)) {
                runCatching { repo.sendState(s) }.onSuccess { sent = s; sentAt = local() }
            }
            delay(500)
        }
    }

    private fun hostState(room: Room): PlayerState? {
        if (!player.hasStarted.value) return null
        val t = player.currentTrack.value
        val anchor = player.playbackAnchor()
        return PlayerState(
            trackId = t.id, sourceKey = t.id, title = t.title, artist = t.artist,
            durationMs = player.durationMs.value.takeIf { it > 0 } ?: t.durationMs,
            coverUrl = t.artworkUrl,
            // при буферизации шлём паузу, чтобы гости не убегали вперёд
            isPlaying = anchor?.playing ?: player.isPlaying.value,
            positionMs = anchor?.posMs ?: player.positionMs.value,
            serverUpdatedAtMs = now(), hostId = room.hostId, queueMode = _ui.value.queueMode,
            nextTrack = player.queue.value.getOrNull(player.upNextIndex())?.takeIf { it.id != t.id }?.toRef(),
            fromGuest = t.id in foreign
        )
    }

    private fun receive(s: Suggestion, live: Boolean) {
        if (s.status != "pending" || !handled.add(s.id)) return
        _ui.value = _ui.value.copy(suggestions = _ui.value.suggestions + s)
        if (_ui.value.room?.autoAccept == true && s.type == "track") playNext(s)
        else if (live) notifier?.invoke(s)
    }

    fun setAutoAccept(on: Boolean) = hostAction { room ->
        repo.setAutoAccept(room.id, on)
        _ui.value = _ui.value.copy(room = _ui.value.room?.copy(autoAccept = on))
    }

    /** «Врубить сейчас». */
    fun playNow(s: Suggestion) {
        val tracks = accept(s) ?: return
        if (s.type == "collection") {
            player.playQueue(tracks, 0, app)
            _ui.value = _ui.value.copy(queueMode = PlayerState.MODE_GUEST)
        } else {
            player.playTrack(tracks.first(), app)
        }
    }

    /** «Поставить следующим». */
    fun playNext(s: Suggestion) {
        val tracks = accept(s) ?: return
        if (!player.hasStarted.value) {
            player.playQueue(tracks, 0, app)
        } else {
            val current = player.currentTrack.value.id
            tracks.filter { it.id != current }.asReversed().forEach {
                player.removeFromQueue(it.id)
                player.enqueue(it, playNext = true, ctx = app)
            }
        }
        if (s.type == "collection") _ui.value = _ui.value.copy(queueMode = PlayerState.MODE_GUEST)
    }

    fun reject(s: Suggestion) = hostAction {
        drop(s)
        repo.setSuggestionStatus(s.id, "rejected")
    }

    /** «Вернуть мою очередь» в один тап. */
    fun restoreMyQueue() {
        if (_ui.value.role != RoomRole.HOST) return
        val snap = snapshot ?: return
        if (player.currentTrack.value.id in foreign) load(snap, play = true)
        // свой трек уже играет: просто убираем чужие, без перезапуска
        else foreign.toList().forEach(player::removeFromQueue)
        foreign.clear(); snapshot = null
        _ui.value = _ui.value.copy(queueMode = PlayerState.MODE_HOST, canRestore = false)
    }

    private fun accept(s: Suggestion): List<JarvisTrack>? {
        if (_ui.value.role != RoomRole.HOST) return null
        // повторное нажатие из уведомления не должно добавлять трек дважды
        if (_ui.value.suggestions.none { it.id == s.id }) return null
        val refs = runCatching { repo.decodePayload(s).tracks.take(MAX_COLLECTION) }.getOrNull()
        if (refs.isNullOrEmpty()) return null
        val queue = player.queue.value
        if (player.hasStarted.value) {
            snapshot = HostQueue.capture(snapshot, queue, player.currentIndex.value, player.positionMs.value, { it.id }, foreign)
        }
        val tracks = refs.map { it.toJarvisTrack() }.distinctBy { it.id }
        val own = snapshot?.queue?.mapTo(HashSet()) { it.id }.orEmpty()
        foreign += tracks.map { it.id }.filter { it !in own }
        drop(s)
        _ui.value = _ui.value.copy(canRestore = snapshot != null)
        hostAction { repo.setSuggestionStatus(s.id, "accepted") }
        return tracks
    }

    private fun drop(s: Suggestion) {
        val kept = if (s.type == "collection") (_ui.value.collections + s).distinctBy { it.id } else _ui.value.collections
        _ui.value = _ui.value.copy(suggestions = _ui.value.suggestions.filter { it.id != s.id }, collections = kept)
        onSuggestionGone?.invoke(s)
    }

    private fun hostAction(block: suspend (Room) -> Unit) {
        val room = _ui.value.room ?: return
        if (_ui.value.role != RoomRole.HOST) return
        session?.launch {
            runCatching { block(room) }.onFailure { _ui.value = _ui.value.copy(error = it.message) }
        }
    }

    // ── гость ──

    suspend fun suggestTrack(t: JarvisTrack) = send("track", "", listOf(t.toRef()))

    suspend fun suggestLiked(): Result<Unit> = send("collection", "Лайки", withContext(Dispatchers.IO) {
        MusicDb.get(app!!).music().libraryNow().map { it.toMusicTrack().toJarvisTrack().toRef() }
    })

    suspend fun suggestPlaylist(playlistId: Long, name: String): Result<Unit> =
        send("collection", name, withContext(Dispatchers.IO) {
            MusicDb.get(app!!).playlists().tracks(playlistId).map {
                TrackRef("${it.source}:${it.externalId}", it.title, it.artist, it.durationMs, it.coverUrl)
            }
        })

    private suspend fun send(type: String, name: String, tracks: List<TrackRef>): Result<Unit> = runCatching {
        val room = _ui.value.room ?: error("Нет комнаты")
        require(tracks.isNotEmpty()) { "Список пуст" }
        val row = repo.suggest(room.id, type, SuggestionPayload(name, tracks.take(MAX_COLLECTION)))
        _ui.value = _ui.value.copy(sent = listOf(row) + _ui.value.sent)
    }

    private fun apply(s: PlayerState) {
        if (s.hostId != _ui.value.room?.hostId) return
        lastState = s
        lastStateAt = local()
        _ui.value = _ui.value.copy(
            queueMode = s.queueMode,
            shared = if (s.fromGuest) TrackRef(s.sourceKey, s.title, s.artist, s.durationMs, s.coverUrl) else null
        )
        // во время звонка ничего не запускаем: иначе плеер отберёт фокус обратно
        if (player.interruption.value != JarvisAudioPlayer.Interruption.NONE) return
        val current = player.currentTrack.value.id
        if (player.hasStarted.value && RoomSync.aheadOfHost(s, current, now())) return
        if (current != s.sourceKey || !player.hasStarted.value) {
            // если трек уже подготовлен в очереди — переходим без перезагрузки
            val ready = player.queue.value.firstOrNull { it.id == s.sourceKey }
            if (ready != null && player.hasStarted.value) player.playTrack(ready, app)
            else player.playQueue(listOf(TrackRef(s.sourceKey, s.title, s.artist, s.durationMs, s.coverUrl).toJarvisTrack()), 0, app)
            lastSeekAt = 0L
            if (!s.isPlaying) player.pause()
            prepareNext(s)
            return
        }
        prepareNext(s)
        if (!s.isPlaying) player.pause() else player.resume()
        sync(s)
    }

    /** Очередь гостя = «текущий + следующий»: плеер переходит сам, без паузы на поиск потока. */
    private fun prepareNext(s: PlayerState) {
        val next = s.nextTrack?.takeIf { it.sourceKey != s.sourceKey }
        val queue = player.queue.value
        queue.map { it.id }.filter { it != s.sourceKey && it != next?.sourceKey }.forEach(player::removeFromQueue)
        if (next == null) return
        val track = next.toJarvisTrack()
        val at = queue.indexOfFirst { it.id == track.id }
        if (at >= 0 && at < queue.indexOfFirst { it.id == s.sourceKey }) player.removeFromQueue(track.id)
        player.enqueue(track, playNext = true, ctx = app)
        app?.let { RoomPrefetch.prefetch(it, track) }
    }

    private fun sync(s: PlayerState) {
        // пока буферизуется, не перематываем: догоним, когда будет готов
        if (player.isBuffering.value || player.durationMs.value <= 0 || local() - lastSeekAt < SEEK_COOLDOWN_MS) return
        val position = player.playbackAnchor()?.posMs ?: return
        RoomSync.seekTarget(s, position, now())?.let {
            lastSeekAt = local()
            player.seekTo(it)
        }
    }

    private suspend fun guestLoop() {
        while (currentCoroutineContext().isActive) {
            delay(1_000)
            recoverLostFocus()
            val age = local() - lastStateAt
            val connected = _ui.value.connected
            if ((!connected && local() - disconnectedAt > 8_000) ||
                (connected && RoomSync.isStale(age, lastState?.isPlaying == true))
            ) reconnect()
            // «хост отключился» — только если сами на связи и видим комнату
            if (connected && age > HOST_LOST_MS && _ui.value.members.isNotEmpty() && _ui.value.members.none { it.role == "host" }) {
                scope.launch { finish("Хост отключился") }
                return
            }
            // догоняем после буферизации, не дожидаясь нового тика
            if (player.interruption.value == JarvisAudioPlayer.Interruption.NONE)
            lastState?.takeIf { it.isPlaying && player.currentTrack.value.id == it.sourceKey }?.let(::sync)
        }
    }

    // ── общее ──

    private fun load(snap: QueueSnapshot<JarvisTrack>, play: Boolean) {
        player.playQueue(snap.queue, snap.index, app)
        player.seekTo(snap.positionMs)
        if (!play) player.pause()
    }

    fun payload(s: Suggestion): SuggestionPayload? = runCatching { repo.decodePayload(s) }.getOrNull()

    val myUserId: String? get() = me?.userId

    private fun JarvisTrack.toRef() = TrackRef(id, title, artist, durationMs, artworkUrl)

    private fun TrackRef.toJarvisTrack(): JarvisTrack {
        val source = MusicSource.values().firstOrNull { it.name == sourceKey.substringBefore(':') }
        val track = MusicTrack(
            source = source ?: MusicSource.LOCAL,
            externalId = if (source != null) sourceKey.substringAfter(':') else sourceKey,
            title = title, artist = artist, coverUrl = coverUrl, durationMs = durationMs
        ).toJarvisTrack()
        // id должен совпадать с хостом, иначе трек будет перезагружаться на каждом тике
        return if (source != null) track else track.copy(id = sourceKey)
    }
}
