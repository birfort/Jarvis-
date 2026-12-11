package com.jarvis.app.exec

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.jarvis.app.data.DeviceState
import com.jarvis.app.data.WindowBrightness
import com.jarvis.app.model.ModuleResult
import java.util.Locale
import kotlin.math.roundToInt

object SystemCore {
    fun setVolume(context: Context, level: Int): ModuleResult {
        return try {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val stream = AudioManager.STREAM_MUSIC
            val max = am.getStreamMaxVolume(stream)
            val min = if (Build.VERSION.SDK_INT >= 28) am.getStreamMinVolume(stream) else 0
            val clamped = level.coerceIn(0, 100)
            val step = if (max == min) min else (min + (max - min) * (clamped / 100.0)).roundToInt().coerceIn(min, max)
            am.setStreamVolume(stream, step, AudioManager.FLAG_SHOW_UI)
            val now = am.getStreamVolume(stream)
            val pct = if (max == min) 0 else ((now - min) * 100f / (max - min)).roundToInt()
            ModuleResult.success("Громкость музыки: $pct% (шаг $now из $max).")
        } catch (e: SecurityException) {
            ModuleResult.fail("Система не дала изменить громкость: ${e.message ?: "запрещено"}")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось изменить громкость: ${e.message ?: "ошибка"}")
        }
    }

    fun volumePercent(context: Context): Int {
        val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream)
        val min = if (Build.VERSION.SDK_INT >= 28) am.getStreamMinVolume(stream) else 0
        val now = am.getStreamVolume(stream)
        return if (max == min) 0 else ((now - min) * 100f / (max - min)).roundToInt().coerceIn(0, 100)
    }

    fun adjustVolume(context: Context, delta: Int): ModuleResult {
        val next = (volumePercent(context) + delta).coerceIn(0, 100)
        return setVolume(context, next)
    }

    fun setBrightness(context: Context, level: Int): ModuleResult {
        val app = context.applicationContext
        if (!Settings.System.canWrite(app)) {
            return try {
                app.startActivity(writeSettingsIntent(app))
                ModuleResult.warn("Нет разрешения менять системные настройки. Открыл экран выдачи: включите «Разрешить изменение системных настроек» для Jarvis и повторите команду.")
            } catch (e: Exception) {
                ModuleResult.fail("Нет разрешения WRITE_SETTINGS, и не удалось открыть системный экран: ${e.message ?: "ошибка"}")
            }
        }
        return try {
            val resolver = app.contentResolver
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            val clamped = level.coerceIn(0, 100)
            val sys = (clamped / 100.0 * 255.0).roundToInt().coerceIn(0, 255)
            val wrote = Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, sys)
            val fraction = if (clamped <= 0) 0.01f else clamped / 100f
            Handler(Looper.getMainLooper()).post {
                WindowBrightness.apply?.invoke(fraction)
            }
            if (!wrote) {
                ModuleResult.fail("Система не приняла значение яркости.")
            } else {
                ModuleResult.success("Яркость $clamped% (системное значение $sys из 255), режим ручной. На части телефонов шкала другая, поэтому системный ползунок может чуть отличаться.")
            }
        } catch (e: SecurityException) {
            ModuleResult.fail("Система запретила менять яркость.")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось изменить яркость: ${e.message ?: "ошибка"}")
        }
    }

    fun setFlashlight(context: Context, on: Boolean, device: DeviceState): ModuleResult {
        val id = device.flashCameraId()
            ?: return ModuleResult.fail("На этом устройстве нет вспышки или камера недоступна.")
        return try {
            device.cameraManager().setTorchMode(id, on)
            device.noteTorch(on)
            ModuleResult.success(if (on) "Фонарик включён." else "Фонарик выключен.")
        } catch (e: SecurityException) {
            ModuleResult.fail("Нет доступа к вспышке. Выдайте Jarvis разрешение «Камера» и повторите.")
        } catch (e: CameraAccessException) {
            ModuleResult.fail("Камера занята другим приложением, фонарик не переключился.")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось переключить фонарик: ${e.message ?: "ошибка"}")
        }
    }

    fun setWifi(context: Context, on: Boolean): ModuleResult {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val opened = openSettings(app, Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS)
            val word = if (on) "включить" else "выключить"
            return if (opened) {
                ModuleResult.warn("На Android 10 и новее приложение не может само $word Wi‑Fi. Открыл системную панель — переключите вручную.")
            } else {
                ModuleResult.fail("Не удалось открыть настройки Wi‑Fi.")
            }
        }
        return try {
            val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val ok = wm.setWifiEnabled(on)
            if (ok) ModuleResult.success(if (on) "Wi‑Fi включён." else "Wi‑Fi выключен.")
            else ModuleResult.fail("Система не дала переключить Wi‑Fi.")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось переключить Wi‑Fi: ${e.message ?: "ошибка"}")
        }
    }

    fun setBluetooth(context: Context, on: Boolean): ModuleResult {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val opened = openSettings(app, Settings.ACTION_BLUETOOTH_SETTINGS, Settings.ACTION_BLUETOOTH_SETTINGS)
            val word = if (on) "включить" else "выключить"
            return if (opened) {
                ModuleResult.warn("На Android 10 и новее приложение не может само $word Bluetooth. Открыл системные настройки — переключите вручную.")
            } else {
                ModuleResult.fail("Не удалось открыть настройки Bluetooth.")
            }
        }
        return try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
                ?: return ModuleResult.fail("Bluetooth на этом устройстве нет.")
            @Suppress("DEPRECATION")
            val ok = if (on) adapter.enable() else adapter.disable()
            if (ok) ModuleResult.success(if (on) "Запрошено включение Bluetooth." else "Запрошено выключение Bluetooth.")
            else ModuleResult.fail("Система не дала переключить Bluetooth.")
        } catch (e: SecurityException) {
            ModuleResult.fail("Нет разрешения на Bluetooth.")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось переключить Bluetooth: ${e.message ?: "ошибка"}")
        }
    }

    fun parseLevel(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val n = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
        return n.roundToInt().coerceIn(0, 100)
    }

    fun parseOnOff(raw: String?): Boolean? {
        return when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "on", "true", "1", "yes", "enable", "enabled", "вкл", "включить", "включи" -> true
            "off", "false", "0", "no", "disable", "disabled", "выкл", "выключить", "выключи" -> false
            else -> null
        }
    }

    fun writeSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = android.net.Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun openSettings(context: Context, primary: String, fallback: String): Boolean {
        try {
            context.startActivity(Intent(primary).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (_: Exception) {
        }
        return try {
            context.startActivity(Intent(fallback).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }
}
