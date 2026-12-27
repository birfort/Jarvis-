package com.jarvis.app.vm

import android.app.Application
import android.content.Intent
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.Brain
import com.jarvis.app.brain.LlmException
import com.jarvis.app.data.AppForeground
import com.jarvis.app.diag.Diagnostics
import com.jarvis.app.exec.DataSafe
import com.jarvis.app.exec.Scenarios
import com.jarvis.app.exec.SystemCore
import com.jarvis.app.listen.ListenHub
import com.jarvis.app.listen.ListenService
import com.jarvis.app.listen.ModelStore
import com.jarvis.app.model.AliasEntry
import com.jarvis.app.model.ChatMessage
import com.jarvis.app.model.DeviceReadings
import com.jarvis.app.model.DiagRow
import com.jarvis.app.model.FeedItem
import com.jarvis.app.model.LlmProvider
import com.jarvis.app.model.Note
import com.jarvis.app.model.OrbMode
import com.jarvis.app.model.SettingsPage
import com.jarvis.app.model.Tab
import com.jarvis.app.model.TaskUi
import com.jarvis.app.model.UndoUi
import com.jarvis.app.voice.ElevenLabs
import com.jarvis.app.voice.presetOf
import com.jarvis.app.wake.WakeMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class UiState(
    val tab: Tab = Tab.HOME,
    val page: SettingsPage = SettingsPage.ROOT,
    val onboardingDone: Boolean = false,
    val onboardStep: Int = 0,
    val feed: List<FeedItem> = emptyList(),
    val input: String = "",
    val busy: Boolean = false,
    val listening: Boolean = false,
    val partial: String = "",
    val voiceSession: Int = 0,
    val liveOpen: Boolean = false,
    val banner: String? = null,
    val provider: LlmProvider = LlmProvider.GEMINI,
    val modelDraft: String = LlmProvider.GEMINI.defaultModel,
    val hasKey: Boolean = false,
    val keyDraft: String = "",
    val showKey: Boolean = false,
    val ttsEnabled: Boolean = true,
    val notifyEnabled: Boolean = false,
    val readings: DeviceReadings = DeviceReadings(),
    val notes: List<Note> = emptyList(),
    val noteDraft: String = "",
    val undo: UndoUi? = null,
    val encryptionError: String? = null,
    val ttsStatus: String = "",
    val telegramStatus: String = "",
    val probeMessage: String? = null,
    val orb: OrbMode = OrbMode.IDLE,
    val level: Float = 0f,
    val statusLine: String = "Готов",
    val tasks: List<TaskUi> = emptyList(),
    val theme: String = "arc",
    val accent: Int = 0,
    val anim: String = "full",
    val font: Float = 1f,
    val density: String = "normal",
    val orbStyle: String = "hex",
    val orbPixel: String = "normal",
    val surface: String = "glass",
    val colorFlow: String = "gradient",
    val screenOn: Boolean = true,
    val bgRunning: Boolean = false,
    val modelReady: Boolean = false,
    val modelNote: String = "",
    val engine: String = "нет",
    val diag: List<DiagRow> = emptyList(),
    val whatsNew: Boolean = false,
    val aliases: List<AliasEntry> = emptyList(),
    val rate: Float = 0.92f,
    val pitch: Float = 0.86f,
    val preset: String = "classic",
    val voiceName: String = "",
    val voices: List<String> = emptyList(),
    val soundTheme: String = "scifi",
    val fx: Float = 0.55f,
    val vibe: Boolean = true,
    val brevity: String = "normal",
    val address: String = "neutral",
    val userName: String = "",
    val greeting: String = "",
    val dialog: Boolean = true,
    val sens: Float = 0.5f,
    val wakes: List<String> = emptyList(),
    val falseWakes: Int = 0,
    val undoSec: Int = 3,
    val readMsg: Boolean = false,
    val skipConfirm: Boolean = false,
    val steps: Int = 20,
    val economy: Boolean = false,
    val subtitles: Boolean = true,
    val sessionReqs: Int = 0,
    val elevenDraft: String = "",
    val hasEleven: Boolean = false,
    val elevenVoice: String = "",
    val elevenVoices: List<String> = emptyList(),
    val calibStep: Int = -1,
    val calibHeard: String = "",
    val download: Float = -1f,
    val agentLine: String = "",
    val blocked: String = "",
    val permAsk: String? = null,
    val agentLog: List<String> = emptyList(),
    val chat: List<ChatMessage> = emptyList(),
    val brainMode: String = "auto",
    val persona: String = "",
    val imageProvider: String = "gemini",
    val imageModel: String = "",
    val imageKeyDraft: String = "",
    val hasImageKey: Boolean = false,
    val enhancePrompt: Boolean = true
)

