package com.jarvis.app.v8

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import com.jarvis.app.MainActivity
import com.jarvis.app.R
import com.jarvis.app.bip.BipHost
import com.jarvis.app.island.OverlayIslandService
import com.jarvis.app.listen.ListenHub

/**
 * v8.0: одно общее Foreground-уведомление для OverlayIslandService, BipOverlayService и ListenService.
 * Все три службы вызывают startForeground с одним id: система показывает одну карточку и не снимает её,
 * пока жива хотя бы одна служба. Текст отражает, что реально работает.
 */
object ForegroundCenter {
    const val ID = 3300
    private const val CHANNEL = "birfort_core"

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(CHANNEL, "Jarvis работает в фоне", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Одно уведомление для Острова, Бипа и микрофона"
            setShowBadge(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(ch)
    }

    fun build(ctx: Context): Notification {
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 33,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val parts = ArrayList<String>()
        if (OverlayIslandService.running) parts += "Остров"
        if (BipHost.started) parts += "Бип"
        if (ListenHub.running) parts += if (ListenHub.paused) "микрофон на паузе" else "микрофон слушает"
        val text = if (parts.isEmpty()) "Запускаюсь…" else parts.joinToString(" · ")
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (ListenHub.running && !ListenHub.paused) "Jarvis слушает" else "Jarvis работает в фоне")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
        if (ListenHub.running) {
            val paused = ListenHub.paused
            b.addAction(
                Notification.Action.Builder(
                    null, if (paused) "Продолжить" else "Пауза",
                    svc(ctx, 2, if (paused) "com.jarvis.app.LISTEN_RESUME" else "com.jarvis.app.LISTEN_PAUSE")
                ).build()
            )
            b.addAction(Notification.Action.Builder(null, "Стоп", svc(ctx, 3, "com.jarvis.app.LISTEN_STOP")).build())
        }
        b.addAction(Notification.Action.Builder(null, "Открыть", open).build())
        return b.build()
    }

    private fun svc(ctx: Context, req: Int, action: String): PendingIntent {
        val i = Intent().setClassName(ctx, "com.jarvis.app.listen.ListenService").setAction(action)
        return PendingIntent.getService(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Перерисовать текст. Безопасно, если ни одна служба не в foreground: тогда ничего не покажет лишнего. */
    fun refresh(ctx: Context) {
        if (!OverlayIslandService.running && !BipHost.started && !ListenHub.running) return
        try {
            ctx.getSystemService(NotificationManager::class.java)?.notify(ID, build(ctx))
        } catch (_: Exception) {
        }
    }

    /**
     * startForeground с запасным вариантом: если тип foreground-службы запрещён из фона (например,
     * location после перезагрузки), повторяем с безопасным типом, а не остаёмся без foreground.
     */
    fun enter(service: Service, fullType: Int, safeType: Int) {
        val n = build(service)
        try {
            if (Build.VERSION.SDK_INT >= 29) service.startForeground(ID, n, fullType) else service.startForeground(ID, n)
        } catch (_: Exception) {
            try {
                if (Build.VERSION.SDK_INT >= 29) service.startForeground(ID, n, safeType) else service.startForeground(ID, n)
            } catch (_: Exception) {
            }
        }
    }

    const val TYPE_SPECIAL = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
}
