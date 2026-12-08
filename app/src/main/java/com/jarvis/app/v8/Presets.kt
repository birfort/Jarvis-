package com.jarvis.app.v8

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.jarvis.app.JarvisApp
import com.jarvis.app.bip.BipEmotion
import com.jarvis.app.bip.BipHost
import com.jarvis.app.bip.BipPrefs
import com.jarvis.app.island.Dimmer
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.IslandPrefs
import com.jarvis.app.island.RoadMode
import org.json.JSONObject

/**
 * 4 системных пресета в 1 тап. Повторный тап выключает пресет и возвращает прежние настройки.
 * Всё меняется через настройки Острова (IslandPrefs), поэтому пресеты переживают перезапуск.
 */
object Presets {
    class Info(val id: String, val title: String, val blurb: String)

    val list = listOf(
        Info("game", "Игровой режим", "Остров в «Стелс», без всплывашек, Бип уходит к краю экрана"),
        Info("night", "Ночной режим", "Мягкое затемнение, беззвучный режим, Бип засыпает, ИИ-проверки на паузе"),
        Info("music", "Музыкальный вайб", "Плеер, «Аудио-спектр» в Острове, Бип в ритме музыки"),
        Info("road", "В дороге", "Режим дороги: авточтение сообщений голосом и крупные кнопки в Острове")
    )

    private val main = Handler(Looper.getMainLooper())
    private const val KEY_ACTIVE = "preset_active"
    private const val KEY_SNAP = "preset_snapshot"
    private const val LONG_MS = 12L * 3600_000L

    private val aliases = mapOf(
        "игровой" to "game", "игра" to "game", "game" to "game", "стелс" to "game",
        "ночной" to "night", "ночь" to "night", "night" to "night", "сон" to "night",
        "музыка" to "music", "музыкальный" to "music", "вайб" to "music", "music" to "music",
        "дорога" to "road", "дороге" to "road", "road" to "road", "в_дороге" to "road"
    )

    fun resolve(raw: String): String? {
        val k = raw.trim().lowercase().replace(' ', '_').replace('ё', 'е')
        return aliases[k] ?: list.firstOrNull { it.id == k }?.id
    }

    fun active(app: JarvisApp): String = app.prefs.rawString(KEY_ACTIVE, "")

    /** Голосовое «игровой режим» и подобные фразы. */
    fun matchPhrase(raw: String): String? {
        val s = raw.trim().lowercase().replace('ё', 'е').trimEnd('.', '!', '?')
        val m = Regex("""^(?:включи|запусти|активируй|поставь)?\s*(?:режим\s+)?(игровой|ночной|музыкальный вайб|музыкальный|вайб|в дороге|дорога)(?:\s+режим)?$""").matchEntire(s)
            ?: return null
        return resolve(m.groupValues[1].replace("музыкальный вайб", "музыка").replace("в дороге", "дорога"))
    }

    fun toggle(app: JarvisApp, id: String) {
        if (active(app) == id) deactivate(app) else activate(app, id)
    }