class JarvisViewModel(application: Application) : AndroidViewModel(application) {
    private val jarvis = application as JarvisApp
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    /** Снимок облачного профиля (profile / subscription / inventory / achievements / stats) после входа. */
    val cloudSnapshot: StateFlow<com.jarvis.app.cloud.UserCloudSnapshot?> = com.jarvis.app.cloud.CloudBridge.snapshot

    /** Вызывается из JarvisAuthGate, когда получен userId: подгружает данные через JarvisCloudManager. */
    fun onCloudUserReady(userId: String) {
        // Старый слой: Supa-сессия, снимок профиля, ачивки (com.jarvis.app.cloud.*)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { com.jarvis.app.cloud.CloudBridge.onAuthenticated(userId) }
        }
        // v10.1.0: profiles, item_catalog, user_inventory, market_listings, fame_quests,
        // fame_rewards, listening_history, orbits, access_requests
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { com.jarvis.app.v101.JarvisV101.loadInitialData(userId) }
        }
    }

    /** Облачный менеджер v10.1.0 (явный FQN, чтобы не конфликтовать с cloud.JarvisCloudManager). */
    val v101Cloud: com.jarvis.app.v101.JarvisCloudManager
        get() = com.jarvis.app.v101.JarvisV101.cloud
    private val sessions = AtomicInteger(0)

    init {
        val secure = jarvis.secure
        if (!jarvis.prefs.lookMigrated()) {
            jarvis.prefs.setOrbStyle("hex")
            jarvis.prefs.setSurfaceStyle("glass")
            jarvis.prefs.setColorFlow("gradient")
            jarvis.prefs.setVoicePreset("birfort")
            jarvis.prefs.setSpeechRate(0.96f)
            jarvis.prefs.setPitch(0.98f)
            jarvis.prefs.setLookMigrated()
            jarvis.tts.applyStyle()
        }
        val provider = secure.provider()
        _state.value = snapshot(provider)
        viewModelScope.launch(Dispatchers.IO) {
            val notes = jarvis.notes.all()
            val readings = jarvis.device.readings()
            val tts = jarvis.tts.status()
            _state.update { it.copy(notes = notes, readings = readings, ttsStatus = tts) }
        }
        viewModelScope.launch { jarvis.center.feed.collect { v -> _state.update { it.copy(feed = v) } } }
        viewModelScope.launch { jarvis.center.busy.collect { v -> _state.update { it.copy(busy = v) } } }
        viewModelScope.launch { jarvis.center.orb.collect { v -> _state.update { it.copy(orb = v) } } }
        viewModelScope.launch { jarvis.center.status.collect { v -> _state.update { it.copy(statusLine = v) } } }
        viewModelScope.launch { jarvis.center.level.collect { v -> _state.update { it.copy(level = v) } } }
        viewModelScope.launch { jarvis.center.undo.collect { v -> _state.update { it.copy(undo = v) } } }
        viewModelScope.launch { jarvis.center.tasks.collect { v -> _state.update { it.copy(tasks = v) } } }
        viewModelScope.launch { jarvis.center.agentLine.collect { v -> _state.update { it.copy(agentLine = v) } } }
        viewModelScope.launch { jarvis.center.banner.collect { v -> showBanner(v) } }
        viewModelScope.launch { jarvis.chat.messages.collect { v -> _state.update { it.copy(chat = v) } } }
        viewModelScope.launch { ModelStore.progress.collect { v -> _state.update { it.copy(download = v) } } }
        if (secure.onboardingDone()) jarvis.center.maybeGreet()
        refreshHub()
    }

    private fun snapshot(provider: LlmProvider): UiState {
        val p = jarvis.prefs
        val s = jarvis.secure
        return UiState(
            onboardingDone = s.onboardingDone(),
            provider = provider,
            modelDraft = s.model(provider),
            hasKey = s.hasKey(),
            ttsEnabled = s.ttsEnabled(),
            notifyEnabled = s.notifyEnabled(),
            encryptionError = s.encryptionError,
            telegramStatus = jarvis.gateway.statusText,
            theme = p.themeId(),
            accent = p.accentArgb(),
            anim = p.animMode(),
            font = p.fontScale(),
            density = p.density(),
            orbStyle = p.orbStyle(),
            orbPixel = p.orbPixel(),
            surface = p.surfaceStyle(),
            colorFlow = p.colorFlow(),
            whatsNew = p.seenVersion() < 700 && s.onboardingDone(),
            aliases = p.aliases(),
            rate = p.speechRate(),
            pitch = p.pitch(),
            preset = p.voicePreset(),
            voiceName = p.voiceName(),
            soundTheme = p.soundTheme(),
            fx = p.effectVolume(),
            vibe = p.vibration(),
            brevity = p.brevity(),
            address = p.addressMode(),
            userName = p.userName(),
            greeting = p.greeting(),
            dialog = p.dialogMode(),
            sens = p.wakeSensitivity(),
            wakes = p.personalWakes().toList(),
            falseWakes = p.falseWakes(),
            undoSec = p.undoSeconds(),
            readMsg = p.allowReadMessages(),
            skipConfirm = p.skipSendConfirm(),
            steps = p.maxAgentSteps(),
            economy = p.economy(),
            subtitles = p.subtitles(),
            sessionReqs = p.sessionRequests(),
            hasEleven = s.hasEleven(),
            elevenVoice = p.elevenVoice(),
            blocked = p.blockedExtra().joinToString(", "),
            modelReady = ModelStore.ready(getApplication()),
            modelNote = ListenHub.modelNote,
            engine = ListenHub.engine,
            bgRunning = ListenHub.running,
            chat = jarvis.chat.messages.value,
            brainMode = p.brainMode(),
            persona = p.persona(),
            imageProvider = p.imageProvider(),
            imageModel = p.imageModel().ifBlank {
                if (p.imageProvider() == "grok") com.jarvis.app.brain.ImageGen.GROK_MODEL else com.jarvis.app.brain.ImageGen.GEMINI_MODEL
            },
            hasImageKey = s.hasImageKey(),
            enhancePrompt = p.enhancePrompt()
        )
    }

    fun selectTab(tab: Tab) = _state.update { it.copy(tab = tab) }
    fun openPage(page: SettingsPage) {
        if (page == SettingsPage.DIAG) reloadDiag()
        if (page == SettingsPage.AGENT) {
            _state.update { it.copy(page = page, agentLog = com.jarvis.app.agent.AgentLog.read(getApplication()), telegramStatus = jarvis.gateway.statusText) }
        } else {
            _state.update { it.copy(page = page) }
        }
    }

    fun backPage() = _state.update { it.copy(page = SettingsPage.ROOT) }
    fun setInput(value: String) = _state.update { it.copy(input = value) }
    fun dismissBanner() = _state.update { it.copy(banner = null) }
    fun showBanner(text: String) = _state.update { it.copy(banner = text) }
    fun setScreen(on: Boolean) = _state.update { it.copy(screenOn = on) }
    fun consumePerm() = _state.update { it.copy(permAsk = null) }

    fun setOnboardStep(step: Int) = _state.update { it.copy(onboardStep = step.coerceIn(0, 8)) }
    fun finishOnboarding() {
        jarvis.secure.setOnboardingDone(true)
        com.jarvis.app.island.OverlayIslandService.start(jarvis) // onStart до онбординга сервис не запускал
        _state.update { it.copy(onboardingDone = true, tab = Tab.HOME, whatsNew = jarvis.prefs.seenVersion() < 700) }
        jarvis.center.maybeGreet()
    }

    fun dismissNews() {
        jarvis.prefs.setSeenVersion(700)
        _state.update { it.copy(whatsNew = false) }
    }

    fun submitFromField() {
        val text = _state.value.input.trim()
        if (text.isEmpty()) return
        submitText(text)
    }

    fun submitText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        _state.update { it.copy(input = "") }
        jarvis.center.submit(clean)
    }

    fun toggleMic() {
        if (_state.value.voiceSession > 0) stopListen() else startListen()
    }

    fun requestListenFromTile() {
        _state.update { it.copy(tab = Tab.HOME) }
        if (!_state.value.onboardingDone) {
            showBanner("Сначала завершите первый запуск или пропустите шаги.")
            return
        }
        startListen()
    }

    fun openLive() {
        val granted = getApplication<Application>().checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            _state.update { it.copy(permAsk = "mic", banner = "Нужен микрофон. Разрешите и нажмите Live ещё раз.") }
            return
        }
        // два SpeechRecognizer одновременно жить не должны
        stopListen()
        _state.update { it.copy(liveOpen = true) }
        jarvis.live.enter()
    }

    fun closeLive() {
        jarvis.live.exit()
        _state.update { it.copy(liveOpen = false) }
    }

    fun setupFromLive() {
        closeLive()
        selectTab(Tab.SETTINGS)
        openPage(SettingsPage.BRAIN)
    }

    override fun onCleared() {
        jarvis.live.exit()
        super.onCleared()
    }

    fun startListen() {
        if (_state.value.liveOpen) return
        val granted = getApplication<Application>().checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            _state.update { it.copy(permAsk = "mic", banner = "Нужен микрофон.") }
            return
        }
        val id = sessions.incrementAndGet()
        _state.update { it.copy(voiceSession = id, listening = true, partial = "", tab = Tab.HOME) }
    }

    fun stopListen() = _state.update { it.copy(voiceSession = 0, listening = false, partial = "") }

    fun onPartial(session: Int, text: String) {
        if (_state.value.voiceSession != session) return
        _state.update { it.copy(partial = text, listening = true) }
    }

    /** Реальная громкость микрофона для орба, со сглаживанием. */
    fun onRms(session: Int, rmsDb: Float) {
        if (_state.value.voiceSession != session) return
        val target = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
        _state.update { it.copy(level = it.level + (target - it.level) * 0.45f) }
    }

    fun onListening(session: Int, listening: Boolean) {
        if (_state.value.voiceSession != session) return
        _state.update { it.copy(listening = listening) }
    }

    fun onSpeechResult(session: Int, text: String) {
        if (_state.value.voiceSession != session) return
        val calib = _state.value.calibStep
        _state.update { it.copy(voiceSession = 0, listening = false, partial = "") }
        if (calib >= 0) {
            captureCalib(text)
            return
        }
        jarvis.center.submit(text)
    }

    fun onSpeechError(session: Int, message: String) {
        if (_state.value.voiceSession != session) return
        _state.update { it.copy(voiceSession = 0, listening = false, partial = "", banner = message) }
    }

    fun setProvider(provider: LlmProvider) {
        jarvis.secure.setProvider(provider)
        _state.update { it.copy(provider = provider, modelDraft = jarvis.secure.model(provider), probeMessage = null) }
    }

    fun setModelDraft(value: String) = _state.update { it.copy(modelDraft = value) }
    fun saveModel() {
        val provider = _state.value.provider
        val model = _state.value.modelDraft.trim().ifBlank { provider.defaultModel }
        jarvis.secure.setModel(provider, model)
        _state.update { it.copy(modelDraft = model, banner = "Модель сохранена: $model") }
    }

    fun setKeyDraft(value: String) = _state.update { it.copy(keyDraft = value) }
    fun toggleShowKey() = _state.update { it.copy(showKey = !it.showKey) }
    fun saveKey(): Boolean {
        if (jarvis.secure.encryptionError != null) {
            showBanner(jarvis.secure.encryptionError ?: "Хранилище недоступно")
            return false
        }
        val key = _state.value.keyDraft.trim()
        if (key.isEmpty()) {
            showBanner("Вставьте API-ключ.")
            return false
        }
        if (!jarvis.secure.setApiKey(key)) {
            showBanner("Ключ не сохранён.")
            return false
        }
        _state.update { it.copy(hasKey = true, keyDraft = "", showKey = false, banner = "Ключ в зашифрованном хранилище. В журнал он не пишется.") }
        return true
    }

    fun clearKey() {
        jarvis.secure.setApiKey("")
        _state.update { it.copy(hasKey = false, keyDraft = "", probeMessage = "Ключ удалён с устройства.") }
    }

    fun probeKey() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, probeMessage = "Проверяю ключ…") }
            try {
                val config = jarvis.secure.config()
                if (config.apiKey.isBlank()) {
                    _state.update { it.copy(probeMessage = "Сначала сохраните ключ.") }
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    Brain().let { com.jarvis.app.brain.LlmClient().complete(config, "Ответь одним словом: ок", "ок", 16) }
                }
                _state.update { it.copy(probeMessage = "Ключ принят провайдером.") }
            } catch (e: LlmException) {
                _state.update { it.copy(probeMessage = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(probeMessage = e.message ?: "Ошибка проверки.") }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun setTts(enabled: Boolean) {
        jarvis.secure.setTtsEnabled(enabled)
        _state.update { it.copy(ttsEnabled = enabled) }
    }

    fun setNotify(enabled: Boolean) {
        jarvis.secure.setNotifyEnabled(enabled)
        _state.update { it.copy(notifyEnabled = enabled) }
    }

    fun setNoteDraft(value: String) = _state.update { it.copy(noteDraft = value) }
    fun addNote() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = DataSafe.saveNote(jarvis.notes, _state.value.noteDraft)
            _state.update { it.copy(notes = jarvis.notes.all(), noteDraft = if (result.ok) "" else it.noteDraft, banner = result.message) }
        }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            jarvis.notes.delete(id)
            _state.update { it.copy(notes = jarvis.notes.all(), banner = "Заметка удалена.") }
        }
    }

    fun readClipboard() {
        val result = DataSafe.getClipboard(getApplication(), AppForeground.isForeground)
        jarvis.center.note(result.message, result.status)
    }

    fun setVolume(level: Int) = manual { SystemCore.setVolume(getApplication(), level) }
    fun setBrightness(level: Int) = manual { SystemCore.setBrightness(getApplication(), level) }
    fun toggleTorch() = manual { SystemCore.setFlashlight(getApplication(), !_state.value.readings.torch, jarvis.device) }
    fun openWifi() = manual { SystemCore.setWifi(getApplication(), _state.value.readings.wifiOn != true) }
    fun openBluetooth() = manual { SystemCore.setBluetooth(getApplication(), _state.value.readings.bluetoothOn != true) }
    fun runScenario(name: String) {
        val matched = Scenarios.match(name) ?: return
        manual { Scenarios.run(getApplication(), jarvis.device, matched) }
    }

    fun clearJournal() {
        viewModelScope.launch(Dispatchers.IO) {
            jarvis.journal.clear()
            jarvis.center.note("Журнал очищен. Он хранился только на этом телефоне.", "ok")
        }
    }

    fun cancelUndo() = jarvis.center.cancelUndo()
    fun cancelTask(id: Long) = jarvis.center.cancelTask(id)
    fun retryTask(id: Long) = jarvis.center.retryTask(id)

    fun refreshDevice() {
        viewModelScope.launch(Dispatchers.IO) {
            val readings = jarvis.device.readings()
            val notes = jarvis.notes.all()
            val tts = jarvis.tts.status()
            _state.update {
                it.copy(
                    readings = readings,
                    notes = notes,
                    ttsStatus = tts,
                    telegramStatus = jarvis.gateway.statusText,
                    sessionReqs = jarvis.prefs.sessionRequests()
                )
            }
        }
        refreshHub()
        reloadDiag()
    }

    fun setTheme(id: String) {
        jarvis.prefs.setThemeId(id)
        _state.update { it.copy(theme = id) }
    }

    fun setOrbStyle(id: String) {
        jarvis.prefs.setOrbStyle(id)
        _state.update { it.copy(orbStyle = id) }
    }

    fun setOrbPixel(id: String) {
        jarvis.prefs.setOrbPixel(id)
        _state.update { it.copy(orbPixel = id) }
    }

    fun setSurface(id: String) {
        jarvis.prefs.setSurfaceStyle(id)
        _state.update { it.copy(surface = jarvis.prefs.surfaceStyle()) }
    }

    fun setColorFlow(id: String) {
        jarvis.prefs.setColorFlow(id)
        _state.update { it.copy(colorFlow = jarvis.prefs.colorFlow()) }
    }

    fun applyCalmVoice() {
        applyPreset("birfort")
        val name = jarvis.tts.calmCandidate()
        if (name.isNullOrBlank()) {
            showBanner("Спокойного мужского голоса в системе нет. Откройте «Установить голоса» и скачайте русский или британский мужской. Голос из фильма вшить нельзя.")
            return
        }
        setVoiceName(name)
        jarvis.tts.preview()
        showBanner("Выбран системный голос. Если он всё ещё резкий — в настройках TTS скачайте сетьовой мужской.")
    }

    fun setAccent(argb: Int) {
        jarvis.prefs.setAccentArgb(argb)
        _state.update { it.copy(accent = argb) }
    }

    fun setAnim(mode: String) {
        jarvis.prefs.setAnimMode(mode)
        _state.update { it.copy(anim = mode) }
    }

    fun setFont(scale: Float) {
        jarvis.prefs.setFontScale(scale)
        _state.update { it.copy(font = scale) }
    }

    fun setDensity(mode: String) {
        jarvis.prefs.setDensity(mode)
        _state.update { it.copy(density = mode) }
    }

    fun playFx(name: String) {
        val event = when (name) {
            "activate" -> com.jarvis.app.voice.SoundEvent.ACTIVATE
            "error" -> com.jarvis.app.voice.SoundEvent.ERROR
            else -> com.jarvis.app.voice.SoundEvent.SUCCESS
        }
        jarvis.sounds.play(event)
    }

    fun stopChat() = jarvis.center.stopRequest()
    fun retryChat() = jarvis.center.retryChat()
    fun clearChat() = jarvis.chat.clear()
    fun speakText(text: String) {
        if (text.isBlank()) return
        jarvis.tts.speak(text.take(700))
    }

    fun setBrainMode(mode: String) {
        jarvis.prefs.setBrainMode(mode)
        _state.update { it.copy(brainMode = jarvis.prefs.brainMode()) }
    }

    fun setPersona(value: String) {
        jarvis.prefs.setPersona(value)
        _state.update { it.copy(persona = value) }
    }

    fun setImageProvider(id: String) {
        jarvis.prefs.setImageProvider(id)
        val model = if (id == "grok") com.jarvis.app.brain.ImageGen.GROK_MODEL else com.jarvis.app.brain.ImageGen.GEMINI_MODEL
        jarvis.prefs.setImageModel(model)
        _state.update { it.copy(imageProvider = jarvis.prefs.imageProvider(), imageModel = model) }
    }

    fun setImageModel(value: String) = _state.update { it.copy(imageModel = value) }
    fun saveImageModel() {
        jarvis.prefs.setImageModel(_state.value.imageModel)
        showBanner("Модель картинок сохранена.")
    }

    fun setImageKeyDraft(value: String) = _state.update { it.copy(imageKeyDraft = value) }
    fun saveImageKey() {
        val ok = jarvis.secure.setImageKey(_state.value.imageKeyDraft)
        _state.update { it.copy(hasImageKey = jarvis.secure.hasImageKey(), imageKeyDraft = if (ok) "" else it.imageKeyDraft) }
        showBanner(if (ok) "Ключ картинок сохранён в зашифрованном хранилище." else "Не удалось сохранить ключ.")
    }

    fun clearImageKey() {
        jarvis.secure.setImageKey("")
        _state.update { it.copy(hasImageKey = false, imageKeyDraft = "") }
    }

    fun setEnhance(on: Boolean) {
        jarvis.prefs.setEnhancePrompt(on)
        _state.update { it.copy(enhancePrompt = on) }
    }

    fun clearImages() {
        jarvis.chat.clearImages()
        showBanner("Файлы картинок удалены с телефона.")
    }

    fun applyPreset(name: String) {
        val pair = presetOf(name)
        jarvis.prefs.setVoicePreset(name)
        jarvis.prefs.setSpeechRate(pair.first)
        jarvis.prefs.setPitch(pair.second)
        jarvis.tts.applyStyle()
        _state.update { it.copy(preset = name, rate = pair.first, pitch = pair.second) }
    }

    fun setRate(value: Float) {
        jarvis.prefs.setSpeechRate(value)
        jarvis.tts.applyStyle()
        _state.update { it.copy(rate = value) }
    }

    fun setPitch(value: Float) {
        jarvis.prefs.setPitch(value)
        jarvis.tts.applyStyle()
        _state.update { it.copy(pitch = value) }
    }

    fun setVoiceName(name: String) {
        val raw = name.substringBefore(" ·")
        jarvis.prefs.setVoiceName(raw)
        jarvis.tts.applyStyle()
        _state.update { it.copy(voiceName = raw) }
    }

    fun previewVoice() = jarvis.tts.preview()
    fun refreshVoices() {
        viewModelScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(200)
            val list = jarvis.tts.russianVoices()
            _state.update { it.copy(voices = list, ttsStatus = jarvis.tts.status()) }
        }
    }

    fun openTtsSettings() {
        val ctx = getApplication<Application>()
        val intents = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
        )
        for (intent in intents) {
            try {
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
        showBanner("Не нашёл экран голосов. Откройте настройки системы, раздел «Текст в речь».")
    }

    fun setSoundTheme(value: String) {
        jarvis.prefs.setSoundTheme(value)
        _state.update { it.copy(soundTheme = value) }
        jarvis.sounds.play(com.jarvis.app.voice.SoundEvent.SUCCESS)
    }

    fun setFx(value: Float) {
        jarvis.prefs.setEffectVolume(value)
        _state.update { it.copy(fx = value) }
    }

    fun setVibe(value: Boolean) {
        jarvis.prefs.setVibration(value)
        _state.update { it.copy(vibe = value) }
    }

    fun setCustomSound(event: String, uri: String) {
        jarvis.prefs.setCustomSound(event, uri)
        showBanner(if (uri.isBlank()) "Свой звук сброшен." else "Свой звук для «$event» сохранён.")
    }

    fun setBrevity(value: String) {
        jarvis.prefs.setBrevity(value)
        _state.update { it.copy(brevity = value) }
    }

    fun setAddress(value: String) {
        jarvis.prefs.setAddressMode(value)
        _state.update { it.copy(address = value) }
    }

    fun setUserName(value: String) {
        jarvis.prefs.setUserName(value)
        _state.update { it.copy(userName = value) }
    }

    fun setGreeting(value: String) {
        jarvis.prefs.setGreeting(value)
        _state.update { it.copy(greeting = value) }
    }

    fun setDialog(value: Boolean) {
        jarvis.prefs.setDialogMode(value)
        _state.update { it.copy(dialog = value) }
    }

    fun setSens(value: Float) {
        jarvis.prefs.setWakeSensitivity(value)
        _state.update { it.copy(sens = value) }
    }

    fun setUndoSec(value: Int) {
        jarvis.prefs.setUndoSeconds(value)
        _state.update { it.copy(undoSec = value) }
    }

    fun setReadMsg(value: Boolean) {
        jarvis.prefs.setAllowReadMessages(value)
        _state.update { it.copy(readMsg = value) }
    }

    fun setSkipConfirm(value: Boolean) {
        jarvis.prefs.setSkipSendConfirm(value)
        _state.update { it.copy(skipConfirm = value, banner = if (value) "Подтверждение отправки выключено. Это отдельный риск." else "Перед отправкой снова будет пауза.") }
    }

    fun setSteps(value: Int) {
        jarvis.prefs.setMaxAgentSteps(value)
        _state.update { it.copy(steps = value) }
    }

    fun setEconomy(value: Boolean) {
        jarvis.prefs.setEconomy(value)
        _state.update { it.copy(economy = value) }
    }

    fun setSubtitles(value: Boolean) {
        jarvis.prefs.setSubtitles(value)
        _state.update { it.copy(subtitles = value) }
    }

    fun setElevenDraft(value: String) = _state.update { it.copy(elevenDraft = value) }
    fun saveEleven() {
        val ok = jarvis.secure.setElevenKey(_state.value.elevenDraft)
        _state.update { it.copy(hasEleven = jarvis.secure.hasEleven(), elevenDraft = "", banner = if (ok) "Ключ ElevenLabs сохранён локально." else "Не сохранил ключ.") }
    }

    fun clearEleven() {
        jarvis.secure.setElevenKey("")
        jarvis.prefs.setElevenVoice("")
        _state.update { it.copy(hasEleven = false, elevenVoice = "", elevenVoices = emptyList(), banner = "Облачный голос выключен.") }
    }

    fun loadElevenVoices() {
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { ElevenLabs.voices(jarvis.secure.elevenKey()) }
                _state.update { it.copy(elevenVoices = list.map { p -> p.first + "\t" + p.second }, banner = "Голосов: ${list.size}") }
            } catch (e: Exception) {
                showBanner(e.message ?: "Не получил список ElevenLabs. Озвучка останется системной.")
            }
        }
    }

    fun setElevenVoice(id: String) {
        jarvis.prefs.setElevenVoice(id)
        _state.update { it.copy(elevenVoice = id) }
        jarvis.tts.preview()
    }

    fun toggleBackground() {
        if (ListenHub.running) {
            ListenService.stop(getApplication())
            showBanner("Фон остановлен. Микрофон больше не слушает.")
        } else startBackgroundFromUser()
        refreshHub()
    }

    fun startBackgroundFromUser() {
        val err = ListenService.start(getApplication())
        showBanner(err ?: "Фон включён. Пока микрофон слушает, это видно в уведомлении.")
        refreshHub()
    }

    fun downloadModel() {
        viewModelScope.launch {
            val msg = ModelStore.download(getApplication())
            _state.update { it.copy(banner = msg, modelReady = ModelStore.ready(getApplication()), modelNote = ListenHub.modelNote) }
        }
    }

    fun startCalib() {
        _state.update { it.copy(calibStep = 0, calibHeard = "Скажите «Джарвис». Это подстройка текста, не слепок голоса.", page = SettingsPage.WAKE) }
        startListen()
    }

    fun cancelCalib() = _state.update { it.copy(calibStep = -1) }

    private fun captureCalib(text: String) {
        val step = _state.value.calibStep
        val token = text.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        val known = WakeMatcher.canonical.any { WakeMatcher.levenshtein(WakeMatcher.norm(it), WakeMatcher.norm(token)) <= 2 }
        val next = jarvis.prefs.personalWakes().toMutableSet()
        if (token.isNotBlank()) next += token
        jarvis.prefs.setPersonalWakes(next)
        val heard = "Шаг ${step + 1}/5: распознаватель услышал «$token»." + if (!known) " Похоже не на «Джарвис», но я запомнил, как он это пишет." else " Добавил в личный список."
        if (step >= 4) {
            _state.update { it.copy(calibStep = -1, calibHeard = heard, wakes = next.toList(), banner = "Калибровка готова. Это не биометрия.") }
        } else {
            _state.update { it.copy(calibStep = step + 1, calibHeard = heard, wakes = next.toList()) }
            startListen()
        }
    }

    fun resetFalse() {
        jarvis.prefs.setFalseWakes(0)
        _state.update { it.copy(falseWakes = 0) }
    }

    fun addAlias(kind: String, alias: String, value: String) {
        if (alias.isBlank() || value.isBlank()) return
        val list = jarvis.prefs.aliases().filterNot { it.kind == kind && it.alias.equals(alias, true) } + AliasEntry(kind, alias.trim(), value.trim())
        jarvis.prefs.setAliases(list)
        _state.update { it.copy(aliases = list) }
    }

    fun removeAlias(item: AliasEntry) {
        val list = jarvis.prefs.aliases().filterNot { it == item }
        jarvis.prefs.setAliases(list)
        _state.update { it.copy(aliases = list) }
    }

    fun exportRaw(): String = jarvis.prefs.exportJson()
    fun importRaw(raw: String) {
        val msg = try {
            jarvis.prefs.importJson(raw)
        } catch (e: Exception) {
            "Файл не подошёл: ${e.message ?: "ошибка"}"
        }
        _state.value = snapshot(jarvis.secure.provider()).copy(
            banner = msg,
            feed = jarvis.center.feed.value,
            tasks = _state.value.tasks,
            onboardingDone = true
        )
    }

    fun resetPrefs() {
        jarvis.prefs.resetAll()
        _state.value = snapshot(jarvis.secure.provider()).copy(banner = "Настройки сброшены. Ключи ИИ не трогал.", onboardingDone = jarvis.secure.onboardingDone())
    }

    fun setBlocked(raw: String) {
        val set = raw.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        jarvis.prefs.setBlockedExtra(set)
        _state.update { it.copy(blocked = raw) }
    }

    fun clearAgentLog() {
        com.jarvis.app.agent.AgentLog.clear(getApplication())
        _state.update { it.copy(agentLog = emptyList(), banner = "Журнал агента очищен.") }
    }

    fun reloadDiag() {
        val rows = Diagnostics.collect(
            getApplication(),
            jarvis.secure,
            ModelStore.ready(getApplication()),
            ListenHub.modelNote,
            ListenHub.running
        )
        _state.update { it.copy(diag = rows, falseWakes = jarvis.prefs.falseWakes(), sessionReqs = jarvis.prefs.sessionRequests()) }
    }

    fun fix(id: String) {
        val ctx = getApplication<Application>()
        when (id) {
            "mic" -> _state.update { it.copy(permAsk = "mic") }
            "cam" -> _state.update { it.copy(permAsk = "cam") }
            "notif" -> if (android.os.Build.VERSION.SDK_INT >= 33) _state.update { it.copy(permAsk = "notif") } else open(Diagnostics.appDetails(ctx))
            "write" -> open(SystemCore.writeSettingsIntent(ctx))
            "overlay" -> open(Diagnostics.overlayIntent(ctx))
            "a11y" -> open(Diagnostics.accessibilityIntent())
            "battery" -> open(Diagnostics.batteryIntent(ctx))
            "net" -> open(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "key" -> openPage(SettingsPage.BRAIN)
            "model" -> downloadModel()
            "svc" -> startBackgroundFromUser()
            else -> open(Diagnostics.appDetails(ctx))
        }
    }

    private fun open(intent: Intent) {
        try {
            getApplication<Application>().startActivity(intent)
        } catch (e: Exception) {
            showBanner("Не открыл системный экран: ${e.message ?: "запрещено"}")
        }
    }

    private fun manual(block: () -> com.jarvis.app.model.ModuleResult) {
        val result = block()
        jarvis.center.note(result.message, result.status)
        refreshDevice()
    }

    private fun refreshHub() {
        ModelStore.ready(getApplication())
        _state.update {
            it.copy(
                bgRunning = ListenHub.running,
                modelReady = ListenHub.modelReady,
                modelNote = ListenHub.modelNote,
                engine = ListenHub.engine,
                statusLine = if (it.statusLine == "Готов" && ListenHub.running) "Слушаю «Бирфорт»…" else it.statusLine
            )
        }
    }
}
