package com.jarvis.app.exec

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.jarvis.app.data.DeviceState
import com.jarvis.app.model.AppEntry
import com.jarvis.app.model.ModuleResult
import java.util.Locale
import kotlin.math.min

object AppController {
    private data class Alias(val keys: List<String>, val packages: List<String>)

    private val aliases = listOf(
        Alias(listOf("ютуб", "youtube", "ютюб"), listOf("com.google.android.youtube")),
        Alias(listOf("спотифай", "spotify"), listOf("com.spotify.music", "com.spotify.lite")),
        Alias(listOf("телега", "телеграм", "telegram", "tg"), listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.messenger.beta", "org.thunderdog.challegram", "com.radolyn.ayugram", "com.exteragram.messenger")),
        Alias(listOf("хром", "chrome", "гуглхром"), listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev")),
        Alias(listOf("карты", "гуглкарты", "maps", "навигатор"), listOf("com.google.android.apps.maps")),
        Alias(listOf("ватсап", "whatsapp", "вотсап"), listOf("com.whatsapp", "com.whatsapp.w4b")),
        Alias(listOf("инстаграм", "instagram", "инста"), listOf("com.instagram.android")),
        Alias(listOf("камера", "camera"), listOf("com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera", "com.sec.android.app.camera")),
        Alias(listOf("настройки", "settings"), listOf("com.android.settings")),
        Alias(listOf("галерея", "фото", "photos", "gallery"), listOf("com.google.android.apps.photos", "com.sec.android.gallery3d")),
        Alias(listOf("телефон", "звонки", "phone", "dialer"), listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer")),
        Alias(listOf("сообщения", "смс", "messages", "sms"), listOf("com.google.android.apps.messaging", "com.samsung.android.messaging")),
        Alias(listOf("браузер", "browser"), listOf("com.android.chrome", "com.sec.android.app.sbrowser")),
        Alias(listOf("ютубмузыка", "ytmusic", "youtube music", "ютуб музыка"), listOf("com.google.android.apps.youtube.music")),
        Alias(listOf("вк музыка", "vk", "вкмузык", "vk music"), listOf("com.uma.musicvk", "com.vkontakte.android")),
        Alias(listOf("яндекс музыка", "яндексмузык", "yandex music"), listOf("ru.yandex.music")),
        Alias(listOf("гугл", "google"), listOf("com.google.android.googlequicksearchbox"))
    )

    fun launch(context: Context, device: DeviceState, raw: String): ModuleResult {
        val query = raw.trim()
        if (query.isEmpty()) return ModuleResult.fail("Не сказано, какое приложение открыть.")
        val apps = device.apps()
        val q = normalize(query)
        val alias = aliases.firstOrNull { item -> item.keys.any { normalize(it) == q } }
        if (alias != null) {
            val hit = alias.packages.firstNotNullOfOrNull { pkg -> apps.firstOrNull { it.packageName == pkg } }
            if (hit == null) {
                val installedHidden = alias.packages.firstOrNull { isInstalled(context.packageManager, it) }
                if (installedHidden != null) return startPackage(context, installedHidden, query)
                return ModuleResult.fail("«$query» не установлено.")
            }
            return start(context, hit)
        }
        if (query.contains('.')) {
            val exact = apps.firstOrNull { it.packageName.equals(query, ignoreCase = true) }
            if (exact != null) return start(context, exact)
            if (isInstalled(context.packageManager, query)) return startPackage(context, query, query)
        }
        apps.firstOrNull { normalize(it.label) == q }?.let { return start(context, it) }
        apps.firstOrNull { app ->
            val label = normalize(app.label)
            val pkg = normalize(app.packageName)
            (q.length >= 3 && (label.contains(q) || pkg.contains(q))) || (label.length >= 3 && q.contains(label))
        }?.let { return start(context, it) }
        val limit = when {
            q.length >= 6 -> 2
            q.length >= 4 -> 1
            else -> 0
        }
        if (limit > 0) {
            val fuzzy = apps
                .map { it to levenshtein(normalize(it.label), q) }
                .filter { (app, dist) -> dist <= limit && dist < normalize(app.label).length }
                .minByOrNull { it.second }
            if (fuzzy != null) return start(context, fuzzy.first)
        }
        return ModuleResult.fail("Не нашёл приложение «$query» среди установленных.")
    }

    fun kill(raw: String): ModuleResult {
        val name = raw.trim().ifBlank { "приложение" }
        return ModuleResult.fail("Android не позволяет обычному приложению закрывать чужие программы без root или Shizuku. «$name» не закрыт.")
    }

    private fun start(context: Context, app: AppEntry): ModuleResult {
        return startPackage(context, app.packageName, app.label)
    }

    private fun startPackage(context: Context, packageName: String, title: String): ModuleResult {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return ModuleResult.fail("«$title» найдено, но у него нет экрана запуска.")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launch)
            ModuleResult.success("Открыл «$title».")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось открыть «$title»: ${e.message ?: "ошибка"}")
        }
    }

    private fun isInstalled(pm: PackageManager, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun normalize(raw: String): String {
        return raw.lowercase(Locale.forLanguageTag("ru"))
            .replace('ё', 'е')
            .replace(Regex("[^a-z0-9а-я]+"), "")
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val swap = prev
            prev = cur
            cur = swap
        }
        return prev[b.length]
    }
}
