package com.jarvis.app.island

import android.app.Notification
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import kotlin.math.abs

/** Таймеры, запись, загрузки, раздача Wi-Fi, зарядка и Bluetooth. */
object SystemIslandTracker {
    private val main = Handler(Looper.getMainLooper())
    private val clockExact = setOf(
        "com.coloros.alarmclock", "com.android.deskclock", "com.google.android.deskclock"
    )
    private val timeRe = Regex("""(\d{1,2}:)?\d{1,2}:\d{2}""")
    private val hotspotRe = Regex("(?i)hotspot|точк[аи] доступа|раздач|tether|модем")
    private val a11yRecordRe = Regex("(?i)screen\\s*record|запись экрана|записывается экран|screenrecord")

    private val notifRecords = HashSet<String>()
    private var lastA11yHint = 0L
    private var a11yStartedAt = 0L
    private var receiversRegistered = false
    private var alarmKey: String? = null
    private val timerTotals = HashMap<String, Long>()
    private var appCtx: Context? = null
    private val snoozeRe = Regex("(?i)отлож|snooze|позже|ещё|еще")
    private val dismissRe = Regex("(?i)выкл|стоп|dismiss|stop|отключ|off")
    private var receiver: BroadcastReceiver? = null
    private var showChargingTask: Runnable? = null
    private val stopRe = Regex("(?i)stop|стоп|останов|сброс|reset|delete|удал")
    private val alarmTimeFormat by lazy { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }

    private fun isClock(pkg: String) =
        pkg in clockExact || pkg.contains("deskclock") || pkg.contains("alarmclock") || pkg.endsWith(".clock") ||
            pkg.contains("clockpackage")

    private fun isRecorder(pkg: String) =
        pkg.contains("screenrecorder") || pkg.contains("soundrecorder") || pkg.contains("voicerecorder") ||
            pkg.contains("recorder")

    fun onPosted(ctx: Context, sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val pkg = sbn.packageName
        if (n.category == Notification.CATEGORY_TRANSPORT || n.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true) return
        if (IslandPrefs.b("trackers") && LiveTrackers.onPosted(ctx, sbn)) return
        val e = n.extras ?: return
        val showChrono = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

        // оповещения о воздушной тревоге — не будильник: баннер на 4 секунды или игнор
        if (isAirAlert(n, pkg, "$title $text")) {
            if (IslandPrefs.s("airMode") == "banner") {
                IslandBus.post(IslandItem("air", Kind.AIRALERT).apply {
                    this.title = title.ifBlank { "Воздушная тревога" }
                    subtitle = "Воздушная тревога"
                    body = text
                    ttlMs = 4000L
                    this.pkg = pkg
                })
            }
            return
        }
        val clockPkg = isClock(pkg) || pkg.contains("timer")
        val hasSnoozeDismiss = n.actions?.any { snoozeRe.containsMatchIn(it.title ?: "") || dismissRe.containsMatchIn(it.title ?: "") } == true
        when {
            IslandPrefs.b("alarmIsland") && !showChrono && (clockPkg || hasSnoozeDismiss) &&
                (n.category == Notification.CATEGORY_ALARM || (isClock(pkg) && n.fullScreenIntent != null)) -> {
                postAlarm(ctx, sbn, n, title, text)
            }
            isRecorder(pkg) && (ongoing || showChrono) -> {
                val screen = pkg.contains("screen")
                val item = IslandItem("record:" + sbn.key, Kind.RECORD).apply {
                    this.title = if (screen) "Запись экрана" else "Диктофон"
                    subtitle = title.takeIf { it.isNotBlank() && it != this.title }.orEmpty()
                    whenMs = if (showChrono && n.`when` > 0) n.`when` else sbn.postTime
                    actions = mapActions(n, 2, listOf("Пауза", "Стоп"))
                    this.pkg = pkg
                }
                notifRecords += item.id
                IslandBus.remove("record:a11y")
                IslandBus.post(item)
            }
            (isClock(pkg) || pkg == ctx.packageName) && (showChrono || (isClock(pkg) && ongoing && timeRe.containsMatchIn("$title $text"))) -> {
                val countdown = e.getBoolean("android.chronometerCountDown", false)
                val item = IslandItem("timer:" + sbn.key, Kind.TIMER).apply {
                    this.title = if (countdown || title.contains("аймер", true) || title.contains("timer", true)) "Таймер" else "Секундомер"
                    subtitle = title.takeIf { it.isNotBlank() && !it.equals(this.title, true) }.orEmpty()
                    this.countdown = countdown
                    if (showChrono && n.`when` > 0) {
                        whenMs = n.`when`
                        if (countdown) {
                            // полная длительность запоминается при первом появлении: по ней контур работает как прогресс-бар
                            val rem = n.`when` - System.currentTimeMillis()
                            val known = timerTotals[sbn.key] ?: 0L
                            val total = if (rem > known) rem else known
                            timerTotals[sbn.key] = total
                            durationMs = total
                        }
                    } else {
                        frozenText = timeRe.find("$title $text")?.value.orEmpty()
                    }
                    actions = mapActions(n, 2, listOf("Пауза", "Стоп"))
                    this.pkg = pkg
                }
                IslandBus.post(item)
            }
            hotspotRe.containsMatchIn("$title $text") && ongoing &&
                (pkg == "android" || pkg.startsWith("com.android") || pkg.contains("settings") || pkg.contains("wifi")) -> {
                IslandBus.post(IslandItem("dl:" + sbn.key, Kind.DOWNLOAD).apply {
                    this.title = "Раздача Wi-Fi"
                    subtitle = text
                    this.pkg = pkg
                })
            }
            ongoing && !isClock(pkg) && pkg != ctx.packageName -> {
                val max = e.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
                val cur = e.getInt(Notification.EXTRA_PROGRESS, 0)
                val indeterminate = e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
                if (max > 0 || indeterminate) {
                    IslandBus.post(IslandItem("dl:" + sbn.key, Kind.DOWNLOAD).apply {
                        this.title = title.ifBlank { IslandUtil.appLabel(ctx, pkg) }
                        subtitle = text
                        this.indeterminate = indeterminate && max <= 0
                        progress = if (max > 0) (cur.toFloat() / max).coerceIn(0f, 1f) else -1f
                        this.pkg = pkg
                    })
                }
            }
        }
    }

