package com.jarvis.app.site

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jarvis.app.JarvisApp
import com.jarvis.app.business.CrmEngine
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.IslandBus
import com.jarvis.app.island.IslandItem
import com.jarvis.app.island.Kind
import com.jarvis.app.memory.MemoryManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Фоновая проверка каждые 30 минут: изменения наблюдаемых страниц (текст и цены) и горящие дедлайны мини-CRM. */
class V6Worker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? JarvisApp ?: return Result.success()
        try {
            checkSites(app)
        } catch (_: Exception) {
        }
        try {
            checkDeadlines(app)
        } catch (_: Exception) {
        }
        return Result.success()
    }

    private suspend fun checkSites(app: JarvisApp) {
        val dao = MemoryManager.database().sites()
        val now = System.currentTimeMillis()
        for (s in dao.all()) {
            if (!s.enabled) continue
            if (now - s.lastCheck < s.intervalMin * 60_000L - 90_000L) continue
            try {
                val d = WebAnalyzer.fetch(s.url)
                val oldPrices = s.prices.split('|').filter { it.isNotBlank() }.toSet()
                val newPrices = d.prices.toSet()
                val textChanged = d.hash != s.hash
                val priceChanged = oldPrices != newPrices
                if (textChanged || priceChanged) {
                    val sb = StringBuilder()
                    if (priceChanged) {
                        val added = (newPrices - oldPrices).take(4)
                        val gone = (oldPrices - newPrices).take(4)
                        if (gone.isNotEmpty()) sb.append("Было: ").append(gone.joinToString(", ")).append('\n')
                        if (added.isNotEmpty()) sb.append("Стало: ").append(added.joinToString(", ")).append('\n')
                    }
                    if (textChanged) {
                        val (plus, minus) = WebAnalyzer.diff(s.snapshot, d.text)
                        if (plus.isNotEmpty()) sb.append("Новое: ").append(plus.first()).append('\n')
                        if (minus.isNotEmpty()) sb.append("Убрали: ").append(minus.first()).append('\n')
                    }
                    dao.update(
                        s.copy(
                            title = d.title.take(120).ifBlank { s.title }, hash = d.hash, snapshot = d.text.take(6000),
                            prices = d.prices.joinToString("|"), lastCheck = now, lastChange = now, lastError = ""
                        )
                    )
                    push(app, "watch_${s.id}", "Страница изменилась", (s.title.ifBlank { s.url }.take(60) + "\n" + sb.toString().trim()).trim())
                } else {
                    dao.update(s.copy(lastCheck = now, lastError = ""))
                }
            } catch (e: Exception) {
                dao.update(s.copy(lastCheck = now, lastError = (e.message ?: e.javaClass.simpleName).take(120)))
            }
        }
    }

    private suspend fun checkDeadlines(app: JarvisApp) {
        val dao = MemoryManager.database().crm()
        val now = System.currentTimeMillis()
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        for (p in dao.due(now + 24L * 3_600_000L, startOfDay)) {
            val days = (p.deadline - now) / 86_400_000L
            val when_ = when {
                p.deadline < now -> "просрочен"
                days <= 0 -> "срок сегодня"
                else -> "срок завтра"
            }
            push(app, "deadline_${p.id}", "Горит дедлайн", "${p.title}: $when_ (${CrmEngine.deadlineLabel(p.deadline)}), ${CrmEngine.money(p.amount)}, ${CrmEngine.statusTitle(p.status)}.")
            dao.update(p.copy(remindedAt = now))
        }
    }

    companion object {
        private const val CHANNEL = "jarvis_v6"

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<V6Worker>(30, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("jarvis_v6_bg", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** Остров, если включён, иначе обычное системное уведомление. Копия всегда падает в чат. */
        fun push(app: JarvisApp, id: String, title: String, text: String) {
            app.chat.add("assistant", "$title\n$text")
            if (IslandApi.enabled(app)) {
                IslandBus.post(IslandItem("v6_$id", Kind.ANSWER).apply {
                    this.title = title
                    subtitle = "Джарвис"
                    body = text
                    ttlMs = 30_000L
                })
                return
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Джарвис: сайты и дедлайны", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val n = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_more)
                .setContentTitle(title)
                .setContentText(text.lineSequence().firstOrNull().orEmpty())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(app).notify(id.hashCode(), n)
        }
    }
}
