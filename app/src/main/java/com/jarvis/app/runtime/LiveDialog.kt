package com.jarvis.app.runtime

import android.content.Intent
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.ChatTurn
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.Mood
import com.jarvis.app.brain.PersonalityEngine
import com.jarvis.app.island.IslandBus
import com.jarvis.app.listen.ListenHub
import com.jarvis.app.listen.ListenService
import com.jarvis.app.memory.MemoryManager
import com.jarvis.app.v8.VoiceDuck
import com.jarvis.app.voice.speechErrorText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

enum class LiveDialogState { IDLE, LISTENING, THINKING, SPEAKING, MUTED, PAUSED, ERROR }

/**
 * Живой голосовой диалог: слушаю → думаю → говорю → снова слушаю.
 * Публичные методы вызываются только из главного потока.
 */
class LiveDialogController(private val app: JarvisApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _active = MutableStateFlow(false)
    private val _state = MutableStateFlow(LiveDialogState.IDLE)
    private val _userPartial = MutableStateFlow("")
    private val _userFinal = MutableStateFlow("")
    private val _assistantText = MutableStateFlow("")
    private val _mood = MutableStateFlow(Mood.AUTO)
    private val _muted = MutableStateFlow(false)
    private val _rmsLevel = MutableStateFlow(0f)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _listenSession = MutableStateFlow(0)
    private val _profanity = MutableStateFlow(app.v6.allowProfanity())

    val active: StateFlow<Boolean> = _active
    val dialogState: StateFlow<LiveDialogState> = _state
    val userPartial: StateFlow<String> = _userPartial
    val userFinal: StateFlow<String> = _userFinal
    val assistantText: StateFlow<String> = _assistantText
    val mood: StateFlow<Mood> = _mood
    val muted: StateFlow<Boolean> = _muted
    val profanity: StateFlow<Boolean> = _profanity
    val rmsLevel: StateFlow<Float> = _rmsLevel
    val errorMessage: StateFlow<String?> = _errorMessage

    /** Номер сессии распознавания для VoiceHost; 0 означает «микрофон закрыт». */
    val listenSession: StateFlow<Int> = _listenSession

    /** Защищает [turn]: после его смены ни одна фраза старого ответа не попадёт в озвучку. */
    private val lock = Any()
    private var turn = 0
    private val reply = StringBuilder()
    private var replySaved = true
    private var sessionCounter = 0
    private var emptyCycles = 0
    private var streamDone = true
    private var replyJob: Job? = null
    private var nextJob: Job? = null
    private var levelJob: Job? = null
    private var pausedBackground = false

    // ------------------------------------------------------------ вход и выход

    fun enter() {
        if (_active.value) return
        // флаг ставим первым: tts.stop() вызывает onDone, и CommandCenter не должен взводить свой микрофон
        _active.value = true
        _mood.value = app.v6.mood()
        _profanity.value = app.v6.allowProfanity()
        _muted.value = false
        _userPartial.value = ""
        _userFinal.value = ""
        _assistantText.value = ""
        _errorMessage.value = null
        emptyCycles = 0
        app.tts.stop()
        app.tts.onQueueEmpty = { scope.launch { onSpeechDrained() } }
        val wasListening = pauseBackground()
        startLevelLoop()
        if (!app.v6.active()) {
            _state.value = LiveDialogState.IDLE
            return
        }
        // фоновой службе нужно мгновение, чтобы отпустить микрофон
        if (wasListening) scheduleListen(350L) else startListening()
    }

    fun exit() {
        if (!_active.value) return
        stopReply()
        _listenSession.value = 0
        levelJob?.cancel()
        app.tts.onQueueEmpty = null
        _state.value = LiveDialogState.IDLE
        _rmsLevel.value = 0f
        VoiceDuck.release(0L)
        resumeBackground()
        _active.value = false
    }

    // ------------------------------------------------------------ управление

    /** Barge-in: обрывает ответ и сразу слушает. */
    fun interrupt() {
        if (!_active.value) return
        stopReply()
        emptyCycles = 0
        VoiceDuck.release(0L)
        startListening()
    }

    fun pause() {
        if (!_active.value) return
        stopReply()
        _listenSession.value = 0
        _userPartial.value = ""
        _rmsLevel.value = 0f
        _state.value = LiveDialogState.PAUSED
        VoiceDuck.release(0L)
    }

    fun resume() {
        if (!_active.value) return
        _muted.value = false
        _errorMessage.value = null
        emptyCycles = 0
        pauseBackground()
        startListening()
    }

    fun toggleMute() {
        if (!_active.value) return
        val mute = !_muted.value
        _muted.value = mute
        if (mute) {
            // ответ договариваем, закрывается только микрофон
            if (_state.value == LiveDialogState.LISTENING) {
                nextJob?.cancel()
                _listenSession.value = 0
                _userPartial.value = ""
                _rmsLevel.value = 0f
                _state.value = LiveDialogState.MUTED
            }
        } else if (_state.value == LiveDialogState.MUTED) {
            emptyCycles = 0
            startListening()
        }
    }

    fun onRingTap() {
        when (_state.value) {
            LiveDialogState.SPEAKING, LiveDialogState.THINKING -> interrupt()
            LiveDialogState.PAUSED, LiveDialogState.MUTED, LiveDialogState.ERROR -> resume()
            LiveDialogState.IDLE -> if (app.v6.active()) resume()
            LiveDialogState.LISTENING -> Unit
        }
    }

    /** Повторное нажатие на выбранный характер возвращает «Авто». */
    fun setMood(value: Mood) {
        val next = if (_mood.value == value) Mood.AUTO else value
        app.v6.setMood(next)
        _mood.value = next
    }

    fun toggleProfanity() {
        val next = !app.v6.allowProfanity()
        app.v6.setAllowProfanity(next)
        _profanity.value = next
    }

    /** Приложение ушло с экрана: не слушаем и отдаём микрофон фону. */
    fun onBackground() {
        if (!_active.value) return
        pause()
        resumeBackground()
    }

    fun onForeground() {
        if (_active.value) pauseBackground()
    }

    // ------------------------------------------------------------ распознавание

    fun onPartial(session: Int, text: String) {
        if (session != _listenSession.value) return
        _userPartial.value = text
    }

    fun onRms(session: Int, rmsDb: Float) {
        if (session != _listenSession.value) return
        val target = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
        _rmsLevel.value += (target - _rmsLevel.value) * 0.45f
    }

    fun onResult(session: Int, text: String) {
        if (session != _listenSession.value) return
        _listenSession.value = 0
        _rmsLevel.value = 0f
        emptyCycles = 0
        answer(text.trim())
    }

    fun onError(session: Int, message: String) {
        if (session != _listenSession.value) return
        _listenSession.value = 0
        _userPartial.value = ""
        _rmsLevel.value = 0f
        if (message !in QUIET_ERRORS) {
            _errorMessage.value = message
            _state.value = LiveDialogState.ERROR
            VoiceDuck.release(0L)
            return
        }
        emptyCycles++
        if (emptyCycles >= MAX_EMPTY) {
            _state.value = LiveDialogState.PAUSED
            VoiceDuck.release(0L)
        } else {
            // занятому распознавателю ColorOS нужно больше времени
            val busy = message == speechErrorText(android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY) ||
                message == speechErrorText(android.speech.SpeechRecognizer.ERROR_CLIENT)
            scheduleListen(if (busy) 700L else 450L)
        }
    }

    private fun scheduleListen(delayMs: Long) {
        nextJob?.cancel()
        _state.value = LiveDialogState.LISTENING
        nextJob = scope.launch {
            delay(delayMs)
            startListening()
        }
    }

    private fun startListening() {
        nextJob?.cancel()
        if (!_active.value) return
        _userPartial.value = ""
        _rmsLevel.value = 0f
        if (!app.v6.active()) {
            _state.value = LiveDialogState.IDLE
            return
        }
        if (_muted.value) {
            _listenSession.value = 0
            _state.value = LiveDialogState.MUTED
            return
        }
        _errorMessage.value = null
        _state.value = LiveDialogState.LISTENING
        _listenSession.value = ++sessionCounter
    }

    // ------------------------------------------------------------ ответ

    private fun answer(text: String) {
        if (text.isEmpty()) {
            startListening()
            return
        }
        stopReply()
        _userPartial.value = ""
        _userFinal.value = text
        _assistantText.value = ""
        _state.value = LiveDialogState.THINKING
        app.chat.add("user", text)
        val myTurn = synchronized(lock) {
            reply.setLength(0)
            replySaved = false
            streamDone = false
            ++turn
        }
        replyJob = scope.launch {
            try {
                val history = JarvisBrain.normalizeTurns(
                    app.chat.recent(16)
                        .filter { it.role == "user" || it.role == "assistant" }
                        .map { ChatTurn(it.role, it.text.take(1200)) }
                )
                val full = withContext(Dispatchers.IO) { stream(myTurn, text, history) }
                saveReply()
                MemoryManager.onExchange(app, text, full)
                streamDone = true
                awaitSilence()
                finishTurn(myTurn)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (myTurn != turn) return@launch
                streamDone = true
                if (reply.isNotEmpty()) {
                    // часть уже прозвучала: дослушиваем и продолжаем разговор
                    saveReply()
                    awaitSilence()
                    finishTurn(myTurn)
                } else {
                    _errorMessage.value = e.message ?: "Не удалось получить ответ."
                    _state.value = LiveDialogState.ERROR
                    VoiceDuck.release(0L)
                }
            }
        }
    }

    /** Выполняется на IO. */
    private suspend fun stream(myTurn: Int, text: String, history: List<ChatTurn>): String {
        MemoryManager.importLegacy(app.prefs)
        val facts = MemoryManager.relevant(app, text, 8)
        val cfg = app.v6
        MemoryManager.seed(history.dropLast(1))
        val mood = PersonalityEngine.resolve(cfg, text)
        val today = SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.forLanguageTag("ru")).format(Date())
        val system = PersonalityEngine.liveSystemPrompt(app, cfg, mood, facts, today = today)
        val temperature = if (mood == Mood.DEBATE || mood == Mood.ROAST) 0.85 else 0.7
        val chunker = SentenceChunker { app.tts.enqueueSentence(it) }
        if (synchronized(lock) { myTurn != turn }) throw CancellationException()
        val full = JarvisBrain.streamLive(cfg, system, history, temperature = temperature) { piece ->
            synchronized(lock) {
                if (myTurn == turn) {
                    reply.append(piece)
                    _assistantText.value = reply.toString().trimStart()
                    chunker.feed(piece)
                }
            }
        }
        synchronized(lock) { if (myTurn == turn) chunker.flush() }
        return full
    }

    private fun saveReply() {
        val text = synchronized(lock) {
            if (replySaved) return
            replySaved = true
            reply.toString().trim()
        }
        if (text.isNotEmpty()) app.chat.add("assistant", text)
    }

    /** Страховка на случай, если колбэк конца очереди не пришёл. */
    private suspend fun awaitSilence() {
        val deadline = System.currentTimeMillis() + SPEECH_LIMIT_MS
        while (app.tts.isSpeakingOrQueued() && System.currentTimeMillis() < deadline) delay(150)
        if (app.tts.isSpeakingOrQueued()) app.tts.stop()
    }

    private fun onSpeechDrained() {
        // очередь может опустеть посреди стрима: тогда ждём следующую фразу
        if (streamDone && !app.tts.isSpeakingOrQueued()) finishTurn(turn)
    }

    private fun finishTurn(myTurn: Int) {
        if (!_active.value || myTurn != turn) return
        val s = _state.value
        if (s != LiveDialogState.THINKING && s != LiveDialogState.SPEAKING) return
        IslandBus.voiceStop()
        // пауза, чтобы не услышать эхо собственного голоса
        if (_muted.value) {
            _state.value = LiveDialogState.MUTED
            VoiceDuck.release(300L)
        } else {
            scheduleListen(450L)
        }
    }

    private fun stopReply() {
        synchronized(lock) { turn++ }
        JarvisBrain.cancelActive()
        replyJob?.cancel()
        nextJob?.cancel()
        // перебитый ответ тоже остаётся в истории
        saveReply()
        streamDone = true
        app.tts.stop()
        IslandBus.voiceStop()
    }

    // ------------------------------------------------------------ амплитуда речи

    private fun startLevelLoop() {
        levelJob?.cancel()
        levelJob = scope.launch {
            var tick = 0
            while (true) {
                delay(50)
                tick++
                val s = _state.value
                if (s != LiveDialogState.THINKING && s != LiveDialogState.SPEAKING) continue
                if (!app.tts.speaking) continue
                _state.value = LiveDialogState.SPEAKING
                val real = IslandBus.voiceLevel
                // системный голос амплитуду не отдаёт: рисуем мягкое дыхание
                val target = if (app.tts.lastEngine == "edge" && real > 0.01f) {
                    real
                } else {
                    0.28f + 0.22f * abs(sin(tick * 0.37f)) * abs(sin(tick * 0.11f + 1f))
                }
                _rmsLevel.value += (target.coerceIn(0f, 1f) - _rmsLevel.value) * 0.5f
            }
        }
    }

    // ------------------------------------------------------------ фоновый микрофон

    private fun pauseBackground(): Boolean {
        if (!ListenHub.running || ListenHub.paused) return false
        pausedBackground = sendToListenService(ListenService.ACTION_PAUSE)
        return pausedBackground
    }

    private fun resumeBackground() {
        if (!pausedBackground) return
        pausedBackground = false
        if (ListenHub.running) sendToListenService(ListenService.ACTION_RESUME)
    }

    private fun sendToListenService(action: String): Boolean = try {
        app.startService(Intent(app, ListenService::class.java).setAction(action))
        true
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val MAX_EMPTY = 6
        const val SPEECH_LIMIT_MS = 90_000L

        // тишина и временная занятость распознавателя: перезапускаем без баннера
        val QUIET_ERRORS: Set<String> = setOf(
            speechErrorText(android.speech.SpeechRecognizer.ERROR_NO_MATCH),
            speechErrorText(android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT),
            speechErrorText(android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY),
            speechErrorText(android.speech.SpeechRecognizer.ERROR_CLIENT),
            "Речь не распознана. Повторите."
        )
    }
}
