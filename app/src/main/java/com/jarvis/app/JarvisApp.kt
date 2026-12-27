package com.jarvis.app

import android.app.Application
import com.jarvis.app.brain.V6Config
import com.jarvis.app.data.ChatStore
import com.jarvis.app.memory.MemoryManager
import com.jarvis.app.data.DeviceState
import com.jarvis.app.data.JournalStore
import com.jarvis.app.data.NotesStore
import com.jarvis.app.data.SecureStore
import com.jarvis.app.data.UserPrefs
import com.jarvis.app.runtime.CommandCenter
import com.jarvis.app.telegram.TelegramGateway
import com.jarvis.app.telegram.UiTelegramGateway
import com.jarvis.app.voice.JarvisTts
import com.jarvis.app.voice.SoundFx

class JarvisApp : Application() {
    lateinit var secure: SecureStore
        private set
    lateinit var prefs: UserPrefs
        private set
    lateinit var notes: NotesStore
        private set
    lateinit var journal: JournalStore
        private set
    lateinit var chat: ChatStore
        private set
    lateinit var device: DeviceState
        private set
    lateinit var gateway: TelegramGateway
        private set
    lateinit var tts: JarvisTts
        private set
    lateinit var sounds: SoundFx
        private set
    lateinit var center: CommandCenter
        private set
    lateinit var v6: V6Config
        private set

    val live: com.jarvis.app.runtime.LiveDialogController by lazy { com.jarvis.app.runtime.LiveDialogController(this) }

    fun stopFromOutside() {
        if (::center.isInitialized) center.stopAll()
    }

    override fun onCreate() {
        super.onCreate()
        CrashInfo.install(this)
        secure = SecureStore(this)
        prefs = UserPrefs(this)
        try {
            if (CrashInfo.recent(this, 10 * 60_000L) >= 2) CrashInfo.enterSafeMode(this, prefs)
        } catch (_: Exception) {
        }
        v6 = V6Config(this)
        MemoryManager.init(this)
        notes = NotesStore(this)
        journal = JournalStore(this)
        chat = ChatStore(this)
        device = DeviceState(this)
        device.start()
        tts = JarvisTts(this)
        sounds = SoundFx(this)
        center = CommandCenter(this)
        gateway = UiTelegramGateway(this)
        center.attach()
        com.jarvis.app.media.MediaTools.register(this)
        com.jarvis.app.agent.UiAgentTool.register(this)
        com.jarvis.app.business.BusinessAssistant.register(this)
        com.jarvis.app.site.SiteBuilderEngine.register(this)
        Thread { runCatching { com.jarvis.app.site.V6Worker.schedule(this@JarvisApp) } }.start()
        com.jarvis.app.bip.BipOverlayService.start(this)
        try {
            if (secure.onboardingDone()) com.jarvis.app.island.OverlayIslandService.start(this)
        } catch (_: Exception) {
        }
        // v8.0
        com.jarvis.app.v8.PowerGate.init(this)
        com.jarvis.app.v8.FeedbackProfile.init(this)
        com.jarvis.app.v8.MacroLog.init(this)
        com.jarvis.app.v8.Profiles.init(this)
        Thread { runCatching { com.jarvis.app.island.IslandWatchdogWorker.schedule(this@JarvisApp) } }.start()
        // Этап 2: облако Supabase — только локальная инициализация; сессия стартует после входа
        try {
            com.jarvis.app.cloud.Cloud.init(this)
        } catch (_: Exception) {
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        com.jarvis.app.v8.BitmapCache.onTrim(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        com.jarvis.app.v8.BitmapCache.clear()
    }
}
