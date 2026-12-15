package com.jarvis.app.listen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jarvis.app.JarvisApp
import com.jarvis.app.island.IslandWatchdogWorker
import com.jarvis.app.notify.Notifier

/**
 * После перезагрузки телефона и после обновления приложения поднимает Остров и Бипа на сохранённых
 * координатах (положение Бипа и геометрия Острова лежат в настройках), возвращает расписание и сторожа.
 * Микрофонную службу Android из фона не пускает, поэтому она, как и раньше, включается вручную.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val boot = action == Intent.ACTION_BOOT_COMPLETED || action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"
        val updated = action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (!boot && !updated) return
        ListenHub.running = false
        ListenHub.status = if (boot) "После перезагрузки фон сам не включился." else "Приложение обновлено, фон выключен."
        val app = context.applicationContext as? JarvisApp
        try {
            // JarvisApp.onCreate уже запускает Бипа и Остров; сторож добивает то, что система не дала поднять с первого раза
            IslandWatchdogWorker.schedule(context)
            IslandWatchdogWorker.ensure(context)
            IslandWatchdogWorker.kick(context)
            app?.let { com.jarvis.app.v8.TimeScheduler.reschedule(it) }
        } catch (_: Exception) {
        }
        if (boot) Notifier.boot(context)
    }
}
