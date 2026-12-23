package com.jarvis.app.cloud

import android.content.Context
import android.os.SystemClock
import com.jarvis.app.ui.dotify.FameCipherEngine
import com.jarvis.app.ui.dotify.TasteStatsTracker
import com.jarvis.app.ui.dotify.YearRecapStore
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Тонкая связка старого слоя (Cloud / Supa / FameCipherEngine / TasteStatsTracker)
 * с JarvisCloudManager. Логику менеджера не дублирует: только делегирует.
 *
 *  - один экземпляр JarvisCloudManager на процесс;
 *  - после входа отдаёт токены supabase-kt в Supa (единая сессия, без второго refresh);
 *  - держит снимок пользователя (loadFullUserSnapshot);
 *  - раз в минуту (после прослушивания) пушит прогресс ачивок и статистику вкуса.
 *
 * Награды (кристаллы) по-прежнему выдаёт ТОЛЬКО локальный FameCipherEngine.claim().
 * RPC claim_achievement_reward здесь намеренно не вызывается, чтобы не выдать награду дважды.
 */
object CloudBridge {

    @Volatile
    private var manager: JarvisCloudManager? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _snapshot = MutableStateFlow<UserCloudSnapshot?>(null)
    val snapshot: StateFlow<UserCloudSnapshot?> = _snapshot.asStateFlow()

    @Volatile
    private var lastUid: String? = null

    @Volatile
    private var lastPushMs = 0L

    private val pushedAchievements = HashMap<String, String>()

    /** Единый менеджер (создаётся лениво, на тех же URL / anon-ключе, что и старый слой). */
    @Synchronized
    fun manager(): JarvisCloudManager =
        manager ?: JarvisCloudManager(
            JarvisCloudManager.createDefaultClient(SupaConfig.URL, SupaConfig.ANON_KEY)
        ).also { manager = it }

    /** Вызывается после успешной авторизации (из JarvisAuthGate / модального окна входа). */
    suspend fun onAuthenticated(userId: String): Result<UserCloudSnapshot> {
        val m = manager()
        installExternalSession(m)

        val changed = lastUid != null && lastUid != userId
        lastUid = userId
        if (changed) {
            // данные прошлого аккаунта не должны светиться до нового снимка (и без сети)
            _snapshot.value = null
            lastPushMs = 0L
            synchronized(pushedAchievements) { pushedAchievements.clear() }
        }

        // Старый слой: запуск сессии строго после установки external (смену аккаунта обрабатывает сам Cloud)
        Cloud.startSession()

        return m.loadFullUserSnapshot(userId).onSuccess { if (lastUid == userId) _snapshot.value = it }
    }

    /** Обновляет снимок пользователя в фоне (например, после смены никнейма). */
    suspend fun refreshSnapshot(userId: String = manager().currentUserId().orEmpty()) {
        if (userId.isBlank()) return
        manager().loadFullUserSnapshot(userId).onSuccess { if (lastUid == userId) _snapshot.value = it }
    }

    fun signOut() {
        val m = manager()
        scope.launch {
            runCatching { m.signOut() }
            reset()
        }
    }

    /** Локальный сброс старого слоя после выхода. Без сети, идемпотентен. */
    fun reset() {
        lastUid = null
        lastPushMs = 0L
        _snapshot.value = null
        synchronized(pushedAchievements) { pushedAchievements.clear() }
        Cloud.onSignedOut()
        Supa.clearSession()
    }

    fun currentEmail(): String? = manager().currentUserEmail()

    private fun installExternalSession(m: JarvisCloudManager) {
        if (Supa.external != null) return
        Supa.external = object : ExternalSession {
            override fun accessToken(): String? = m.client.auth.currentAccessTokenOrNull()
            override fun userId(): String? = m.currentUserId()
            override fun expiresAtSec(): Long = m.client.auth.currentSessionOrNull()?.expiresAt?.epochSeconds ?: 0L
            override suspend fun refresh(): Boolean = runCatching { m.client.auth.refreshCurrentSession() }.isSuccess
        }
    }

