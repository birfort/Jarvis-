package com.jarvis.app.island

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build

/** Определяет, что поверх открыто полноэкранное видео или игра: тогда остров показывает тонкую строку. */
object FullscreenWatch {
    private val video = setOf(
        "com.google.android.youtube", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "tv.twitch.android.app", "com.netflix.mediaclient", "org.videolan.vlc", "com.mxtech.videoplayer.ad"
    )
    private val games = setOf(
        "com.valvesoftware.steamlink", "com.mojang.minecraftpe", "com.roblox.client", "com.supercell.clashofclans",
        "com.tencent.ig", "com.activision.callofduty.shooter", "com.dts.freefireth"
    )

    /** Игры — всегда; видео — только в альбомной ориентации, чтобы обычная лента не считалась полноэкранной. */
    fun isFullscreen(ctx: Context, pkg: String, landscape: Boolean): Boolean {
        if (pkg.isBlank()) return false
        if (pkg in games || isGame(ctx, pkg)) return true
        return landscape && pkg in video
    }

    private fun isGame(ctx: Context, pkg: String): Boolean = try {
        Build.VERSION.SDK_INT >= 26 && ctx.packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_GAME
    } catch (_: Exception) {
        false
    }
}
