package com.jarvis.app.island

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.Settings
import android.service.notification.StatusBarNotification
import com.jarvis.app.JarvisApp
import java.util.Calendar
import kotlin.math.abs

/** Трекеры такси и доставки: разбирают статус и время прибытия из уведомлений. */
object LiveTrackers {
    private val pkgHints = listOf(
        "uklon", "mtakso", "com.bolt", "taxi", "ubercab", "glovo", "wolt", "novaposhta", "novapost",
        "cdek", "dhl", "fedex", "ozon", "wildberries", "aliexpress", "rozetka", "delivery", "yango", "justin", "meest"
    )
    private val words = Regex("(?i)курьер|водител|такси|посылк|отделени|доставк|заказ|driver|courier|arriv|eta|прибуд|приед|хв\\b|мин")
    private val minRe = Regex("""(\d{1,3})\s*(?:мин|min|хв)""", RegexOption.IGNORE_CASE)
    private val timeRe = Regex("""(?:к|до|в|at|by)\s*(\d{1,2}):(\d{2})""", RegexOption.IGNORE_CASE)
    private val starts = HashMap<String, Pair<Long, Int>>()
    private val keys = HashMap<String, String>()
    private val seenAt = HashMap<String, Long>()
    private val taxiRe = Regex("(?i)такси|taxi|водител|driver|uklon|bolt|uber|yango")
    private const val STALE_MS = 3 * 3600_000L

    /** Забывает трекеры без обновлений дольше 3 часов (вместе с их карточками). */
    private fun prune(now: Long) {
        seenAt.filterValues { now - it > STALE_MS }.keys.toList().forEach {
            seenAt.remove(it)
            keys.remove(it)
            starts.remove(it)
            IslandBus.remove(it)
        }
    }

    fun onPosted(ctx: Context, sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        val pkg = sbn.packageName
        if (pkgHints.none { pkg.contains(it) }) return false
        val e = n.extras ?: return false
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val all = "$title $text"
        if (!words.containsMatchIn(all)) return false
        var eta: Int? = minRe.find(all)?.groupValues?.get(1)?.toIntOrNull()
        if (eta == null) {
            val m = timeRe.find(all)
            if (m != null) {
                val cal = Calendar.getInstance()
                val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                var target = m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
                if (target < now) target += 24 * 60
                eta = (target - now).takeIf { it in 0..720 }
            }
        }
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (eta == null && !ongoing) return false
        val id = "trk:$pkg"
        val now = System.currentTimeMillis()
        prune(now)
        seenAt[id] = now
        var st = starts[id]
        if (st == null || now - st.first > STALE_MS || (eta != null && eta > st.second)) {
            st = now to (eta ?: 0)
            starts[id] = st
        }
        val progress = if (eta != null && st.second > 0) (1f - eta.toFloat() / st.second).coerceIn(0f, 1f) else -1f
        val taxi = taxiRe.containsMatchIn("$all $pkg")
        val label = IslandUtil.appLabel(ctx, pkg)
        keys[id] = sbn.key
        IslandBus.post(IslandItem(id, Kind.TRACKER).apply {
            this.title = label + " · " + (eta?.let { "$it мин" } ?: if (taxi) "в пути" else "в пути")
            subtitle = if (taxi) "Такси" else "Доставка"
            body = text.ifBlank { title }.take(160)
            this.progress = progress
            indeterminate = progress < 0f
            pkg.let { this.pkg = it }
            icon = IslandUtil.pkgIcon(ctx, pkg)
            actions = listOf(IslandAction("Открыть", Tone.ACCENT, dismissAfter = false) {
                try {
                    val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return@IslandAction
                    ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                }
            })
        })
        return true
    }

    fun onRemoved(sbn: StatusBarNotification) {
        val id = "trk:" + sbn.packageName
        if (keys[id] == sbn.key) {
            keys.remove(id)
            starts.remove(id)
            seenAt.remove(id)
            IslandBus.remove(id)
        }
    }
}

/** Умный режим батареи: предупреждение при низком заряде с оценкой оставшегося времени. */
object BatteryWatch {
    /** Заряд не выше порога batTh без зарядки: остров держит тонкую пульсирующую красную кромку. */
    @Volatile var low: Boolean = false
        private set
    private var warned = false
    private val samples = ArrayList<Pair<Long, Int>>()

    fun onBattery(ctx: Context, i: Intent) {
        if (!IslandPrefs.b("battery")) {
            low = false
            warned = false
            return
        }
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return
        val pct = level * 100 / scale
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val now = System.currentTimeMillis()
        if (samples.isEmpty() || now - samples.last().first > 120_000L) samples += now to pct
        samples.removeAll { now - it.first > 2 * 3600_000L }
        val th = IslandPrefs.i("batTh")
        low = pct <= th && plugged == 0
        if (plugged != 0 || pct > th + 3) {
            warned = false
            return
        }
        if (pct <= th && !warned) {
            warned = true
            show(ctx, pct)
        }
    }

    private fun hoursLeft(ctx: Context, pct: Int): Double? {
        try {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val counter = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).toDouble()
            var cur = abs(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)).toDouble()
            if (cur in 1.0..20000.0) cur *= 1000.0
            if (counter > 0 && cur > 0) {
                val h = counter / cur
                if (h in 0.05..100.0) return h
            }
        } catch (_: Exception) {
        }
        val first = samples.firstOrNull() ?: return null
        val last = samples.lastOrNull() ?: return null
        val dt = (last.first - first.first) / 3600_000.0
        val drop = first.second - last.second
        if (dt >= 0.15 && drop > 0) return pct / (drop / dt)
        return null
    }

    private fun show(ctx: Context, pct: Int) {
        val h = hoursLeft(ctx, pct)
        val estimate = if (h == null) "Подключите зарядку" else {
            val mins = (h * 60).toInt()
            "Осталось примерно " + (if (mins >= 60) "${mins / 60} ч " else "") + "${mins % 60} мин"
        }
        IslandBus.post(IslandItem("battery", Kind.BATTERY).apply {
            title = "Заряд $pct%"
            subtitle = estimate
            progress = pct / 100f
            ttlMs = 8000L
            actions = listOf(IslandAction("Настройки батареи", Tone.ACCENT) {
                try {
                    ctx.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    try {
                        ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                    }
                }
            })
        })
    }
}
