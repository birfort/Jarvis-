package com.jarvis.app.island

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import androidx.core.graphics.drawable.toBitmap

object IslandUtil {
    /** v8.0: иконки приложений лежат в LRU-кэше с ограничением по памяти. */
    fun pkgIcon(ctx: Context, pkg: String, px: Int = 96): Bitmap? = com.jarvis.app.v8.BitmapCache.getOrPut("pkg|$pkg|$px") {
        try {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(px, px)
        } catch (_: Exception) {
            null
        }
    }

    fun iconBitmap(ctx: Context, icon: Icon?, px: Int = 96): Bitmap? = try {
        icon?.loadDrawable(ctx)?.toBitmap(px, px)
    } catch (_: Exception) {
        null
    }

    fun send(pi: PendingIntent?): Boolean = safeSendPendingIntent(null, pi, label = "Действие").ok

    /** Отправка PendingIntent с разрешением запуска из фона (Android 14+ / ColorOS). */
    fun sendBal(ctx: Context, pi: PendingIntent?): Boolean = safeSendPendingIntent(ctx, pi, label = "Открыть").ok

    fun appLabel(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg
    }
}
