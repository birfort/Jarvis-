package com.jarvis.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.jarvis.app.data.UserPrefs
import java.io.File

object CrashInfo {
    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.txt")
    private fun times(ctx: Context) = File(ctx.filesDir, "crash_times.txt")
    private fun seen(ctx: Context) = File(ctx.filesDir, "crash_seen.txt")
    private fun safe(ctx: Context) = File(ctx.filesDir, "safe_mode.txt")

    fun install(app: android.app.Application) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val text = java.util.Date().toString() + "\n" + android.util.Log.getStackTraceString(e)
                file(app).writeText(text)
                times(app).appendText(System.currentTimeMillis().toString() + "\n")
                if (recent(app, 10 * 60_000L) >= 2) copyToClipboard(app, text)
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
    }

    fun read(ctx: Context): String = try {
        val f = file(ctx)
        if (f.exists()) f.readText() else ""
    } catch (_: Exception) {
        ""
    }

    fun exists(ctx: Context): Boolean = read(ctx).isNotBlank()

    fun clear(ctx: Context) {
        try {
            file(ctx).delete()
            seen(ctx).delete()
        } catch (_: Exception) {
        }
    }

    fun recent(ctx: Context, windowMs: Long): Int = try {
        val f = times(ctx)
        if (!f.exists()) {
            0
        } else {
            val now = System.currentTimeMillis()
            f.readLines().mapNotNull { it.trim().toLongOrNull() }.count { now - it in 0..windowMs }
        }
    } catch (_: Exception) {
        0
    }

    fun isUnseen(ctx: Context): Boolean = try {
        val f = file(ctx)
        if (!f.exists()) {
            false
        } else {
            val s = seen(ctx)
            val mark = if (s.exists()) (s.readText().trim().toLongOrNull() ?: 0L) else 0L
            f.lastModified() > mark
        }
    } catch (_: Exception) {
        false
    }

    fun markSeen(ctx: Context) {
        try {
            seen(ctx).writeText(System.currentTimeMillis().toString())
        } catch (_: Exception) {
        }
    }

    fun copyToClipboard(ctx: Context, text: String) {
        try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("birfort-crash", text))
        } catch (_: Throwable) {
        }
    }

    fun enterSafeMode(ctx: Context, prefs: UserPrefs) {
        try {
            prefs.setSurfaceStyle("solid")
            prefs.setAmbient("off")
            prefs.setFps(30)
            prefs.setOrbStyle("reactor")
            prefs.setAnimMode("save")
            prefs.setOrbPixel("big")
            times(ctx).delete()
            safe(ctx).writeText("1")
        } catch (_: Exception) {
        }
    }

    fun consumeSafeNote(ctx: Context): String = try {
        val f = safe(ctx)
        if (f.exists()) {
            f.delete()
            "Из-за повторных сбоев включён безопасный режим: отключены стекло и живой фон, орб упрощён. Вернуть вид можно в Настройки → Внешний вид."
        } else {
            ""
        }
    } catch (_: Exception) {
        ""
    }
}
