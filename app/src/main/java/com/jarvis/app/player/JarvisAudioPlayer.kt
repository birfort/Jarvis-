package com.jarvis.app.player

import kotlinx.coroutines.ensureActive
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.DataSpec
import com.jarvis.app.island.Entitlements
import android.content.ComponentName
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.ContextWrapper
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.jarvis.app.cloud.CloudBridge
import com.jarvis.app.music.MultiSourceMusicRepository
import com.jarvis.app.ui.dotify.FameCipherEngine
import com.jarvis.app.ui.dotify.TasteStatsTracker
import com.jarvis.app.lyrics.PlaybackAnchor
import com.jarvis.app.ui.dotify.TrackArtworkCache
import com.jarvis.app.v101.JarvisBuiltInPlayer
import com.jarvis.app.v101.JarvisRenderersFactory
import com.jarvis.app.v101.JarvisTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jarvis.app.ui.dotify.AudioFxEngine as SharedFx
import com.jarvis.app.v101.AudioFxEngine as PlayerFx

/**
 * Единый контроллер воспроизведения Jarvis/Birfort (Media3 ExoPlayer).
 *
 * Один ExoPlayer на процесс. Его же берёт [JarvisPlaybackService] (MediaSession для шторки, экрана блокировки и
 * Dynamic Island), а UI (BirfortMiniPlayer, полноэкранный плеер, капсула острова) читает те же StateFlow через
 * фасад JarvisBuiltInPlayer. Поэтому состояние везде одно и то же.
 *
 * Что умеет:
 * - локальные файлы (content://, file://) и прямые ссылки на аудио / интернет-радио без расширения;
 * - треки без ссылки (из библиотеки, истории, очереди): поток ищется по метаданным лениво, в момент загрузки;
 * - очередь, повтор, перемешивание, история; автопереход к следующему делает сам ExoPlayer;
 * - полные треки: NewPipeExtractor / Audius, дисковый кэш 250 МБ (AudioCache), прослушанное стартует мгновенно;
 * - DSP (эквалайзер, бас, реверб, скорость/тон, 8D/16D) через v101.AudioFxEngine на живой аудиосессии плеера.
 *
 * Все публичные команды можно вызывать из любого потока: они выполняются в главном потоке.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object JarvisAudioPlayer {
    private const val WARM_BYTES = 512L * 1024L

    private const val XP_AFTER_MS = 25_000L
    private const val MAX_FAILURES = 5
    private val DEAD_LINK_CODES = setOf(401, 403, 404, 410, 429)
    private const val STALL_MS = 30_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var appCtx: Context? = null
    private var player: ExoPlayer? = null
    private var fxEngine: PlayerFx? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var tickerJob: Job? = null

    private val emptyTrack = JarvisTrack(id = "empty", title = "", artist = "", durationMs = 0L, durationText = "0:00")

    // ── состояние, общее для всех экранов ──

    private val _queue = MutableStateFlow(JarvisBuiltInPlayer.sampleTracks())
    val queue: StateFlow<List<JarvisTrack>> = _queue.asStateFlow()

    private val _index = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _index.asStateFlow()

    val currentTrack: StateFlow<JarvisTrack> = combine(_queue, _index) { q, i ->
        q.getOrNull(i) ?: q.firstOrNull() ?: emptyTrack
    }.stateIn(scope, SharingStarted.Eagerly, _queue.value.firstOrNull() ?: emptyTrack)

    private val _isPlaying = MutableStateFlow(false)

    /** «Намерение играть»: true уже во время буферизации и поиска потока, чтобы UI реагировал на клик мгновенно. */
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    /** Растёт при каждом разрыве позиции (seek, смена трека): LyricsClock в этот момент не сглаживает, а прыгает. */
    @Volatile private var clockEpoch = 0

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _hasStarted = MutableStateFlow(false)
    val hasStarted: StateFlow<Boolean> = _hasStarted.asStateFlow()

    private val _history = MutableStateFlow<List<JarvisTrack>>(emptyList())
    val playedHistory: StateFlow<List<JarvisTrack>> = _history.asStateFlow()

    private val _repeatOn = MutableStateFlow(false)
    val repeatOn: StateFlow<Boolean> = _repeatOn.asStateFlow()

    private val _shuffleOn = MutableStateFlow(false)
    val shuffleOn: StateFlow<Boolean> = _shuffleOn.asStateFlow()

    private val _sourceNote = MutableStateFlow("")

    /** Откуда взят поток текущего трека («Audius», «Deezer · превью 30 с»), пусто для локальных файлов и ссылок. */
    val sourceNote: StateFlow<String> = _sourceNote.asStateFlow()

    val fx: PlayerFx get() = fxEngine ?: error("JarvisAudioPlayer.init() не вызван")
    val exo: ExoPlayer get() = player ?: error("JarvisAudioPlayer.init() не вызван")
    val isInitialized: Boolean get() = player != null

    private val resolved = HashMap<String, ResolvedStream>()
    private var lastPlayed: JarvisTrack? = null
    private var trackCountedFor: String? = null
    private var previewToastFor: String? = null
    private var failures = 0
    // Стадия восстановления для элемента очереди: 0 — ещё не пробовали, 1 — ссылка обновлена, 2 — включён резервный источник.
    // Сбрасывается, когда трек реально заиграл (см. тикер).
    private val recoveryStage = HashMap<String, Int>()

    // «Реальный старт»: номер перехода на элемент очереди и номер, для которого старт уже засчитан.
    // Пауза, возобновление, перемотка и повторный запрос recoverCurrent() номер не меняют, поэтому не засчитываются.
    private var transitionSeq = 0
    private var startedSeq = 0
    private var countedOwner: Any? = null
    private val xpCloud by lazy { com.jarvis.app.v101.JarvisCloudManager() }
    private var countedListener: ((JarvisTrack) -> Unit)? = null

    // ── волна ──

    private val _isWaveActive = MutableStateFlow(false)
    val isWaveActive: StateFlow<Boolean> = _isWaveActive.asStateFlow()
    private val _waveLoading = MutableStateFlow(false)
    val waveLoading: StateFlow<Boolean> = _waveLoading.asStateFlow()
    private val _waveSkipped = MutableStateFlow(0)
    val waveSkipped: StateFlow<Int> = _waveSkipped.asStateFlow()
    private val _waveLimitReached = MutableStateFlow(false)
    val waveLimitReached: StateFlow<Boolean> = _waveLimitReached.asStateFlow()
    private val _sleepMinutes = MutableStateFlow(0)
    val sleepMinutes: StateFlow<Int> = _sleepMinutes.asStateFlow()
    private val sleepTask = Runnable {
        _sleepMinutes.value = 0
        player?.pause()
    }

    /** Таймер сна: 0 — выключить. */
    fun setSleepTimer(minutes: Int) {
        mainHandler.removeCallbacks(sleepTask)
        _sleepMinutes.value = minutes
        if (minutes > 0) mainHandler.postDelayed(sleepTask, minutes * 60_000L)
    }

    private var waveJob: Job? = null
    private var waveSeed: JarvisTrack? = null
    private var waveRetryAt = 0L
    private var skipPending = false
    private var prefetchedId: String? = null
    private var warmKey: String? = null
    private var warmJob: Job? = null
    @Volatile private var warmWriter: CacheWriter? = null

    /** Бесконечная волна. С [seedTrack] начинает с него, иначе — с первой подобранной порции. */
    fun startWave(mood: WaveMood, seedTrack: JarvisTrack? = null, ctx: Context? = null) = withPlayer(ctx) { e ->
        val app = appCtx ?: return@withPlayer
        val resumeAt = if (seedTrack != null && currentTrack.value.id == seedTrack.id) e.currentPosition else 0L
        stopWave()
        WaveEngine.init(app)
        val tier = Entitlements.tier
        val allowed = if (mood.allowedFor(tier)) mood else WaveMood.ALL
        WaveEngine.setMood(allowed)
        WaveEngine.newSession()
        waveSeed = seedTrack
        _isWaveActive.value = true
        _waveSkipped.value = 0
        _shuffleOn.value = false
        e.shuffleModeEnabled = false
        e.repeatMode = if (_repeatOn.value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (seedTrack != null) {
            loadQueue(e, listOf(seedTrack), 0)
            if (resumeAt > 0L) e.seekTo(resumeAt)
            refillWave()
        } else {
            _waveLoading.value = true
            waveJob = scope.launch {
                val batch = WaveEngine.nextBatch(app, emptyList(), null, count = 8)
                _waveLoading.value = false
                if (batch.isEmpty()) {
                    stopWave()
                    toast("Волна: не удалось подобрать треки")
                } else {
                    loadQueue(e, batch, 0)
                    mainHandler.post { refillWave() }
                }
            }
        }
    }

    fun stopWave() = withPlayer(null) { e ->
        waveJob?.cancel()
        waveJob = null
        waveSeed = null
        skipPending = false
        _waveLoading.value = false
        _waveLimitReached.value = false
        if (!_isWaveActive.value) return@withPlayer
        _isWaveActive.value = false
        e.repeatMode = if (_repeatOn.value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_ALL
    }

    /** Добирает очередь, когда впереди <= 5 треков; на APEX сначала набирает 50. Соблюдает лимит тарифа. */
    private fun refillWave() {
        val app = appCtx ?: return
        if (!_isWaveActive.value || waveJob?.isActive == true) return
        val limit = Entitlements.tier.waveLimit
        val size = _queue.value.size
        val remaining = size - 1 - _index.value
        if (size >= limit) {
            skipPending = false
            if (remaining <= 0) _waveLimitReached.value = true
            return
        }
        _waveLimitReached.value = false
        val apex = limit == Int.MAX_VALUE
        val prefill = apex && size < WAVE_APEX_PREFILL
        if (!prefill && remaining > 5 && !skipPending) return
        val count = if (apex) (WAVE_APEX_PREFILL - size).coerceIn(6, 12) else (limit - size).coerceAtMost(12)
        if (SystemClock.elapsedRealtime() < waveRetryAt) return
        waveJob = scope.launch {
            val batch = WaveEngine.nextBatch(app, _queue.value, waveSeed, count)
            val e = player ?: return@launch
            if (batch.isEmpty()) {
                waveRetryAt = SystemClock.elapsedRealtime() + 30_000L
                return@launch
            }
            val loaded = e.mediaItemCount == _queue.value.size
            val ended = e.playbackState == Player.STATE_ENDED
            val first = _queue.value.size
            _queue.value = _queue.value + batch
            if (loaded) {
                e.addMediaItems(batch.map(::toMediaItem))
                insertedToShuffle(e, first, batch.size, playNext = false)
            }
            warmArtwork(_queue.value, _index.value)
            if (skipPending || ended) {
                skipPending = false
                jumpTo(e, first)
            }
            if (apex && _queue.value.size < WAVE_APEX_PREFILL) mainHandler.post { refillWave() }
        }
    }

    private fun jumpTo(e: ExoPlayer, idx: Int) {
        e.seekToDefaultPosition(idx)
        e.prepare() // после ошибки плеер в IDLE: prepare + play возвращают аудиофокус
        e.play()
        bindService()
        syncPlaying()
    }

    /** Следующий незабаненный индекс; вне волны — по кругу. -1, если идти некуда. */
    private fun nextAlive(from: Int): Int {
        val q = _queue.value
        val order = if (_isWaveActive.value) (from + 1 until q.size).toList()
        else if (_shuffleOn.value && shuffle.size == q.size) shuffle.after(from) + shuffle.toArray().toList()
        else (1 until q.size).map { (from + it) % q.size }
        return order.firstOrNull { it != from && !WaveEngine.isBanned(q[it]) } ?: -1
    }

    /** Прогрев: через 2 с игры готовим следующий трек (ссылка + 512 КБ), за 15 с до конца ещё и next+1. */
    private fun prefetchNext(e: ExoPlayer, pos: Long) {
        val q = _queue.value
        val cur = e.currentMediaItemIndex
        val nextIdx = e.nextMediaItemIndex // учитывает shuffle
        val next = q.getOrNull(nextIdx)?.takeIf { nextIdx != cur } ?: return
        val pair = "${q.getOrNull(cur)?.id}>${next.id}"
        if (warmKey != null && warmKey != pair) cancelWarm()
        val app = appCtx ?: return
        if (pos >= 2_000L && warmKey != pair) {
            warmKey = pair
            val uri = next.streamUri ?: StreamResolver.metaUri(next.id, next.artist, next.title)
            if (StreamResolver.isResolveUri(uri)) warmJob = scope.launch(Dispatchers.IO) {
                try {
                    val source = AudioCache.prefetchDataSource(app)
                    StreamResolver.resolveBlocking(uri)
                    ensureActive()
                    val key = StreamResolver.cacheKeyOf(uri)
                    if (!AudioCache.isOfflineCached(app, key) && !AudioCache.isLruFullyCached(app, key)) {
                        val spec = DataSpec.Builder().setUri(uri).setKey(key).setLength(WARM_BYTES).build()
                        val writer = CacheWriter(source, spec, null, null)
                        warmWriter = writer
                        ensureActive()
                        writer.cache()
                    }
                } catch (_: NoStreamException) {
                    WaveEngine.ban(next)
                } catch (_: Exception) {
                    // отмена или сеть моргнула: ExoPlayer загрузит сам
                }
            }
        }
        val d = e.duration
        if (d == C.TIME_UNSET || d <= 0L || d - pos > 15_000L) return
        val afterIdx = if (_shuffleOn.value && shuffle.size == q.size) shuffle.after(nextIdx).firstOrNull() ?: return
        else (nextIdx + 1) % q.size
        val after = q.getOrNull(afterIdx)?.takeIf { afterIdx != cur } ?: return
        if (prefetchedId == after.id) return
        prefetchedId = after.id
        val uri = after.streamUri ?: StreamResolver.metaUri(after.id, after.artist, after.title)
        if (StreamResolver.isResolveUri(uri)) scope.launch(Dispatchers.IO) { runCatching { StreamResolver.resolveBlocking(uri) } }
    }

    private fun cancelWarm() {
        warmWriter?.cancel()
        warmWriter = null
        warmJob?.cancel()
        warmJob = null
        warmKey = null
    }

    // ── shuffle ──

    private val shuffle = ShuffleQueue()

    /** Отдаёт порядок в ExoPlayer: авто-переход, гарнитура и часы идут по нему же. */
    private fun pushShuffle(e: ExoPlayer, regenerate: Boolean = false) {
        if (!_shuffleOn.value || e.mediaItemCount == 0) return
        if (regenerate || shuffle.size != e.mediaItemCount) shuffle.reset(e.mediaItemCount, e.currentMediaItemIndex)
        e.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(shuffle.toArray(), System.nanoTime()))
    }

    private fun insertedToShuffle(e: ExoPlayer, at: Int, n: Int, playNext: Boolean) {
        if (!_shuffleOn.value) return
        if (shuffle.size + n == e.mediaItemCount) {
            val cur = e.currentMediaItemIndex
            // текущий индекс уже новый, старые в порядке сдвинет insert
            shuffle.insert(at, n, cur, playNext)
        }
        pushShuffle(e)
    }

    /** Что заиграет следующим (для «Далее»). Главный поток. */
    /** Почему звук прервали извне: звонок/голосовое, другое приложение, выдернутые наушники. */
    enum class Interruption { NONE, TRANSIENT, LOST, NOISY }

    private val _interruption = MutableStateFlow(Interruption.NONE)
    val interruption: StateFlow<Interruption> = _interruption.asStateFlow()

    fun clearInterruption() { _interruption.value = Interruption.NONE }

    fun upNextIndex(): Int {
        val q = _queue.value
        val e = player
        if (e != null && _shuffleOn.value && e.mediaItemCount == q.size) return e.nextMediaItemIndex
        return if (q.isEmpty()) -1 else (_index.value + 1) % q.size
    }

    // ── системный эквалайзер ──

    private var fxSession = 0
    private val _externalEq = MutableStateFlow(false)
    val externalEq: StateFlow<Boolean> = _externalEq.asStateFlow()

    fun setExternalEq(on: Boolean) {
        _externalEq.value = on
        appCtx?.getSharedPreferences("jarvis_player", Context.MODE_PRIVATE)?.edit()?.putBoolean("external_eq", on)?.apply()
    }

    private fun sendFxSession(action: String, session: Int) {
        val app = appCtx ?: return
        app.sendBroadcast(
            Intent(action)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, app.packageName)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        )
    }

    private fun openFxSession() {
        val sid = player?.audioSessionId ?: return
        if (sid <= 0 || sid == fxSession) return
        closeEffectSession()
        fxSession = sid
        sendFxSession(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION, sid)
    }

    fun closeEffectSession() {
        if (fxSession <= 0) return
        sendFxSession(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, fxSession)
        fxSession = 0
    }

    /** Открывает панель стороннего эквалайзера. false — в системе её нет. */
    fun openSystemEqualizer(ctx: Context): Boolean {
        val sid = player?.audioSessionId ?: return false
        openFxSession()
        val i = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sid)
            .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, ctx.packageName)
            .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        if (i.resolveActivity(ctx.packageManager) == null) return false
        return runCatching {
            var c: Context? = ctx
            while (c is ContextWrapper && c !is Activity) c = c.baseContext
            val activity = c as? Activity
            // часть панелей требует startActivityForResult, чтобы узнать вызывающего
            if (activity != null) activity.startActivityForResult(i, 0)
            else ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    // ── сеть ──

    private var netRetries = 0

    private var stallJob: Job? = null
    /** Растёт при каждом запуске трека: поздний ответ старого playUri не перебивает новый выбор. */
    private var playRequest = 0

    /** Буферизация дольше [STALL_MS] при живой сети — ссылка зависла: берём новую с той же позиции. */
    private fun watchStall(e: ExoPlayer) {
        stallJob?.cancel()
        if (e.playbackState != Player.STATE_BUFFERING) return
        val item = e.currentMediaItem ?: return
        stallJob = scope.launch {
            delay(STALL_MS)
            if (e.playbackState != Player.STATE_BUFFERING || !e.playWhenReady || !isOnline()) return@launch
            if (e.currentMediaItem?.mediaId != item.mediaId) return@launch
            val uri = item.localConfiguration?.uri ?: return@launch
            if (!StreamResolver.isResolveUri(uri)) return@launch
            val stage = recoveryStage[item.mediaId] ?: 0
            if (stage >= 2) return@launch
            if (stage == 0) StreamResolver.forceRefresh(uri) else StreamResolver.forceFallback(uri)
            recoveryStage[item.mediaId] = stage + 1
            val idx = e.currentMediaItemIndex
            val pos = e.currentPosition.coerceAtLeast(0L)
            e.stop()
            e.seekTo(idx, pos)
            e.prepare()
            e.play()
        }
    }

    private fun isOnline(): Boolean {
        val cm = appCtx?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** true — ошибку берём на себя: два тихих повтора, а без сети пауза без бана трека. */
    private fun handleNetworkError(e: ExoPlayer, error: PlaybackException): Boolean {
        val item = e.currentMediaItem ?: return false
        val uri = item.localConfiguration?.uri ?: return false
        if (StreamResolver.isLocal(uri)) return false
        val network = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        val online = isOnline()
        if (!network && online) return false
        if (netRetries < 2) {
            netRetries++
            val wait = 1_500L * netRetries
            scope.launch {
                delay(wait)
                // пользователь мог переключить трек; паузу не отменяем
                if (e.currentMediaItem?.mediaId == item.mediaId && e.playbackState == Player.STATE_IDLE) e.prepare()
            }
            return true
        }
        if (online) return false
        netRetries = 0
        e.pause()
        toast("Нет интернета")
        return true
    }

    // ── кассета и компас ──

    private var spatialDsp: Spatial8dAudioProcessor? = null
    private var reverbDsp: ReverbAudioProcessor? = null
    private var tape: kotlinx.coroutines.Job? = null
    private var normal: androidx.media3.common.PlaybackParameters? = null
    val cassette = androidx.compose.runtime.mutableStateOf(false)

    fun isPlayingNow(): Boolean = player?.isPlaying == true

    fun setAzimuth(value: Float) {
        spatialDsp?.azimuth = value
    }

    /** Только главный поток. Повторные вызовы безопасны. */
    fun setCassette(on: Boolean) {
        val p = player ?: return
        if (on == cassette.value) return
        cassette.value = on
        tape?.cancel()
        if (on && normal == null) normal = p.playbackParameters
        val base = normal ?: return
        val from = p.playbackParameters
        val speed = if (on) 0.78f else base.speed
        val pitch = if (on) 0.81f else base.pitch
        reverbDsp?.boost = if (on) 0.45f else 0f
        val item = p.currentMediaItem
        tape = scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            for (i in 1..11) {
                val t = i / 11f
                p.playbackParameters = androidx.media3.common.PlaybackParameters(
                    from.speed + (speed - from.speed) * t, from.pitch + (pitch - from.pitch) * t
                )
                kotlinx.coroutines.delay(20)
            }
            if (!on) normal = null
            // трек сменился, пока держат кнопку: отпускаем сами
            while (on && p.currentMediaItem == item) kotlinx.coroutines.delay(150)
            if (on) setCassette(false)
        }
    }

    // ── запуск ──

    /** Создаёт плеер и DSP. Идемпотентно; только главный поток (см. [withPlayer] для безопасных вызовов). */
    fun init(context: Context) {
        if (player != null) return
        check(Looper.myLooper() == Looper.getMainLooper()) { "JarvisAudioPlayer.init() нужно вызывать из главного потока" }
        val app = context.applicationContext
        appCtx = app

        // общий движок эффектов: регистрирует приёмник сессий внешних плееров и поднимает сохранённый профиль звука
        runCatching { SharedFx.init(app) }
        // база музыки (Room) и кэш ссылок: нужны резолверу потоков с первого же трека
        runCatching { MultiSourceMusicRepository.get(app) }

        val spatial = Spatial8dAudioProcessor()
        val reverb = ReverbAudioProcessor()
        spatialDsp = spatial
        reverbDsp = reverb
        val engine = PlayerFx(app)
        engine.bindProcessors(spatial, reverb)

        // OkHttp (UA, редиректы) + SimpleCache 250 МБ + ленивое разрешение потока: вся цепочка описана в AudioCache
        val dataSources = AudioCache.dataSourceFactory(app)
        // «Не нашёл поток» повторять бессмысленно: сразу сообщаем об ошибке, а не через несколько секунд ретраев
        // Ссылка протухла (401/403/404/410/429): ретраи ExoPlayer с той же ссылкой бесполезны и только тянут время,
        // поэтому отдаём ошибку сразу: её подхватит handleError и обновит ссылку / переключится на резервный источник.
        val noRetryOnMissing = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val ex = loadErrorInfo.exception
                if (ex is NoStreamException) return C.TIME_UNSET
                if (ex is HttpDataSource.InvalidResponseCodeException && ex.responseCode in DEAD_LINK_CODES) return C.TIME_UNSET
                return super.getRetryDelayMsFor(loadErrorInfo)
            }

            override fun getMinimumLoadableRetryCount(dataType: Int): Int = 2
        }
        // буфер поменьше, чем по умолчанию (50 с): меньше памяти, а с дисковым кэшем перемотка всё равно быстрая
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 45_000, 500, 1_200)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(15_000, true)
            .build()

        val renderers = JarvisRenderersFactory(app, spatial, reverb).setEnableDecoderFallback(true)
        val exoPlayer = ExoPlayer.Builder(app, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources).setLoadErrorHandlingPolicy(noRetryOnMissing))
            .setLoadControl(loadControl)
            // аудиофокус: при старте трека внешние плееры ставятся на паузу сами
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exoPlayer.repeatMode = Player.REPEAT_MODE_ALL
        exoPlayer.addListener(listener)
        WaveEngine.init(app)
        _externalEq.value = app.getSharedPreferences("jarvis_player", Context.MODE_PRIVATE).getBoolean("external_eq", false)

        player = exoPlayer
        fxEngine = engine
        // одна подписка на onAudioSessionIdChanged внутри движка: эффекты привязываются к живой сессии плеера
        engine.attachToPlayer(exoPlayer)

        StreamResolver.onResolved = { id, stream -> mainHandler.post { onStreamResolved(id, stream) } }
        scope.launch {
            // со сторонним эквалайзером свои полосы обнуляем, чтобы не обрабатывать звук дважды
            combine(SharedFx.settingsFlow, _externalEq) { s, external ->
                if (external) s.copy(eq = List(s.eq.size) { 0 }) else s
            }.collect { engine.applyExternalSettings(it) }
        }
        startTicker()
    }

    /** Безопасная точка входа из любого потока: при необходимости инициализирует плеер и выполняет [block] в главном потоке. */
    private fun withPlayer(ctx: Context?, block: (ExoPlayer) -> Unit) {
        val run = Runnable {
            if (player == null && ctx != null) init(ctx)
            player?.let(block)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else mainHandler.post(run)
    }

    // ── команды ──

    /** Играет трек из очереди; если его там нет — добавляет сразу после текущего. */
    fun playTrack(track: JarvisTrack, ctx: Context? = null) = withPlayer(ctx) { e ->
        // трек не из очереди волны — пользователь выбрал своё
        if (_queue.value.none { it.id == track.id }) stopWave()
        val idx = _queue.value.indexOfFirst { it.id == track.id }.let { if (it >= 0) it else addToQueue(e, track) }
        warmArtwork(_queue.value, idx)
        if (_shuffleOn.value && shuffle.size == e.mediaItemCount) {
            shuffle.jump(e.currentMediaItemIndex, idx)
            pushShuffle(e)
        }
        startPlayback(e, idx)
    }

    /** Заменяет очередь и играет [startIndex]-й трек. */
    fun playQueue(tracks: List<JarvisTrack>, startIndex: Int = 0, ctx: Context? = null) = withPlayer(ctx) { e ->
        if (tracks.isEmpty()) return@withPlayer
        if (tracks.map { it.id } != _queue.value.map { it.id }) stopWave()
        loadQueue(e, tracks, startIndex)
    }

    private fun loadQueue(e: ExoPlayer, tracks: List<JarvisTrack>, startIndex: Int) {
        val start = startIndex.coerceIn(0, tracks.lastIndex)
        _queue.value = tracks
        warmArtwork(tracks, start)
        e.setMediaItems(tracks.map(::toMediaItem), start, 0L)
        pushShuffle(e, regenerate = true)
        startPlayback(e, start)
    }

    /**
     * Добавляет трек в конец очереди ([playNext] = false) или сразу после текущего ([playNext] = true), не прерывая игру.
     * Пока ничего не запускали, очередь содержит демо-треки: тогда заменяем её одним этим треком, без старта.
     */
    fun enqueue(track: JarvisTrack, playNext: Boolean = false, ctx: Context? = null) = withPlayer(ctx) { e ->
        warmArtwork(listOf(track), 0)
        if (!_hasStarted.value) {
            _queue.value = listOf(track)
            _index.value = 0
            return@withPlayer
        }
        val q = _queue.value
        if (q.any { it.id == track.id }) return@withPlayer
        val loaded = q.isNotEmpty() && e.mediaItemCount == q.size
        val at = if (playNext && loaded) (e.currentMediaItemIndex + 1).coerceIn(0, q.size) else q.size
        _queue.value = q.toMutableList().also { it.add(at, track) }
        if (loaded) {
            e.addMediaItem(at, toMediaItem(track))
            insertedToShuffle(e, at, 1, playNext)
        }
    }

    /** Клик по треку в любом списке: поток ищется по «Артист — Название», окно «Открыть с помощью» не показывается. */
    fun playByQuery(ctx: Context, artist: String, title: String) {
        val t = title.trim()
        if (t.isEmpty()) return
        val a = artist.trim()
        val existing = findTrack(a, t)
        if (existing != null) {
            playTrack(existing, ctx)
            return
        }
        val id = "q:" + "${a.lowercase()}|${t.lowercase()}".hashCode().toUInt().toString(16)
        playTrack(
            JarvisTrack(
                id = id,
                title = t,
                artist = a,
                durationMs = 0L,
                durationText = "--:--",
                streamUri = StreamResolver.metaUri(id, a, t)
            ),
            ctx
        )
    }

    /** Файл с устройства или любая прямая ссылка на аудио / интернет-радио. */
    fun playUri(ctx: Context, uri: Uri, title: String = "", artist: String = "") {
        val app = ctx.applicationContext
        scope.launch {
            val request = ++playRequest
            var name = title
            var by = artist
            var duration = 0L
            if (StreamResolver.isLocal(uri)) {
                val meta = withContext(Dispatchers.IO) { readLocalMeta(app, uri) }
                if (name.isBlank()) name = meta.title.orEmpty()
                if (by.isBlank()) by = meta.artist.orEmpty()
                duration = meta.durationMs
            }
            if (request != playRequest) return@launch
            if (name.isBlank()) name = uri.lastPathSegment?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Аудиопоток"
            val id = "u:" + uri.toString().hashCode().toUInt().toString(16)
            playTrack(
                JarvisTrack(
                    id = id,
                    title = name,
                    artist = by,
                    durationMs = duration,
                    durationText = if (duration > 0L) fmt(duration) else "--:--",
                    streamUri = uri
                ),
                app
            )
        }
    }

    /**
     * Ссылка на трек. Прямые аудио-ссылки и радио играются как есть; страница сервиса вместе с названием
     * разрешается по метаданным. Страницы YouTube / SoundCloud / Spotify без названия сами по себе потока не дают.
     */
    fun playLink(ctx: Context, url: String, artist: String = "", title: String = "") {
        val uri = try { Uri.parse(url.trim()) } catch (_: Exception) { null }
        val scheme = uri?.scheme?.lowercase()
        when {
            uri == null || scheme == null -> toastWith(ctx, "Не удалось разобрать ссылку")
            StreamResolver.isLocal(uri) || StreamResolver.isDirectAudioUrl(url) -> playUri(ctx, uri, title, artist)
            title.isNotBlank() -> playByQuery(ctx, artist, title)
            scheme == "http" || scheme == "https" -> {
                val host = uri.host.orEmpty().lowercase()
                val isService = SERVICE_HOSTS.any { host == it || host.endsWith(".$it") }
                if (isService) {
                    toastWith(ctx, "Эта ссылка ведёт на страницу сервиса, а не на аудиопоток. Нужно название трека")
                } else {
                    playUri(ctx, uri)
                }
            }
            else -> toastWith(ctx, "Не удалось получить аудиопоток по ссылке")
        }
    }

    fun togglePlayPause() = withPlayer(null) { e ->
        val active = e.playWhenReady && e.playbackState != Player.STATE_IDLE && e.playbackState != Player.STATE_ENDED
        if (active) {
            e.pause()
        } else if (e.mediaItemCount == 0) {
            startPlayback(e, _index.value.coerceIn(0, (_queue.value.size - 1).coerceAtLeast(0)))
        } else {
            if (e.playbackState == Player.STATE_IDLE) e.prepare()
            if (e.playbackState == Player.STATE_ENDED) e.seekToDefaultPosition()
            e.play()
        }
        syncPlaying()
    }

    /** Идемпотентные пауза / продолжение (нужны комнатам прослушивания). */
    fun pause() = withPlayer(null) { e ->
        e.pause()
        syncPlaying()
    }

    fun resume() = withPlayer(null) { e ->
        val active = e.playWhenReady && e.playbackState != Player.STATE_IDLE && e.playbackState != Player.STATE_ENDED
        if (!active) togglePlayPause()
    }

    /** Убирает трек из очереди; играющий сейчас не трогаем. */
    fun removeFromQueue(id: String) = withPlayer(null) { e ->
        val q = _queue.value
        val at = q.indexOfFirst { it.id == id }
        if (at < 0 || at == _index.value) return@withPlayer
        val loaded = e.mediaItemCount == q.size
        _queue.value = q.toMutableList().also { it.removeAt(at) }
        if (at < _index.value) _index.value = _index.value - 1
        if (loaded) {
            e.removeMediaItem(at)
            pushShuffle(e, regenerate = true)
        }
    }

    /**
     * Якорь позиции для текста: читается прямо из ExoPlayer ТОЛЬКО с главного потока и с меткой «сейчас», поэтому
     * не зависит от 200-мс опроса [positionMs]. Скорость — реальная скорость ExoPlayer (PlaybackParameters).
     */
    fun playbackAnchor(): PlaybackAnchor? {
        val e = player ?: return null
        if (Looper.myLooper() != Looper.getMainLooper()) return null
        val d = e.duration
        return PlaybackAnchor(
            posMs = e.currentPosition.coerceAtLeast(0L),
            atNs = PlaybackAnchor.nowNs(),
            speed = e.playbackParameters.speed.takeIf { it > 0f } ?: 1f,
            playing = e.isPlaying,
            durationMs = if (d != C.TIME_UNSET && d > 0L) d else 0L,
            epoch = clockEpoch
        )
    }

    fun seekTo(ms: Long) = withPlayer(null) { e ->
        clockEpoch++
        val d = e.duration
        val target = if (d != C.TIME_UNSET && d > 0L) ms.coerceIn(0L, d) else ms.coerceAtLeast(0L)
        _positionMs.value = target
        if (e.mediaItemCount > 0) e.seekTo(target)
    }

    /** Следующий трек (в режиме повтора одного трека тоже переходит дальше, как и раньше). */
    fun next() = withPlayer(null) { e ->
        val q = _queue.value
        if (q.isEmpty()) return@withPlayer
        val cur = _index.value
        if (_isWaveActive.value) {
            val alive = nextAlive(cur)
            if (alive >= 0) startPlayback(e, alive) else {
                skipPending = true
                waveRetryAt = 0L
                refillWave()
            }
            return@withPlayer
        }
        ensureLoaded(e, cur)
        val target = if (_shuffleOn.value) {
            e.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: shuffle.toArray().firstOrNull() ?: 0
        } else (cur + 1) % q.size
        startPlayback(e, target)
    }

    fun previous() = withPlayer(null) { e ->
        val q = _queue.value
        if (q.isEmpty()) return@withPlayer
        ensureLoaded(e, _index.value)
        val target = if (_shuffleOn.value) {
            e.previousMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: shuffle.toArray().lastOrNull() ?: 0
        } else if (_index.value - 1 < 0) q.lastIndex else _index.value - 1
        startPlayback(e, target)
    }

    fun setRepeat(on: Boolean) = withPlayer(null) { e ->
        _repeatOn.value = on
        e.repeatMode = when {
            on -> Player.REPEAT_MODE_ONE
            _isWaveActive.value -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
    }

    fun setShuffle(on: Boolean) = withPlayer(null) { e ->
        if (on) stopWave() // у волны свой порядок
        _shuffleOn.value = on
        // очередь не переставляется: выключение сразу возвращает исходный порядок с текущего трека
        pushShuffle(e, regenerate = true)
        e.shuffleModeEnabled = on
    }

    /** Ищет трек в очереди по исполнителю и названию (без учёта регистра). */
    fun findTrack(artist: String, title: String): JarvisTrack? {
        fun norm(x: String) = x.trim().lowercase()
        val t = norm(title)
        if (t.isEmpty()) return null
        val a = norm(artist)
        val q = _queue.value
        return q.firstOrNull { norm(it.title) == t && (a.isEmpty() || norm(it.artist) == a) }
            ?: q.firstOrNull { norm(it.title) == t }
    }

    /** Счётчик прослушиваний (XP в облаке): вызывается один раз на трек, когда сыграно 25 секунд. */
    fun setTrackCountedListener(owner: Any, block: (JarvisTrack) -> Unit) {
        countedOwner = owner
        countedListener = block
    }

    fun clearTrackCountedListener(owner: Any) {
        if (countedOwner === owner) {
            countedOwner = null
            countedListener = null
        }
    }

    // ── внутреннее ──

    private fun toMediaItem(t: JarvisTrack): MediaItem {
        val uri = t.streamUri ?: StreamResolver.metaUri(t.id, t.artist, t.title)
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(t.title)
            .setDisplayTitle(t.title)
            .setArtist(t.artist)
        // Обложка едет в MediaItem всегда: URL каталога, а если его нет — псевдо-адрес, который ArtworkBitmapLoader
        // превратит в картинку через iTunes/Deezer. Раньше artworkUri не задавался вовсе, и шторка/остров показывали ноту.
        val art = t.artworkUrl?.takeIf { it.isNotBlank() }
        val artUri = when {
            art != null -> Uri.parse(MediaHttp.normalizeUrl(art))
            t.title.isNotBlank() -> ArtworkUris.fallback(t.artist, t.title)
            else -> null
        }
        if (artUri != null) metaBuilder.setArtworkUri(artUri)
        val meta = metaBuilder.build()
        val item = MediaItem.Builder().setMediaId(t.id).setUri(uri).setMediaMetadata(meta)
        // ключ дискового кэша не зависит от подписанной ссылки: прослушанный трек стартует из кэша без поиска потока
        if (StreamResolver.isResolveUri(uri)) item.setCustomCacheKey(StreamResolver.cacheKeyOf(uri))
        return item.build()
    }

    /**
     * Регистрирует обложки очереди (их потом находят списки «Далее» / очередь / история) и заранее качает обложки
     * текущего и двух следующих треков: к моменту клика в мини-плеере и в большом плеере она уже в памяти.
     */
    private fun warmArtwork(tracks: List<JarvisTrack>, from: Int) {
        for (t in tracks) TrackArtworkCache.registerCover(t.artist, t.title, t.artworkUrl)
        for (i in from..(from + 2)) tracks.getOrNull(i)?.artworkUrl?.let { MediaHttp.Artwork.prefetch(it) }
    }

    /** Добавляет трек в очередь (и в плейлист ExoPlayer, если он уже загружен) и возвращает его индекс. */
    private fun addToQueue(e: ExoPlayer, track: JarvisTrack): Int {
        val q = _queue.value
        val loaded = q.isNotEmpty() && e.mediaItemCount == q.size
        val at = if (loaded) (e.currentMediaItemIndex + 1).coerceIn(0, q.size) else q.size
        _queue.value = q.toMutableList().also { it.add(at, track) }
        if (loaded) {
            e.addMediaItem(at, toMediaItem(track))
            insertedToShuffle(e, at, 1, playNext = true)
        }
        return at
    }

    /** Плейлист ExoPlayer всегда 1:1 повторяет очередь; грузим его лениво, при первом запуске. */
    private fun ensureLoaded(e: ExoPlayer, startIndex: Int) {
        val q = _queue.value
        if (q.isNotEmpty() && e.mediaItemCount != q.size) {
            e.setMediaItems(q.map(::toMediaItem), startIndex.coerceIn(0, q.lastIndex), 0L)
            pushShuffle(e, regenerate = true)
        }
    }

    private fun startPlayback(e: ExoPlayer, idx: Int) {
        if (idx !in _queue.value.indices) return
        playRequest++
        ensureLoaded(e, idx)
        bindService()
        _hasStarted.value = true
        _positionMs.value = 0L
        cancelWarm()
        // оптимистично: название и обложка меняются сразу, не дожидаясь ExoPlayer
        _index.value = idx
        _durationMs.value = _queue.value[idx].durationMs
        if (e.currentMediaItemIndex != idx) e.seekToDefaultPosition(idx) else e.seekTo(0L)
        if (e.playbackState == Player.STATE_IDLE) e.prepare()
        e.play()
        syncPlaying()
    }

    /** Подключает MediaSessionService: шторка, экран блокировки, остров и фоновое воспроизведение. */
    private fun bindService() {
        if (controllerFuture != null) return
        val app = appCtx ?: return
        try {
            val token = SessionToken(app, ComponentName(app, JarvisPlaybackService::class.java))
            controllerFuture = MediaController.Builder(app, token).buildAsync()
        } catch (_: Exception) {
            // без сервиса плеер всё равно играет, только без управления из шторки
        }
    }

    private fun syncPlaying() {
        val e = player ?: return
        val st = e.playbackState
        val buffering = st == Player.STATE_BUFFERING
        _isBuffering.value = buffering && e.playWhenReady
        _isPlaying.value = e.playWhenReady && (buffering || st == Player.STATE_READY)
    }

    private fun pushHistory(t: JarvisTrack) {
        _history.value = listOf(t) + _history.value.take(49)
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val e = player
                if (e != null && _isPlaying.value && e.playbackState == Player.STATE_READY) {
                    val pos = e.currentPosition.coerceAtLeast(0L)
                    _positionMs.value = pos
                    prefetchNext(e, pos)
                    refillWave()
                    val track = currentTrack.value
                    if (pos >= 5_000L && recoveryStage.isNotEmpty()) recoveryStage.remove(track.id)
                    if (pos >= XP_AFTER_MS && trackCountedFor != track.id) {
                        trackCountedFor = track.id
                        appCtx?.let { com.jarvis.app.ui.profile.XpStore.onListen(it, track.artist, track.title) }
                        val listener = countedListener
                        // экран v101 мог ни разу не открываться: тогда XP начисляем сами
                        if (listener != null) listener(track) else scope.launch {
                            runCatching {
                                xpCloud.recordTrackPlay(track.title, track.artist, (track.durationMs / 1000L).toInt())
                            }
                        }
                    }
                }
                delay(200L)
            }
        }
    }

    private fun onStreamResolved(id: String, stream: ResolvedStream) {
        resolved[id] = stream
        val cur = currentTrack.value
        if (cur.id != id) return
        _sourceNote.value = noteOf(stream)
        if (stream.isPreview && previewToastFor != id) {
            previewToastFor = id
            toast("«${cur.title}»: нашёл только 30-секундный фрагмент (${stream.source})")
        }
    }

    private fun noteOf(s: ResolvedStream) = if (s.isPreview) "${s.source} · превью 30 с" else s.source

    private fun describe(error: PlaybackException): String {
        var c: Throwable? = error
        while (c != null) {
            if (c is NoStreamException) return c.message ?: "Не нашёл поток"
            c = c.cause
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Нет связи с сетью, трек не загрузился"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "Это не аудиофайл или формат не поддерживается"
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Источник отклонил запрос (HTTP ${httpCodeOf(error)})"
            else -> "Не удалось воспроизвести трек (${error.errorCodeName})"
        }
    }

    private fun httpCodeOf(error: PlaybackException): Int {
        var c: Throwable? = error
        while (c != null) {
            if (c is HttpDataSource.InvalidResponseCodeException) return c.responseCode
            c = c.cause
        }
        return -1
    }

    private fun isNoStream(error: PlaybackException): Boolean {
        var c: Throwable? = error
        while (c != null) {
            if (c is NoStreamException) return true
            c = c.cause
        }
        return false
    }

    /** Ошибки, после которых имеет смысл взять свежую ссылку или другой источник (а не сразу пропускать трек). */
    private fun isRecoverable(error: PlaybackException, code: Int): Boolean {
        if (code in DEAD_LINK_CODES || code in 500..599) return true
        if (isNoStream(error)) return true
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> true
            else -> false
        }
    }

    /**
     * Восстановление текущего трека вместо пропуска. Две попытки, потом уже пропуск:
     *  1) обновить ссылку принудительно (мимо кэшей памяти и Room) — лечит протухшую ссылку, 403/410, таймаут;
     *  2) основной источник мёртв — найти трек заново по «Артист — Название» через резервные источники (YouTube / SoundCloud).
     * Позиция сохраняется: упавший посреди трека поток продолжается с того же места.
     */
    private fun recoverCurrent(e: ExoPlayer, error: PlaybackException): Boolean {
        val item = e.currentMediaItem ?: return false
        val uri = item.localConfiguration?.uri ?: return false
        if (!StreamResolver.isResolveUri(uri)) return false // локальные файлы и прямые ссылки восстанавливать нечем
        if (!isRecoverable(error, httpCodeOf(error))) return false
        val id = item.mediaId
        val stage = recoveryStage[id] ?: 0
        when (stage) {
            0 -> StreamResolver.forceRefresh(uri)
            1 -> StreamResolver.forceFallback(uri)
            else -> return false
        }
        recoveryStage[id] = stage + 1
        val idx = e.currentMediaItemIndex
        val pos = e.currentPosition.coerceAtLeast(0L)
        e.seekTo(idx, pos)
        e.prepare()
        e.play()
        syncPlaying()
        return true
    }

    private fun handleError(error: PlaybackException) {
        val e = player ?: return
        if (handleNetworkError(e, error)) return
        if (recoverCurrent(e, error)) return
        e.currentMediaItem?.mediaId?.let { recoveryStage.remove(it) }
        val idx = e.currentMediaItemIndex
        val q = _queue.value
        if (!_isWaveActive.value && q.size <= 1) {
            toast(describe(error))
            syncPlaying()
            return
        }
        q.getOrNull(idx)?.let(WaveEngine::ban)
        if (_isWaveActive.value) _waveSkipped.value++
        failures++
        val next = nextAlive(idx)
        when {
            failures >= MAX_FAILURES -> {
                // похоже, нет сети: не крутимся по кругу
                failures = 0
                e.pause()
                toast("Нет доступных треков. Проверьте связь")
            }
            next >= 0 -> jumpTo(e, next)
            _isWaveActive.value -> {
                skipPending = true
                waveRetryAt = 0L
                refillWave()
            }
            else -> e.pause()
        }
        syncPlaying()
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val e = player ?: return
            val idx = e.currentMediaItemIndex
            val t = _queue.value.getOrNull(idx) ?: return
            cancelWarm()
            val repeated = reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            val prev = lastPlayed
            if (prev != null && prev.id != t.id && !repeated) pushHistory(prev)
            lastPlayed = t
            if (!repeated) trackCountedFor = null
            transitionSeq++
            netRetries = 0
            watchStall(e)
            _index.value = idx
            _positionMs.value = 0L
            _durationMs.value = t.durationMs
            _hasStarted.value = true
            _sourceNote.value = resolved[t.id]?.let(::noteOf).orEmpty()
            // обложки следующих треков качаем заранее: переход вперёд не должен показывать ноту
            warmArtwork(_queue.value, idx)
            refillWave()
            // сам переход попал на забаненный трек — перешагиваем
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && WaveEngine.isBanned(t)) {
                val alive = nextAlive(idx)
                if (alive >= 0) mainHandler.post { jumpTo(e, alive) }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            clockEpoch++
            // быстрый пропуск вперёд в волне: понижаем артиста
            if (_isWaveActive.value && reason == Player.DISCONTINUITY_REASON_SEEK &&
                newPosition.mediaItemIndex > oldPosition.mediaItemIndex
            ) {
                _queue.value.getOrNull(oldPosition.mediaItemIndex)
                    ?.takeIf { !WaveEngine.isBanned(it) }
                    ?.let { WaveEngine.onSkipped(it, oldPosition.positionMs) }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncPlaying()
            player?.let(::watchStall)
            if (playbackState == Player.STATE_ENDED) closeEffectSession()
            if (playbackState == Player.STATE_READY) {
                netRetries = 0
                failures = 0
                publishDuration()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                if (_interruption.value != Interruption.TRANSIENT) clearInterruption()
            } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
                _interruption.value = Interruption.LOST
            } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                _interruption.value = Interruption.NOISY
            }
            syncPlaying()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS) {
                _interruption.value = Interruption.TRANSIENT
            } else if (_interruption.value == Interruption.TRANSIENT) {
                clearInterruption()
            }
            syncPlaying()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncPlaying()
            if (isPlaying) openFxSession()
            appCtx?.let { com.jarvis.app.ui.dotify.YearRecapStore.onPlaying(it, isPlaying) }
            if (isPlaying && startedSeq != transitionSeq) {
                startedSeq = transitionSeq
                onPlaybackStarted(currentTrack.value)
            }
        }

        override fun onPlayerError(error: PlaybackException) = handleError(error)

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (fxSession > 0 && audioSessionId != fxSession) openFxSession()
        }
    }

    /**
     * Единственное место, где засчитывается прослушивание встроенного плеера: звук реально пошёл (isPlaying) для нового
     * элемента очереди. Room: атомарный playCount + 1; затем Fame и статистика вкуса. Compose и экраны сюда не ходят.
     */
    private fun onPlaybackStarted(track: JarvisTrack) {
        val ctx = appCtx ?: return
        if (track.title.isBlank() && track.artist.isBlank()) return
        MultiSourceMusicRepository.get(ctx).recordPlayStartAsync(track)
        WaveEngine.markPlayed(track)
        runCatching {
            FameCipherEngine.recordTrackPlay(ctx, track.artist, track.title)
            TasteStatsTracker.recordListen(ctx, track.artist, track.title)
            CloudBridge.onListenRecorded(ctx, track.artist, track.title)
        }
    }

    /** Реальная длительность из потока вместо заглушки: подменяем и в очереди, чтобы её видели все списки. */
    private fun publishDuration() {
        val e = player ?: return
        val d = e.duration
        if (d == C.TIME_UNSET || d <= 0L) return
        _durationMs.value = d
        val idx = e.currentMediaItemIndex
        val q = _queue.value
        val t = q.getOrNull(idx) ?: return
        if (kotlin.math.abs(t.durationMs - d) > 1500L) {
            _queue.value = q.toMutableList().also { it[idx] = t.copy(durationMs = d, durationText = fmt(d)) }
        }
    }

    private class LocalMeta(val title: String?, val artist: String?, val durationMs: Long)

    private fun readLocalMeta(ctx: Context, uri: Uri): LocalMeta {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            LocalMeta(
                title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            )
        } catch (_: Exception) {
            LocalMeta(null, null, 0L)
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(s / 60L, s % 60L)
    }

    /** «Найти без цензуры»: сначала ищем, и только при успехе меняем поток. */
    fun findUncensored(ctx: Context, track: JarvisTrack) {
        val app = ctx.applicationContext
        val uri = track.streamUri
        if (uri == null || !StreamResolver.isResolveUri(uri)) {
            toastWith(app, "Для этого файла замена недоступна")
            return
        }
        val key = StreamResolver.cacheKeyOf(uri)
        scope.launch(Dispatchers.Main) {
            if (withContext(Dispatchers.IO) { AudioCache.isOfflineCached(app, key) }) {
                toastWith(app, "Сначала удали трек из офлайна")
                return@launch
            }
            toastWith(app, "Ищу версию без цензуры…")
            val found = withContext(Dispatchers.IO) { runCatching { StreamResolver.findUncensored(uri) }.getOrNull() }
            if (found == null) {
                toastWith(app, "Альтернативная версия без цензуры не найдена")
                return@launch
            }
            val e = player
            val current = e?.currentMediaItem?.localConfiguration?.uri
                ?.let { StreamResolver.isResolveUri(it) && StreamResolver.cacheKeyOf(it) == key } == true
            if (e != null && current) {
                val idx = e.currentMediaItemIndex
                val resume = e.playWhenReady
                e.stop()
                withContext(Dispatchers.IO) { StreamResolver.forceUncensored(uri, found) }
                e.seekTo(idx, 0L)
                e.prepare()
                e.playWhenReady = resume
            } else {
                withContext(Dispatchers.IO) { StreamResolver.forceUncensored(uri, found) }
            }
            toastWith(app, "Нашёл другую версию")
        }
    }

    private fun toast(msg: String) {
        val c = appCtx ?: return
        toastWith(c, msg)
    }

    private fun toastWith(ctx: Context, msg: String) {
        val app = ctx.applicationContext
        mainHandler.post { Toast.makeText(app, msg, Toast.LENGTH_SHORT).show() }
    }

    private val SERVICE_HOSTS = listOf(
        "youtube.com", "youtu.be", "soundcloud.com", "spotify.com", "tiktok.com",
        "music.yandex.ru", "vk.com", "deezer.com", "apple.com"
    )
}
