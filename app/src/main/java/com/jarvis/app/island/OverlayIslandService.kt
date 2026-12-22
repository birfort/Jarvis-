package com.jarvis.app.island

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.app.MainActivity
import com.jarvis.app.R

/**
 * Держит процесс живым и владеет окном острова. Само окно живёт в [IslandHost],
 * поэтому, если системa не даст запустить foreground-службу, остров всё равно
 * может работать внутри службы доступа к уведомлениям.
 */
class OverlayIslandService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // v8.0: общее foreground-уведомление; из фона после перезагрузки тип location запрещён — есть запасной вариант
        running = true
        var full = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        val hasLocation = listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (Build.VERSION.SDK_INT >= 34 && hasLocation) {
            full = full or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        com.jarvis.app.v8.ForegroundCenter.enter(this, full, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (Settings.canDrawOverlays(this)) IslandHost.ensure(this)
        IslandHaptics.init(this)
        SystemIslandTracker.registerReceivers(this)
        SystemIslandTracker.startPolling(this)
        IslandWatchdogWorker.schedule(this)
        IslandClip.start(this)
        BuildTracker.sync()
        RoadMode.sync(this)
        MediaIslandController.start(this, ComponentName(this, BirfortMediaListenerService::class.java))
        (applicationContext as? com.jarvis.app.JarvisApp)?.let { com.jarvis.app.v8.TriggerHub.start(it) }
        com.jarvis.app.v8.ForegroundCenter.refresh(this)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        IslandWatchdogWorker.kick(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        IslandHost.refresh()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Settings.canDrawOverlays(this)) IslandHost.ensure(this)
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        com.jarvis.app.v8.TriggerHub.stop()
        IslandAi.cancelAll()
        com.jarvis.app.v8.BitmapCache.clear()
        SystemIslandTracker.unregisterReceivers(this)
        SystemIslandTracker.stopPolling()
        IslandClip.stop()
        RoadMode.shutdown()
        IslandHost.shutdown()
        BuildTracker.sync()
        com.jarvis.app.v8.ForegroundCenter.refresh(applicationContext)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "birfort_island"
        private const val NOTIF_ID = 3301
        @Volatile var running = false

        fun start(ctx: Context) {
            if (!IslandPrefs.enabled(ctx) || !Settings.canDrawOverlays(ctx)) return
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, OverlayIslandService::class.java))
            } catch (_: Exception) {
                // фон запрещён системой — окно поднимет служба уведомлений
                IslandHost.ensure(ctx)
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, OverlayIslandService::class.java))
        }
    }
}