    fun onRemoved(sbn: StatusBarNotification) {
        LiveTrackers.onRemoved(sbn)
        val key = sbn.key
        // v8.0: таймер дошёл до нуля (а не был смахнут) — запускаем сценарии «конец таймера»
        IslandBus.get("timer:$key")?.let { t ->
            if (t.countdown && t.whenMs > 0 && Math.abs(System.currentTimeMillis() - t.whenMs) < 6000L) {
                com.jarvis.app.v8.TriggerHub.onTimerEnd()
            }
        }
        IslandBus.remove("timer:$key")
        timerTotals.remove(key)
        IslandBus.remove("record:$key")
        IslandBus.remove("dl:$key")
        notifRecords.remove("record:$key")
        if (key == alarmKey) {
            alarmKey = null
            IslandBus.remove("alarm")
        }
    }

    private fun ctxRef(): android.content.Context? = BirfortMediaListenerService.instance ?: appCtx

    /** Кнопки уведомления; если у кнопки нет текста (ColorOS), подставляем имена по порядку. */
    private fun mapActions(n: Notification, limit: Int, fallback: List<String>): List<IslandAction> {
        val list = ArrayList<IslandAction>()
        val acts = n.actions ?: return list
        for ((idx, a) in acts.withIndex()) {
            if (a.actionIntent == null) continue
            var label = a.title?.toString().orEmpty()
            if (label.isBlank()) label = fallback.getOrNull(idx) ?: "Действие ${idx + 1}"
            val stop = stopRe.containsMatchIn(label)
            list += IslandAction(label, if (stop) Tone.DANGER else Tone.ACCENT, dismissAfter = false) {
                val r = safeSendPendingIntent(ctxRef(), a.actionIntent, label = label)
                ctxRef()?.let { c ->
                    IslandActionLog.add(c, "таймер/запись", a.actionIntent.creatorPackage.orEmpty(), "actionIntent", r)
                    if (r is ActionResult.Error) IslandActionLog.toast(c, r.message)
                }
            }
            if (list.size >= limit) break
        }
        return list
    }

    // ---- запасной канал: индикатор записи экрана из статус-бара ----

    fun a11yHint(label: String) {
        if (notifRecords.isNotEmpty()) return
        if (!a11yRecordRe.containsMatchIn(label)) return
        val now = System.currentTimeMillis()
        if (now - lastA11yHint > 8000) a11yStartedAt = now
        lastA11yHint = now
        if (IslandBus.get("record:a11y") == null) {
            IslandBus.post(IslandItem("record:a11y", Kind.RECORD).apply {
                title = "Запись экрана"
                whenMs = a11yStartedAt
            })
            main.postDelayed(a11yWatchdog, 3000)
        }
    }

