package com.jarvis.app.v8

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jarvis.app.JarvisApp
import java.util.Calendar

/**
 * Расписание: запуск автоматизаций в заданное время суток. Один будильник на ближайшее событие
 * (setAndAllowWhileIdle — без особого разрешения, система может сдвинуть на несколько минут).
 * Перепланируется после каждого срабатывания, перезагрузки, обновления приложения и правки сценариев.
 */
object TimeScheduler {
    const val ACTION = "com.jarvis.app.V8_TIME_TRIGGER"
    private const val WINDOW_MS = 4 * 60_000L

    private fun pi(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 8801,
        Intent(ctx, ScheduleReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Ближайшее время срабатывания триггера type=time после [after]. */
    private fun nextFor(t: AutoTrigger, after: Long): Long? {
        val p = t.arg.split(':')
        val h = p.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
        val m = p.getOrNull(1)?.trim()?.toIntOrNull() ?: return null
        val days = t.arg2.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
        val cal = Calendar.getInstance()
        for (add in 0..7) {
            cal.timeInMillis = after
            cal.add(Calendar.DAY_OF_YEAR, add)
            cal.set(Calendar.HOUR_OF_DAY, h.coerceIn(0, 23))
            cal.set(Calendar.MINUTE, m.coerceIn(0, 59))
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis <= after) continue
            if (days.isNotEmpty() && cal.get(Calendar.DAY_OF_WEEK) !in days) continue
            return cal.timeInMillis
        }
        return null
    }

    fun reschedule(ctx: Context) {
        val app = ctx.applicationContext as? JarvisApp ?: return
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val now = System.currentTimeMillis()
        var best: Long? = null
        try {
            for (a in Automations.all(app)) for (t in a.triggers) {
                if (t.type != "time") continue
                val n = nextFor(t, now) ?: continue
                if (best == null || n < best) best = n
            }
            if (best == null) am.cancel(pi(app)) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, pi(app))
        } catch (_: Exception) {
        }
    }

    /** Будильник сработал: запускаем всё, что должно было сработать в последние минуты, и ставим следующий. */
    fun onAlarm(ctx: Context) {
        val app = ctx.applicationContext as? JarvisApp ?: return
        val now = System.currentTimeMillis()
        try {
            for (a in Automations.all(app)) {
                val due = a.triggers.any { t ->
                    t.type == "time" && (nextFor(t, now - WINDOW_MS) ?: Long.MAX_VALUE) <= now
                }
                if (due) ScenarioEngine.run(app, a, "по расписанию")
            }
        } catch (_: Exception) {
        }
        reschedule(app)
    }
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TimeScheduler.ACTION) return
        TimeScheduler.onAlarm(context)
    }
}
