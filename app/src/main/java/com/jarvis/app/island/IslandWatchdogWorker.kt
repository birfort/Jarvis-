package com.jarvis.app.island

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Сторож для ColorOS: раз в 15 минут проверяет, что остров и слушатель уведомлений живы. */
class IslandWatchdogWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        try {
            ensure(applicationContext)
        } catch (_: Exception) {
        }
        return Result.success()
    }

    companion object {
        /** v8.0: сторож проверяет и Остров, и Бипа, и общее уведомление; время проверки видно в диагностике. */
        fun ensure(ctx: Context) {
            try {
                ctx.applicationContext.getSharedPreferences("birfort_watchdog", Context.MODE_PRIVATE)
                    .edit().putLong("last_check", System.currentTimeMillis()).apply()
            } catch (_: Exception) {
            }
            try {
                com.jarvis.app.v8.TimeScheduler.reschedule(ctx)
            } catch (_: Exception) {
            }
            if (IslandPrefs.enabled(ctx)) {
                try {
                    NotificationListenerService.requestRebind(ComponentName(ctx, BirfortMediaListenerService::class.java))
                } catch (_: Exception) {
                }
                OverlayIslandService.start(ctx)
            }
            try {
                com.jarvis.app.bip.BipOverlayService.start(ctx)
            } catch (_: Exception) {
            }
            com.jarvis.app.v8.ForegroundCenter.refresh(ctx)
        }

        fun lastCheck(ctx: Context): Long = try {
            ctx.applicationContext.getSharedPreferences("birfort_watchdog", Context.MODE_PRIVATE).getLong("last_check", 0L)
        } catch (_: Exception) {
            0L
        }

        fun schedule(ctx: Context) {
            try {
                WorkManager.getInstance(ctx.applicationContext).enqueueUniquePeriodicWork(
                    "island_watchdog", ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<IslandWatchdogWorker>(15, TimeUnit.MINUTES).build()
                )
            } catch (_: Exception) {
            }
        }

        /** Разовый перезапуск через пару секунд, например после смахивания приложения. */
        fun kick(ctx: Context) {
            try {
                WorkManager.getInstance(ctx.applicationContext)
                    .enqueue(OneTimeWorkRequestBuilder<IslandWatchdogWorker>().setInitialDelay(2, TimeUnit.SECONDS).build())
            } catch (_: Exception) {
            }
        }
    }
}
