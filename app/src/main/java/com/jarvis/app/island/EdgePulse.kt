package com.jarvis.app.island

import android.app.Notification
import android.content.Context
import android.os.SystemClock
import android.service.notification.StatusBarNotification

/**
 * Цветовой импульс для второстепенных уведомлений: остров не раскрывается, а коротко вспыхивает
 * по контуру в доминирующем цвете значка приложения-отправителя.
 */
object EdgePulse {
    private val last = HashMap<String, Long>()

    fun onPosted(ctx: Context, sbn: StatusBarNotification) {
        if (!IslandPrefs.b("edgePulse") || IslandHost.fullscreen()) return
        val n = sbn.notification ?: return
        val pkg = sbn.packageName
        if (pkg == ctx.packageName) return
        val skipFlags = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_FOREGROUND_SERVICE
        if ((n.flags and skipFlags) != 0) return
        val cat = n.category
        if (cat == Notification.CATEGORY_CALL || cat == Notification.CATEGORY_ALARM || cat == Notification.CATEGORY_TRANSPORT ||
            cat == Notification.CATEGORY_PROGRESS || cat == Notification.CATEGORY_MESSAGE
        ) return
        if (IslandNotificationHub.isMessenger(pkg)) return
        val now = SystemClock.elapsedRealtime()
        if (now - (last[pkg] ?: 0L) < 3000L) return
        last[pkg] = now
        // важные карточки не перебиваем
        val cur = IslandBus.current()
        if (cur != null && cur.kind.priority <= 3 && cur.kind != Kind.PULSE) return
        val bmp = IslandUtil.pkgIcon(ctx, pkg) ?: IslandUtil.iconBitmap(ctx, n.getLargeIcon())
        val color = try {
            if (bmp != null) CoverColor.dominant(bmp) else 0
        } catch (_: Exception) {
            0
        }
        IslandBus.post(IslandItem("pulse", Kind.PULSE).apply {
            title = IslandUtil.appLabel(ctx, pkg)
            icon = bmp
            aux = color
            ttlMs = 1200L
            this.pkg = pkg
        })
    }
}
