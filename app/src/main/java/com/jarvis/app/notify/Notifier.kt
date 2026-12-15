package com.jarvis.app.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.jarvis.app.MainActivity
import com.jarvis.app.R

object Notifier {
    fun show(context: Context, text: String) {
        if (text.isBlank()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channelId = "jarvis_results"
        val channel = NotificationChannel(channelId, "Результаты Jarvis", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Короткий итог команды"
        manager.createNotificationChannel(channel)
        val open = PendingIntent.getActivity(
            context,
            7,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Jarvis")
            .setContentText(text.take(140))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            manager.notify(42, notification)
        } catch (_: SecurityException) {
        }
    }

    fun listen(context: Context, paused: Boolean): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CH_LISTEN, "Jarvis слушает", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Показывает, что микрофон включён фоновой службой"
        channel.setSound(null, null)
        manager?.createNotificationChannel(channel)
        val open = activity(context, 1, false)
        val pause = service(context, 2, if (paused) "com.jarvis.app.LISTEN_RESUME" else "com.jarvis.app.LISTEN_PAUSE")
        val stop = service(context, 3, "com.jarvis.app.LISTEN_STOP")
        return Notification.Builder(context, CH_LISTEN)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (paused) "Jarvis на паузе" else "Jarvis слушает")
            .setContentText(if (paused) "Микрофон на паузе." else "Микрофон включён. Скажите «Джарвис».")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, if (paused) "Продолжить" else "Пауза", pause).build())
            .addAction(Notification.Action.Builder(null, "Стоп", stop).build())
            .addAction(Notification.Action.Builder(null, "Открыть", open).build())
            .build()
    }

    fun boot(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CH_BOOT, "Запуск Jarvis", NotificationManager.IMPORTANCE_DEFAULT)
        manager.createNotificationChannel(channel)
        val open = activity(context, 5, true)
        val notification = Notification.Builder(context, CH_BOOT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Нажми, чтобы включить Jarvis")
            .setContentText("После перезагрузки микрофон сам не включается.")
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            manager.notify(BOOT_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun agent(context: Context, text: String, stop: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CH_AGENT, "Агент Jarvis", NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannel(channel)
        val stopPi = service(context, 4, "com.jarvis.app.AGENT_STOP")
        val notification = Notification.Builder(context, CH_AGENT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Jarvis управляет экраном")
            .setContentText(text.take(120))
            .setOngoing(true)
            .setContentIntent(activity(context, 6, false))
            .addAction(Notification.Action.Builder(null, "СТОП", stopPi).build())
            .build()
        try {
            manager.notify(AGENT_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelAgent(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(AGENT_ID)
    }

    private fun activity(context: Context, req: Int, enableBg: Boolean): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (enableBg) intent.putExtra("enable_bg", true)
        return PendingIntent.getActivity(context, req, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun service(context: Context, req: Int, action: String): PendingIntent {
        val intent = Intent().setClassName(context, "com.jarvis.app.listen.ListenService").setAction(action)
        if (action == "com.jarvis.app.AGENT_STOP") {
            intent.setClassName(context, "com.jarvis.app.agent.AgentStopReceiver")
        }
        return if (action == "com.jarvis.app.AGENT_STOP") {
            PendingIntent.getBroadcast(context, req, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        } else {
            PendingIntent.getService(context, req, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }

    const val LISTEN_ID = 70
    const val AGENT_ID = 71
    const val BOOT_ID = 72
    private const val CH_LISTEN = "jarvis_listen"
    private const val CH_BOOT = "jarvis_boot"
    private const val CH_AGENT = "jarvis_agent"
}
