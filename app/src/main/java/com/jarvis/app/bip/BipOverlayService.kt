package com.jarvis.app.bip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.app.JarvisApp
import com.jarvis.app.MainActivity
import com.jarvis.app.R

/** Держит процесс Бипа живым и владеет его окном. Если система не дала запустить службу, окно поднимается напрямую. */
class BipOverlayService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // v8.0: общее foreground-уведомление вместе с Островом и микрофоном
        com.jarvis.app.v8.ForegroundCenter.enter(this, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (Settings.canDrawOverlays(this)) BipHost.ensure(this)
        com.jarvis.app.v8.ForegroundCenter.refresh(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Settings.canDrawOverlays(this)) BipHost.ensure(this)
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        BipHost.onConfigChanged()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        com.jarvis.app.island.IslandWatchdogWorker.kick(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        BipHost.shutdown()
        com.jarvis.app.v8.ForegroundCenter.refresh(applicationContext)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "birfort_bip"
        private const val NOTIF_ID = 3302

        fun start(ctx: Context) {
            val a = ctx.applicationContext as? JarvisApp ?: return
            if (!BipPrefs.enabled(a) || !Settings.canDrawOverlays(a)) return
            try {
                ContextCompat.startForegroundService(a, Intent(a, BipOverlayService::class.java))
            } catch (_: Exception) {
                BipHost.ensure(a)
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BipOverlayService::class.java))
            BipHost.shutdown()
        }
    }
}