    private val a11yWatchdog = object : Runnable {
        override fun run() {
            if (System.currentTimeMillis() - lastA11yHint > 6000 || notifRecords.isNotEmpty()) {
                IslandBus.remove("record:a11y")
            } else {
                main.postDelayed(this, 3000)
            }
        }
    }

    // ---- воздушная тревога ----

    private val airPkgs = listOf("ukrainealarm", "airalert", "etryvoga", "alarm.ukraine")
    private val airWords = Regex("(?i)тривог|тревог|відбій|отбой|небезпек|опасност|ракетн|бпла|шахед")

    private fun isAirAlert(n: Notification, pkg: String, text: String): Boolean {
        val p = pkg.lowercase()
        if (airPkgs.any { p.contains(it) }) return true
        return n.category == Notification.CATEGORY_ALARM && !isClock(pkg) && airWords.containsMatchIn(text)
    }

    // ---- будильник ----

    private fun postAlarm(ctx: Context, sbn: StatusBarNotification, n: Notification, title: String, text: String) {
        alarmKey = sbn.key
        val acts = n.actions?.filter { it.actionIntent != null }.orEmpty()
        var snooze = acts.firstOrNull { snoozeRe.containsMatchIn(it.title ?: "") }?.actionIntent
        var dismiss = acts.firstOrNull { dismissRe.containsMatchIn(it.title ?: "") && it.actionIntent != snooze }?.actionIntent
        if (snooze == null && dismiss == null && acts.size >= 2) {
            snooze = acts[0].actionIntent
            dismiss = acts[1].actionIntent
        } else if (dismiss == null && acts.size == 1) {
            dismiss = acts[0].actionIntent
        }
        if (dismiss == null) dismiss = n.deleteIntent
        val label = title.ifBlank { "Будильник" }
        postAlarmCard(label, text, snooze, dismiss)
    }

    private fun alarmSend(pi: android.app.PendingIntent?, label: String) {
        val c = ctxRef()
        val r = safeSendPendingIntent(c, pi, label = label)
        if (c != null) {
            IslandActionLog.add(c, "будильник", pi?.creatorPackage.orEmpty(), "actionIntent", r)
            if (r is ActionResult.Error) IslandActionLog.toast(c, r.message)
        }
        if (r.ok) IslandBus.remove("alarm")
    }

    private fun postAlarmCard(label: String, text: String, snooze: android.app.PendingIntent?, dismiss: android.app.PendingIntent?) {
        val math = IslandPrefs.s("alarmGuard") == "math"
        val list = ArrayList<IslandAction>()
        if (snooze != null) list += IslandAction("Отложить", Tone.ACCENT, dismissAfter = false) { alarmSend(snooze, "Отложить") }
        val item = IslandItem("alarm", Kind.ALARM).apply {
            title = label
            subtitle = text.ifBlank { "Сработал будильник" }
        }
        if (math) {
            val a = (2..9).random()
            val b = (11..19).random()
            val answer = a + b
            val options = listOf(answer, answer + (1..4).random(), answer - (1..4).random()).shuffled()
            item.body = "Чтобы выключить, решите: $a + $b = ?"
            item.chips = options.map { v ->
                IslandAction(v.toString(), Tone.NEUTRAL, dismissAfter = false) {
                    if (v == answer) {
                        alarmSend(dismiss, "Выключить")
                    } else {
                        postAlarmCard(label, text, snooze, dismiss)
                    }
                }
            }
        } else if (dismiss != null) {
            list += IslandAction("Выключить", Tone.DANGER, dismissAfter = false) { alarmSend(dismiss, "Выключить") }
        }
        item.actions = list
        IslandBus.post(item)
    }

    fun startPolling(ctx: Context) {
        appCtx = ctx.applicationContext
        main.removeCallbacks(nextAlarmTask)
        main.post(nextAlarmTask)
    }

    fun stopPolling() {
        main.removeCallbacks(nextAlarmTask)
        cancelDelayed()
        IslandBus.remove("nextalarm")
    }

    private fun cancelDelayed() {
        showChargingTask?.let { main.removeCallbacks(it) }
        main.removeCallbacks(a11yWatchdog)
        // без сторожа карточка записи осталась бы навсегда
        IslandBus.remove("record:a11y")
    }

    private val nextAlarmTask = object : Runnable {
        override fun run() {
            appCtx?.let { pollNextAlarm(it) }
            main.postDelayed(this, 60_000L)
        }
    }

