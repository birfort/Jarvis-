package com.jarvis.app.data

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.jarvis.app.model.AppEntry
import com.jarvis.app.model.DeviceReadings
import kotlin.math.roundToInt

object WindowBrightness {
    @Volatile
    var apply: ((Float) -> Unit)? = null
}

object AppForeground {
    @Volatile
    var isForeground: Boolean = false
}

class DeviceState(context: Context) {
    private val app = context.applicationContext
    private val camera = app.getSystemService(CameraManager::class.java)
    @Volatile var torchOn: Boolean = false
        private set
    private var appsCache: List<AppEntry> = emptyList()
    private var appsAt: Long = 0L

    fun start() {
        try {
            camera.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    torchOn = enabled
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: Exception) {
        }
    }

    fun noteTorch(on: Boolean) {
        torchOn = on
    }

    fun flashCameraId(): String? {
        return try {
            camera.cameraIdList.firstOrNull { id ->
                val chars = camera.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Exception) {
            null
        }
    }

    fun cameraManager(): CameraManager = camera

    fun readings(): DeviceReadings {
        return DeviceReadings(
            volume = volumePercent(),
            brightness = brightnessPercent(),
            brightnessAuto = brightnessAuto(),
            torch = torchOn,
            canWriteSettings = Settings.System.canWrite(app),
            wifiOn = wifiEnabled(),
            bluetoothOn = bluetoothEnabled(),
            appCount = apps().size
        )
    }

    fun snapshotText(): String {
        val r = readings()
        val all = apps()
        val shown = all.take(120)
        val extra = (all.size - shown.size).coerceAtLeast(0)
        val brightness = when {
            r.brightness == null -> "недоступно"
            r.brightnessAuto -> "${r.brightness}% (сейчас авторежим)"
            else -> "${r.brightness}%"
        }
        val appsLine = shown.joinToString(", ") { "${it.label} [${it.packageName}]" }
        val tail = if (extra > 0) " … и ещё $extra" else ""
        return buildString {
            appendLine("Текущее состояние телефона (реальные значения, используй их для «тише» и «громче»):")
            appendLine("- громкость музыки: ${r.volume}%")
            appendLine("- яркость: $brightness")
            appendLine("- фонарик: ${if (r.torch) "вкл" else "выкл"}")
            appendLine("- разрешение менять яркость: ${if (r.canWriteSettings) "есть" else "нет"}")
            append("- установленные приложения (название [пакет]): ")
            append(appsLine)
            append(tail)
        }.trim()
    }

    fun apps(): List<AppEntry> {
        val now = System.currentTimeMillis()
        if (appsCache.isNotEmpty() && now - appsAt < 20_000) return appsCache
        appsCache = loadApps()
        appsAt = now
        return appsCache
    }

    fun invalidateApps() {
        appsAt = 0L
    }

    private fun volumePercent(): Int {
        return try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val min = if (Build.VERSION.SDK_INT >= 28) am.getStreamMinVolume(AudioManager.STREAM_MUSIC) else 0
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (max == min) 0 else ((cur - min) * 100f / (max - min)).roundToInt().coerceIn(0, 100)
        } catch (_: Exception) {
            0
        }
    }

    private fun brightnessPercent(): Int? {
        return try {
            val raw = Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            (raw * 100.0 / 255.0).roundToInt().coerceIn(0, 100)
        } catch (_: Exception) {
            null
        }
    }

    private fun brightnessAuto(): Boolean {
        return try {
            Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE) ==
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        } catch (_: Exception) {
            false
        }
    }

    private fun wifiEnabled(): Boolean? {
        return try {
            val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wm.isWifiEnabled
        } catch (_: Exception) {
            null
        }
    }

    private fun bluetoothEnabled(): Boolean? {
        return try {
            if (Build.VERSION.SDK_INT >= 31) {
                val granted = app.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
                if (!granted) return null
            }
            val adapter = BluetoothAdapter.getDefaultAdapter() ?: return null
            adapter.isEnabled
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun loadApps(): List<AppEntry> {
        val pm = app.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val list = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return list.mapNotNull { info ->
            val ai = info.activityInfo ?: return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { ai.packageName }
            AppEntry(label, ai.packageName)
        }.distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
}
