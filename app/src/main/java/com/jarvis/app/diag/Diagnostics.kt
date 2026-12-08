package com.jarvis.app.diag

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.jarvis.app.data.SecureStore
import com.jarvis.app.model.DiagRow

object Diagnostics {
    const val A11Y = "com.jarvis.app.agent.JarvisA11yService"

    fun collect(
        context: Context,
        secure: SecureStore,
        modelReady: Boolean,
        modelNote: String,
        serviceRunning: Boolean
    ): List<DiagRow> {
        val pm = context.packageManager
        fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        val mic = granted(Manifest.permission.RECORD_AUDIO)
        val cam = granted(Manifest.permission.CAMERA)
        val notif = if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.POST_NOTIFICATIONS) else true
        val write = Settings.System.canWrite(context)
        val overlay = Settings.canDrawOverlays(context)
        val a11y = accessibilityOn(context)
        val battery = ignoringBattery(context)
        val key = secure.hasKey()
        val net = online(context)
        return listOf(
            row("mic", "Микрофон", mic, "Разрешён", "Нет разрешения — голос с экрана и фон не услышат команды.", true),
            row("cam", "Камера (только вспышка)", cam, "Разрешена", "Без неё вспышка на многих телефонах молчит. Снимков Jarvis не делает.", true),
            row(
                "notif",
                "Уведомления",
                notif,
                "Разрешены",
                "Без них не видно службу «микрофон слушает» и кнопку СТОП.",
                true
            ),
            row("write", "Системные настройки", write, "Яркость можно менять", "Яркость не запишется, пока не включите разрешение.", true),
            row("overlay", "Поверх других окон", overlay, "Орб агента можно показать", "Без оверлея агент остановится только кнопкой в уведомлении.", true),
            row(
                "a11y",
                "Служба доступности",
                a11y,
                "Включена — агент может смотреть экран и нажимать.",
                "Выключена. Экранные задачи (Spotify, Telegram, поиск в чужом приложении) не выполнятся.",
                true
            ),
            row(
                "battery",
                "Оптимизация батареи",
                battery,
                "Jarvis исключён, фон реже убивают.",
                "Система может остановить фон. Это просьба, не обход защиты.",
                true
            ),
            row("key", "Ключ ИИ", key, "Сохранён в зашифрованном хранилище", "Нет ключа — локальные команды работают, облачные нет.", true),
            row("net", "Интернет", net, "Сеть есть", "Нет сети. Облачный ИИ и загрузка модели недоступны.", true),
            DiagRow(
                id = "model",
                title = "Модель «Джарвис»",
                level = if (modelReady) "ok" else "warn",
                detail = modelNote,
                fixable = !modelReady
            ),
            DiagRow(
                id = "svc",
                title = "Фоновая служба",
                level = if (serviceRunning) "ok" else "warn",
                detail = if (serviceRunning) "Микрофон слушает, индикатор в уведомлении." else "Не запущена. После перезагрузки сама не стартует — нужно нажать.",
                fixable = !serviceRunning
            ),
            DiagRow(
                id = "store",
                title = "Хранилище ключей",
                level = if (secure.encryptionError == null) "ok" else "bad",
                detail = secure.encryptionError ?: "EncryptedSharedPreferences открыто.",
                fixable = false
            )
        )
    }

    /** v8.0: одна строка панели «Центр здоровья разрешений». fix — экран системных настроек для этого пункта. */
    class PermItem(val id: String, val title: String, val ok: Boolean, val detail: String, val fix: Intent?)

    fun notificationListenerOn(context: Context): Boolean = try {
        androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    } catch (_: Exception) {
        false
    }

    fun notificationListenerIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun permissionHealth(context: Context): List<PermItem> {
        val mic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return listOf(
            PermItem(
                "overlay", "Поверх других окон", Settings.canDrawOverlays(context),
                if (Settings.canDrawOverlays(context)) "Остров, Бип и рамка могут рисоваться." else "Без этого Остров, Бип и неоновая рамка не появятся.",
                overlayIntent(context)
            ),
            PermItem(
                "a11y", "Служба доступности", accessibilityOn(context),
                if (accessibilityOn(context)) "Агент и Бип видят экран." else "Выключена: агент, зрение Бипа и «посмотри экран» не работают.",
                accessibilityIntent()
            ),
            PermItem(
                "listener", "Доступ к уведомлениям", notificationListenerOn(context),
                if (notificationListenerOn(context)) "Сообщения, звонки и плеер видны Острову." else "Без этого Остров не покажет сообщения, звонки и музыку.",
                notificationListenerIntent()
            ),
            PermItem(
                "mic", "Микрофон", mic,
                if (mic) "Голосовые команды доступны." else "Нет доступа: голос и слово «Джарвис» не услышат вас.",
                appDetails(context)
            ),
            PermItem(
                "battery", "Работа в фоне без ограничений", ignoringBattery(context),
                if (ignoringBattery(context)) "Система не усыпляет Jarvis." else "Система может выгружать Jarvis из памяти. Разрешите работу без ограничений.",
                batteryIntent(context)
            )
        )
    }

    fun accessibilityOn(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val flat = ComponentName(context.packageName, A11Y).flattenToString()
        val flatShort = ComponentName(context.packageName, A11Y).flattenToShortString()
        return enabled.split(':').any {
            it.equals(flat, true) || it.equals(flatShort, true) || it.endsWith("JarvisA11yService")
        }
    }

    fun ignoringBattery(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun online(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun overlayIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun accessibilityIntent(): Intent {
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun batteryIntent(context: Context): Intent {
        return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun appDetails(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun row(id: String, title: String, ok: Boolean, good: String, bad: String, fixable: Boolean): DiagRow {
        return DiagRow(
            id = id,
            title = title,
            level = if (ok) "ok" else "bad",
            detail = if (ok) good else bad,
            fixable = fixable && !ok
        )
    }
}
