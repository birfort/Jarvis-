package com.jarvis.app.island

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import com.jarvis.app.JarvisApp
import kotlin.math.abs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** GPS-спидометр и режим «В дороге»: HUD со скоростью, красная обводка при превышении, автоответчик. */
object RoadMode {
    @Volatile var speedKmh: Float = 0f
        private set
    @Volatile var active: Boolean = false
        private set

    private var lm: LocationManager? = null
    private var updating = false
    private var fastCount = 0
    private var lastFixTime = 0L
    private var lastValidSpeed = -1f
    private var slowSince = 0L
    private val replied = HashMap<String, Long>()
    private val mutex = Mutex()

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            onFix(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    /** Вызывается при старте службы и при изменении настроек. */
    fun sync(ctx: Context) {
        val manual = IslandPrefs.b("roadManual")
        val auto = IslandPrefs.b("roadAuto")
        if (manual || auto) startUpdates(ctx) else {
            stopUpdates()
            setActive(false)
        }
        if (manual) setActive(true)
        else if (!auto) setActive(false)
    }

    fun shutdown() {
        stopUpdates()
        setActive(false)
    }

    private fun startUpdates(ctx: Context) {
        if (updating) return
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        try {
            val m = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            lm = m
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, listener, Looper.getMainLooper())
            updating = true
        } catch (_: Exception) {
            updating = false
        }
    }

    private fun stopUpdates() {
        try {
            lm?.removeUpdates(listener)
        } catch (_: Exception) {
        }
        updating = false
        speedKmh = 0f
        fastCount = 0
        slowSince = 0L
        lastFixTime = 0L
        lastValidSpeed = -1f
    }

    private fun onFix(loc: Location) {
        // холодный старт GPS: мусорные пакеты без точности или с большой погрешностью отбрасываем
        if (!loc.hasAccuracy() || loc.accuracy > 25f) {
            fastCount = 0
            return
        }
        if (Build.VERSION.SDK_INT >= 26 && loc.hasSpeedAccuracy() && loc.speedAccuracyMetersPerSecond > 5f) {
            fastCount = 0
            return
        }
        val raw = (if (loc.hasSpeed()) loc.speed * 3.6f else 0f).coerceIn(0f, 260f)
        // физически невозможное ускорение (больше 45 км/ч за секунду) — глитч GPS
        val fixMs = loc.elapsedRealtimeNanos / 1_000_000L
        val dtSec = (fixMs - lastFixTime) / 1000f
        if (lastFixTime > 0L && lastValidSpeed >= 0f && dtSec in 0.2f..10f && abs(raw - lastValidSpeed) / dtSec > 45f) {
            fastCount = 0
            return
        }
        lastFixTime = fixMs
        lastValidSpeed = raw
        speedKmh = if (raw < 2.5f) 0f else speedKmh * 0.45f + raw * 0.55f
        val th = IslandPrefs.i("roadTh").toFloat()
        val now = SystemClock.elapsedRealtime()
        if (IslandPrefs.b("roadManual")) {
            setActive(true)
        } else if (IslandPrefs.b("roadAuto")) {
            if (speedKmh >= th) {
                slowSince = 0L
                fastCount++
                if (fastCount >= 3) setActive(true)
            } else {
                fastCount = 0
                if (active && speedKmh < th * 0.5f) {
                    if (slowSince == 0L) slowSince = now else if (now - slowSince > 60_000L) setActive(false)
                } else if (speedKmh >= th * 0.5f) {
                    slowSince = 0L
                }
            }
        }
        if (active) updateHud(th)
    }

    private fun setActive(v: Boolean) {
        if (v == active) return
        active = v
        if (v) {
            postHud(IslandPrefs.i("roadTh").toFloat())
            IslandBus.focus("speed")
        } else {
            IslandBus.remove("speed")
        }
    }

    private fun postHud(th: Float) {
        IslandBus.post(IslandItem("speed", Kind.SPEED).apply {
            title = speedKmh.toInt().toString()
            subtitle = "Порог " + th.toInt() + " км/ч"
            progress = (speedKmh / (th * 1.5f)).coerceIn(0f, 1f)
            aux = speedKmh > th
            actions = listOf(IslandAction(if (IslandPrefs.b("roadManual")) "Выключить" else "Скрыть", Tone.DANGER, dismissAfter = false) {
                IslandHost.app()?.let { IslandPrefs.set(it, "roadManual", false); sync(it) }
                setActive(false)
            })
        })
    }

    private fun updateHud(th: Float) {
        val cur = IslandBus.get("speed")
        if (cur == null) {
            postHud(th)
            return
        }
        cur.title = speedKmh.toInt().toString()
        cur.subtitle = "Порог " + th.toInt() + " км/ч"
        cur.progress = (speedKmh / (th * 1.5f)).coerceIn(0f, 1f)
        cur.aux = speedKmh > th
        IslandBus.touch()
    }

    // ---- автоответчик ----

    fun maybeAutoReply(ctx: Context, target: IslandNotificationHub.ReplyTarget, who: String, text: String, group: Boolean) {
        if (!active || !IslandPrefs.b("roadReply") || group) return
        val app = ctx.applicationContext as? JarvisApp ?: return
        val now = System.currentTimeMillis()
        if (now - (replied[who] ?: 0L) < 10 * 60_000L) return
        replied[who] = now
        IslandAi.launch {
            val template = IslandPrefs.s("roadTemplate").ifBlank { "За рулём, отвечу позже." }
            var answer = template
            if (IslandPrefs.s("roadKind") == "ai" && IslandAi.hasKey(app)) {
                try {
                    val out = IslandAi.ask(
                        app,
                        "Ты отвечаешь за водителя, который за рулём. Напиши один очень короткий вежливый ответ (до 12 слов) на сообщение: скажи, что он за рулём и ответит позже. Язык как у сообщения. Только текст ответа.",
                        "От: $who\nСообщение: $text", 80
                    ).trim().trim('"', '«', '»')
                    if (out.isNotBlank() && out.length <= 140) answer = out
                } catch (_: Exception) {
                }
            }
            if (IslandPrefs.s("roadSend") == "timer5") {
                val go = mutex.withLock { IslandConfirm.await("Автоответ: $who", answer, 5) }
                if (!go) return@launch
            }
            val ok = IslandNotificationHub.sendWith(ctx, target, answer)
            IslandAi.ui { IslandApi.note("В дороге", if (ok) "Автоответ отправлен: $who" else "Не удалось отправить автоответ", 4000L) }
        }
    }
}
