package com.jarvis.app.v101

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.StateFlow

/**
 * Точка входа v10.1.0 для остального приложения.
 * Один JarvisCloudManager (v101) на процесс, поверх общего Supabase-клиента старого слоя.
 * Старые классы com.jarvis.app.cloud.* не затронуты.
 */
object JarvisV101 {
    val cloud: JarvisCloudManager by lazy { JarvisCloudManager() }

    /** Статус сессии (Initializing / Authenticated / NotAuthenticated / RefreshFailure). */
    val sessionStatus: StateFlow<SessionStatus>
        get() = CloudBridge.client.auth.sessionStatus

    /** profiles, item_catalog, user_inventory, market_listings, fame_quests, fame_rewards,
     *  listening_history, orbits, access_requests. */
    suspend fun loadInitialData(userId: String) = cloud.ensureLoaded(userId)
}
