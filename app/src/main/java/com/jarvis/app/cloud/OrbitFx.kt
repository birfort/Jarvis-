package com.jarvis.app.cloud

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.widget.Toast
import com.jarvis.app.island.IslandAction
import com.jarvis.app.island.IslandBus
import com.jarvis.app.island.IslandHost
import com.jarvis.app.island.IslandItem
import com.jarvis.app.island.Kind

/**
 * Тактильный пульс и шёпот в Остров на втором устройстве.
 * Всё обёрнуто в try/catch: если оверлей ещё не запущен или нет разрешения SYSTEM_ALERT_WINDOW,
 * приложение не падает, а сообщение показывается обычным Toast.
 */
object OrbitFx {
    private val main = Handler(Looper.getMainLooper())

    @Suppress("DEPRECATION")
    private fun vibrator(ctx: Context): Vibrator? = try {
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    } catch (_: Exception) {
        null
    }

    private fun vibrate(ctx: Context, pattern: LongArray) {
        try {
            val v = vibrator(ctx) ?: return
            if (!v.hasVibrator()) return
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } catch (_: Exception) {
            // нет вибромотора или система отклонила запрос — это не повод падать
        }
    }

    /** Остров можно показывать, только если выдано «поверх других окон» и сервис острова уже запущен. */
    private fun overlayReady(ctx: Context): Boolean = try {
        Settings.canDrawOverlays(ctx.applicationContext) && IslandHost.active
    } catch (_: Exception) {
        false
    }

    private fun postToIsland(item: IslandItem): Boolean = try {
        IslandBus.post(item)
        true
    } catch (_: Exception) {
        false
    }

    private fun fallbackToast(ctx: Context, text: String) {
        val app = ctx.applicationContext
        main.post {
            try {
                Toast.makeText(app, text, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
            }
        }
    }

    /** Двойной удар сердца. */
    fun heartbeat(ctx: Context) {
        vibrate(ctx, longArrayOf(0, 70, 90, 130, 400, 70, 90, 130))
    }

    fun pulse(ctx: Context, from: String) {
        heartbeat(ctx)
        val card = IslandItem("orbit_pulse", Kind.MESSAGE)
        card.title = "Пульс ♥"
        card.subtitle = from
        card.body = "$from коснулся тебя"
        card.ttlMs = 5000L
        if (!overlayReady(ctx) || !postToIsland(card)) fallbackToast(ctx, "♥ $from коснулся тебя")
    }

    fun whisper(ctx: Context, from: String, text: String, ttlMs: Long, onClose: () -> Unit) {
        vibrate(ctx, longArrayOf(0, 40, 60, 40))
        val card = IslandItem("orbit_whisper", Kind.MESSAGE)
        card.title = "Шёпот"
        card.subtitle = from
        card.body = text
        card.ttlMs = ttlMs.coerceIn(3000L, 10 * 60_000L)
        card.actions = listOf(IslandAction("Ок") { onClose() })
        if (!overlayReady(ctx) || !postToIsland(card)) fallbackToast(ctx, "Шёпот от $from: $text")
    }
}