    /** Ближайший будильник и «рассветное кольцо»: тёплое свечение за 15 минут до звонка. */
    private fun pollNextAlarm(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            val info = am.nextAlarmClock
            val mins = if (info == null) -1L else (info.triggerTime - System.currentTimeMillis()) / 60_000L
            if (IslandPrefs.b("sunrise") && info != null && mins in 0..15) {
                val hhmm = alarmTimeFormat.format(java.util.Date(info.triggerTime))
                IslandBus.post(IslandItem("nextalarm", Kind.NEXT_ALARM).apply {
                    title = hhmm
                    subtitle = "Будильник через $mins мин"
                    progress = (1f - mins / 15f).coerceIn(0f, 1f)
                })
            } else {
                IslandBus.remove("nextalarm")
            }
        } catch (_: Exception) {
        }
    }

    // ---- зарядка и Bluetooth ----

    fun registerReceivers(ctx: Context) {
        if (receiversRegistered) return
        val app = ctx.applicationContext
        val charging = Runnable { showCharging(app) }
        showChargingTask = charging
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_POWER_CONNECTED -> {
                        ChargeSparks.play(context)
                        main.removeCallbacks(charging)
                        main.postDelayed(charging, 1200)
                    }
                    Intent.ACTION_USER_PRESENT -> IslandWatchdogWorker.ensure(app)
                    BluetoothDevice.ACTION_ACL_CONNECTED -> showBluetooth(app, intent)
                    Intent.ACTION_BATTERY_CHANGED -> BatteryWatch.onBattery(app, intent)
                    "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" -> updateBtBattery(intent)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED")
        }
        try {
            ContextCompat.registerReceiver(app, r, filter, ContextCompat.RECEIVER_EXPORTED)
            receiver = r
            receiversRegistered = true
        } catch (_: Exception) {
        }
    }

    fun unregisterReceivers(ctx: Context) {
        cancelDelayed()
        val r = receiver ?: return
        try {
            ctx.applicationContext.unregisterReceiver(r)
        } catch (_: Exception) {
        }
        receiver = null
        receiversRegistered = false
    }

    private fun showCharging(ctx: Context) {
        val sticky = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level < 0) 0 else (level * 100 / scale)
        val plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        if (plugged == 0) return
        var microAmps = 0L
        try {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val raw = abs(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
            microAmps = if (raw in 1..20000) raw * 1000 else raw
        } catch (_: Exception) {
        }
        val fast = microAmps >= 1_500_000L
        val kind = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Беспроводная"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            else -> "Кабель"
        }
        IslandBus.post(IslandItem("charge", Kind.CHARGE).apply {
            title = "Зарядка $pct%"
            subtitle = (if (fast) "Быстрая зарядка" else "Заряжается") + " · " + kind
            progress = pct / 100f
            ttlMs = 3500L
        })
    }

    @Suppress("DEPRECATION")
    private fun deviceOf(intent: Intent): BluetoothDevice? = try {
        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
    } catch (_: Exception) {
        null
    }

    /** Заряд устройства: extra скрытого broadcast или рефлексия getBatteryLevel (может быть недоступна). */
    private fun btLevel(intent: Intent, device: BluetoothDevice?): Int {
        val ex = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
        if (ex in 0..100) return ex
        return try {
            (device?.javaClass?.getMethod("getBatteryLevel")?.invoke(device) as? Int) ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun postBt(device: BluetoothDevice?, level: Int) {
        val name = try {
            device?.name
        } catch (_: SecurityException) {
            null
        }
        IslandBus.post(IslandItem("bt", Kind.BLUETOOTH).apply {
            title = name?.takeIf { it.isNotBlank() } ?: "Bluetooth-устройство"
            subtitle = if (level in 0..100) "Подключено · $level%" else "Подключено"
            progress = if (level in 0..100) level / 100f else -1f
            aux = level
            ttlMs = 3000L
        })
    }

    private fun showBluetooth(ctx: Context, intent: Intent) {
        val d = deviceOf(intent)
        postBt(d, btLevel(intent, d))
    }

    /** Заряд обычно приходит чуть позже подключения: обновляем баннер, пока он ещё висит. */
    private fun updateBtBattery(intent: Intent) {
        if (IslandBus.get("bt") == null) return
        val d = deviceOf(intent)
        val l = btLevel(intent, d)
        if (l in 0..100) postBt(d, l)
    }
}
