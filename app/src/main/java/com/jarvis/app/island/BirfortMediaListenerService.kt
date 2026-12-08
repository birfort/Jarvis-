package com.jarvis.app.island

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.jarvis.app.ui.dotify.SystemMediaBridge

class BirfortMediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
        OverlayIslandService.start(this)
        MediaIslandController.start(this, ComponentName(this, BirfortMediaListenerService::class.java))
        try {
            activeNotifications?.forEach { handle(it, initial = true) }
        } catch (_: Exception) {
        }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        MediaIslandController.stop()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) handle(sbn, initial = false)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try {
            IslandNotificationHub.onRemoved(sbn)
            SystemIslandTracker.onRemoved(sbn)
        } catch (_: Exception) {
        }
    }

    private fun handle(sbn: StatusBarNotification, initial: Boolean) {
        try {
            IslandNotificationHub.onPosted(this, sbn, initial)
            SystemIslandTracker.onPosted(this, sbn)
            if (!initial) EdgePulse.onPosted(this, sbn)

            val extras = sbn.notification?.extras
            if (extras != null && (sbn.notification.category == Notification.CATEGORY_TRANSPORT || extras.containsKey(Notification.EXTRA_MEDIA_SESSION))) {
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                if (title.isNotBlank()) {
                    SystemMediaBridge.saveFallback(this, title, artist, isPlaying = true)
                }
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        @Volatile var instance: BirfortMediaListenerService? = null

        fun ensureBound(ctx: Context) {
            if (instance != null) return
            try {
                requestRebind(ComponentName(ctx, BirfortMediaListenerService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
