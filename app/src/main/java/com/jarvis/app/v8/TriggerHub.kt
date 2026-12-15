package com.jarvis.app.v8

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import com.jarvis.app.JarvisApp
import com.jarvis.app.island.IslandUtil
import java.util.Collections

/**
 * Системные триггеры автозапуска: Bluetooth, зарядка, приложения, порог заряда, смена Wi-Fi,
 * конец таймера Острова. Время суток обслуживает [TimeScheduler]. Живёт, пока работает OverlayIslandService.
 */
object TriggerHub {
    private var app: JarvisApp? = null
    private var registered = false
    private var netCb: ConnectivityManager.NetworkCallback? = null

    @Volatile var currentPkg: String = ""
        private set
    private var lastLevel = -1
    private var lastSsid = ""
    private val btNames: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            try {
                when (i.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        val n = deviceName(i)
                        if (n.isNotBlank()) btNames += n
                        fire("bt_connect", n)
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        val n = deviceName(i)
                        btNames.remove(n)
                        fire("bt_disconnect", n)
                    }
                    Intent.ACTION_POWER_CONNECTED -> fire("charger_on", "")
                    Intent.ACTION_POWER_DISCONNECTED -> fire("charger_off", "")
                    Intent.ACTION_BATTERY_CHANGED -> onBattery(i)
                }
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun deviceName(i: Intent): String = try {
        val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        d?.name.orEmpty()
    } catch (_: SecurityException) {
        ""
    } catch (_: Exception) {
        ""
    }

    fun start(a: JarvisApp) {
        app = a
        if (registered) return
        registered = true
        val f = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        try {
            a.registerReceiver(receiver, f)
        } catch (_: Exception) {
            registered = false
        }
        registerNetwork(a)
        TimeScheduler.reschedule(a)
    }

    fun stop() {
        val a = app ?: return
        if (registered) {
            try {
                a.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            registered = false
        }
        try {
            netCb?.let { (a.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) }
        } catch (_: Exception) {
        }
        netCb = null
    }

    private fun registerNetwork(a: JarvisApp) {
        if (netCb != null) return
        try {
            val cm = a.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return
                    checkWifi()
                }

                override fun onLost(network: Network) {
                    lastSsid = ""
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            netCb = cb
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun checkWifi() {
        val a = app ?: return
        val ssid = try {
            (a.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo?.ssid.orEmpty().trim('"')
        } catch (_: Exception) {
            ""
        }
        if (ssid.isBlank() || ssid == "<unknown ssid>" || ssid == "0x") return
        if (ssid == lastSsid) return
        lastSsid = ssid
        fire("wifi_change", ssid)
    }

    private fun onBattery(i: Intent) {
        val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val pct = level * 100 / scale
        val prev = lastLevel
        lastLevel = pct
        if (prev < 0 || pct >= prev) return
        val a = app ?: return
        if (ScenarioEngine.isCharging(a)) return
        // срабатывает один раз при пересечении порога вниз
        for (auto in Automations.all(a)) {
            for (t in auto.triggers) {
                if (t.type != "battery_below") continue
                val th = t.arg.toIntOrNull() ?: continue
                if (prev > th && pct <= th) ScenarioEngine.run(a, auto, "заряд ≤ $th%")
            }
        }
    }

    /** Вызывается службой доступности при смене переднего приложения. */
    fun onForegroundApp(pkg: String) {
        if (pkg.isBlank() || pkg == currentPkg) return
        val old = currentPkg
        currentPkg = pkg
        if (old.isNotBlank()) fire("app_close", old)
        fire("app_open", pkg)
    }

    fun onTimerEnd() = fire("timer_end", "")

    // ------------------------------------------------------------------ запуск

    private fun matches(t: AutoTrigger, type: String, value: String): Boolean {
        if (t.type != type) return false
        val want = t.arg.trim()
        if (want.isBlank() || want == "*") return true
        if (value.isBlank()) return false
        if (value.equals(want, true) || value.contains(want, true)) return true
        if (type.startsWith("app_")) {
            val a = app ?: return false
            return IslandUtil.appLabel(a, value).contains(want, true)
        }
        return false
    }

    fun fire(type: String, value: String) {
        val a = app ?: return
        val label = if (type.startsWith("app_")) IslandUtil.appLabel(a, value) else value
        for (auto in Automations.all(a)) {
            if (auto.triggers.any { matches(it, type, value) }) {
                ScenarioEngine.run(a, auto, if (label.isBlank()) type else "$type: $label")
            }
        }
    }

    // ------------------------------------------------------------------ Bluetooth для условий

    fun btConnected(ctx: Context, nameWanted: String): Boolean {
        val any = nameWanted.isBlank() || nameWanted == "*"
        val names = HashSet<String>(synchronized(btNames) { btNames.toList() })
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            for (d in am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                val t = d.type
                val bt = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= 31 && (t == AudioDeviceInfo.TYPE_BLE_HEADSET || t == AudioDeviceInfo.TYPE_BLE_SPEAKER))
                if (bt) names += d.productName?.toString().orEmpty().ifBlank { "bluetooth" }
            }
        } catch (_: Exception) {
        }
        if (any) return names.isNotEmpty()
        return names.any { it.contains(nameWanted, true) }
    }
}