    // ===================== Синхронизация Fame / TasteStats =====================

    /** Хук из Cloud.trackWatcher: после FameCipherEngine.recordTrackPlay и TasteStatsTracker.recordListen. */
    fun onListenRecorded(ctx: Context, artist: String, title: String) {
        val m = manager ?: return
        if (m.currentUserId() == null) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastPushMs < PUSH_INTERVAL_MS) return
        lastPushMs = now
        val app = ctx.applicationContext
        scope.launch {
            // ошибки сети не должны ронять приложение; локальная статистика уже записана
            runCatching { pushAchievements(app, m) }
            runCatching { pushStats(app, m) }
        }
    }

    private suspend fun pushAchievements(ctx: Context, m: JarvisCloudManager) {
        for (a in FameCipherEngine.loadAchievements(ctx)) {
            // Уже забранные локально не трогаем: upsert сбросил бы reward_claimed на сервере.
            if (a.claimed) continue
            if (a.currentCount <= 0 && !a.unlocked) continue
            val sig = "${a.currentCount}:${a.unlocked}"
            if (synchronized(pushedAchievements) { pushedAchievements[a.id] } == sig) continue
            m.syncAchievementProgress(
                achievementId = a.id,
                progress = a.currentCount,
                isUnlocked = a.unlocked
            ).onSuccess {
                synchronized(pushedAchievements) { pushedAchievements[a.id] = sig }
            }
        }
    }

    private suspend fun pushStats(ctx: Context, m: JarvisCloudManager) {
        // Пока снимок не загружен, upsert затёр бы серверные минуты/топ-трек нулями.
        val server = _snapshot.value?.stats ?: return
        val top = TasteStatsTracker.getTopArtists(ctx)
        val year = java.time.LocalDate.now().year
        val recap = YearRecapStore.read(ctx, year)
        val taste = buildJsonObject {
            put("yearly", kotlinx.serialization.json.JsonObject(
                // прошлые годы с сервера не теряем
                ((server.tasteJson["yearly"] as? kotlinx.serialization.json.JsonObject) ?: emptyMap()) +
                    (year.toString() to buildJsonObject {
                        put("total_plays", recap.totalPlays)
                        put("minutes", recap.totalMinutes)
                        put("night_plays", recap.nightPlays)
                        put("active_days", recap.activeDays)
                        put("estimated", recap.isEstimated)
                        put("months", buildJsonArray { recap.monthly.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                        put("top_artists", buildJsonArray {
                            recap.artists.forEach { (name, n) -> add(buildJsonObject { put("artist", name); put("plays", n) }) }
                        })
                        put("top_tracks", buildJsonArray {
                            recap.tracks.forEach { t -> add(buildJsonObject { put("title", t.title); put("artist", t.artist); put("plays", t.count) }) }
                        })
                    })
            ))
            put("month_tracks", TasteStatsTracker.getMonthTracks(ctx))
            put("month_night_tracks", TasteStatsTracker.getMonthNightTracks(ctx))
            put("night_tracks", TasteStatsTracker.getNightTracks(ctx))
            put("taste_title", TasteStatsTracker.getTasteTitle(ctx))
            put("top_artists", buildJsonArray {
                top.take(10).forEach { s ->
                    add(buildJsonObject {
                        put("artist", s.artist)
                        put("plays", s.playCount)
                    })
                }
            })
        }
        m.syncListeningStats(
            totalPlays = maxOf(TasteStatsTracker.getTotalTracks(ctx), server.totalPlays),
            totalMinutes = server.totalMinutes,
            topArtist = top.firstOrNull()?.artist ?: server.topArtist,
            topTrack = server.topTrack,
            tasteJson = taste
        ).onSuccess {
            _snapshot.value = _snapshot.value?.copy(
                stats = server.copy(
                    totalPlays = maxOf(TasteStatsTracker.getTotalTracks(ctx), server.totalPlays),
                    tasteJson = taste
                )
            )
        }
    }

    private const val PUSH_INTERVAL_MS = 60_000L
}