    /** true, если пресет известен. Безопасно вызывать из любого потока. */
    fun activate(app: JarvisApp, rawId: String): Boolean {
        val id = resolve(rawId) ?: return false
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { activate(app, id) }
            return true
        }
        if (active(app).isNotBlank()) restore(app)
        val snap = JSONObject()
        when (id) {
            "game" -> {
                island(app, snap, mapOf("stealth" to true, "blockPopups" to true))
                snap.put("pocket", enterPocket())
            }
            "night" -> {
                island(app, snap, mapOf("aiPause" to true))
                snap.put("dim", Dimmer.isOn())
                Dimmer.set(app, true, 0x66)
                silence(app, snap)
                BipHost.react(BipEmotion.SLEEPY, LONG_MS)
                BipHost.avatarView()?.sleeping = true
            }
            "music" -> {
                island(app, snap, mapOf("spectrum" to true, "spectrumRing" to true, "bassPulse" to true, "waveStyle" to "bars", "aura" to true))
                BipHost.react(BipEmotion.VIBE_MUSIC, LONG_MS)
                startPlayer(app)
            }
            "road" -> {
                island(app, snap, mapOf("roadManual" to true, "roadRead" to true, "bigBtn" to true))
                RoadMode.sync(app)
            }
        }
        app.prefs.setRawString(KEY_SNAP, snap.toString())
        app.prefs.setRawString(KEY_ACTIVE, id)
        IslandApi.note(list.first { it.id == id }.title, "Включён. Ещё раз — выключить.", 2500L)
        FeedbackProfile.fire(FeedbackProfile.Event.MACRO)
        return true
    }

    fun deactivate(app: JarvisApp) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { deactivate(app) }
            return
        }
        val id = active(app)
        if (id.isBlank()) return
        restore(app)
        IslandApi.note(list.firstOrNull { it.id == id }?.title ?: "Пресет", "Выключен.", 2000L)
    }

    private fun restore(app: JarvisApp) {
        val id = active(app)
        val snap = try {
            JSONObject(app.prefs.rawString(KEY_SNAP, "{}"))
        } catch (_: Exception) {
            JSONObject()
        }
        val prev = snap.optJSONObject("island")
        if (prev != null) {
            val back = HashMap<String, Any>()
            for (k in prev.keys()) back[k] = prev.get(k)
            IslandPrefs.setAll(app, back, refresh = true)
        }
        when (id) {
            "game" -> if (snap.optBoolean("pocket", false)) BipHost.exitPocket()
            "night" -> {
                if (!snap.optBoolean("dim", false)) Dimmer.set(app, false)
                unsilence(app, snap)
                BipHost.react(BipEmotion.NEUTRAL, 1L)
                BipHost.avatarView()?.sleeping = false
            }
            "music" -> BipHost.react(BipEmotion.NEUTRAL, 1L)
            "road" -> RoadMode.sync(app)
        }
        app.prefs.setRawString(KEY_ACTIVE, "")
        app.prefs.setRawString(KEY_SNAP, "{}")
    }

    /** Сохраняет старые значения ключей и ставит новые. */
    private fun island(app: JarvisApp, snap: JSONObject, values: Map<String, Any>) {
        IslandPrefs.ensureLoaded(app)
        val old = JSONObject()
        for ((k, _) in values) {
            val d = IslandPrefs.defaults[k]
            old.put(
                k,
                when (d) {
                    is Boolean -> IslandPrefs.b(k)
                    is String -> IslandPrefs.s(k)
                    is Int -> IslandPrefs.i(k)
                    else -> IslandPrefs.f(k)
                }
            )
        }
        snap.put("island", old)
        IslandPrefs.setAll(app, values, refresh = true)
    }

    private fun enterPocket(): Boolean {
        val a = BipHost.ctx() ?: return false
        if (!BipHost.started || BipHost.isPocketMode || BipHost.inIsland) return false
        BipHost.enterPocket(BipPrefs.side(a))
        return true
    }

    private fun silence(app: JarvisApp, snap: JSONObject) {
        try {
            val nm = app.getSystemService(NotificationManager::class.java)
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (nm.isNotificationPolicyAccessGranted) {
                snap.put("filter", nm.currentInterruptionFilter)
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
            } else {
                snap.put("ringer", am.ringerMode)
                am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                IslandApi.note("Ночной режим", "Для полной тишины разрешите доступ к «Не беспокоить».", 3500L)
            }
        } catch (_: Exception) {
        }
    }

    private fun unsilence(app: JarvisApp, snap: JSONObject) {
        try {
            val nm = app.getSystemService(NotificationManager::class.java)
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (snap.has("filter") && nm.isNotificationPolicyAccessGranted) {
                nm.setInterruptionFilter(snap.optInt("filter", NotificationManager.INTERRUPTION_FILTER_ALL))
            } else if (snap.has("ringer")) {
                am.ringerMode = snap.optInt("ringer", AudioManager.RINGER_MODE_NORMAL)
            }
        } catch (_: Exception) {
        }
    }

    private val players = listOf("com.spotify.music", "ru.yandex.music", "com.google.android.apps.youtube.music")

    /** Если музыка уже играет — не трогаем. Иначе открываем первый установленный плеер. */
    private fun startPlayer(app: JarvisApp) {
        try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.isMusicActive) return
            for (pkg in players) {
                val intent = app.packageManager.getLaunchIntentForPackage(pkg) ?: continue
                app.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
            IslandApi.note("Музыкальный вайб", "Плеер не найден — включите музыку сами.", 3000L)
        } catch (_: Exception) {
        }
    }
}
