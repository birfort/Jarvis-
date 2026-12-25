package com.jarvis.app.island

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Держит процесс живым и владеет окном острова. Само окно живёт в [IslandHost],
 * поэтому, если системa не даст запустить foreground-службу, остров всё равно
 * может работать внутри службы доступа к уведомлениям.
 */
class OverlayIslandService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    private var initialized = false
    private var densityDpi = 0

    override fun onCreate() {
        super.onCreate()
        densityDpi = resources.configuration.densityDpi
        // startForeground обязателен даже перед stopSelf(), иначе система уронит процесс
        enterForeground()
        if (!IslandPrefs.enabled(this)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        initialize()
    }

    private fun initialize() {
        initialized = true
        running = true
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

    // v8.0: общее foreground-уведомление; из фона после перезагрузки тип location запрещён — есть запасной вариант
    private fun enterForeground() {
        var full = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (Build.VERSION.SDK_INT >= 34 && hasLocation(this)) full = full or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        com.jarvis.app.v8.ForegroundCenter.enter(this, full, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        IslandWatchdogWorker.kick(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // при смене плотности view нужно пересоздать, в остальных случаях хватает геометрии
        if (newConfig.densityDpi != densityDpi) {
            densityDpi = newConfig.densityDpi
            IslandHost.refresh()
        } else {
            IslandHost.updateGeometry()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        enterForeground()
        if (!IslandPrefs.enabled(this)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!initialized) initialize()
        if (Settings.canDrawOverlays(this)) IslandHost.ensure(this)
        if (intent?.action == ACTION_REFRESH_FGS) {
            // подхватываем новые разрешения без перезапуска службы
            RoadMode.sync(this)
            if (IslandHost.active) {
                CallWatcher.stop()
                CallWatcher.start(applicationContext)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (initialized) {
            running = false
            IslandHost.shutdown()
            MediaIslandController.stop()
            com.jarvis.app.v8.TriggerHub.stop()
            IslandAi.cancelAll()
            SystemIslandTracker.unregisterReceivers(this)
            SystemIslandTracker.stopPolling()
            IslandClip.stop()
            RoadMode.shutdown()
            BuildTracker.sync()
            com.jarvis.app.v8.BitmapCache.clear()
            com.jarvis.app.v8.ForegroundCenter.refresh(applicationContext)
        }
        super.onDestroy()
    }

    companion object {
        private const val ACTION_REFRESH_FGS = "com.jarvis.app.ISLAND_REFRESH_FGS"
        @Volatile var running = false

        private fun hasLocation(ctx: Context): Boolean =
            listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
                .any { ctx.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }

        fun refreshForegroundType(ctx: Context) {
            if (!running) {
                start(ctx)
                return
            }
            try {
                ctx.startService(Intent(ctx, OverlayIslandService::class.java).setAction(ACTION_REFRESH_FGS))
            } catch (_: Exception) {
            }
        }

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
