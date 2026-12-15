package com.jarvis.app.telegram

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.jarvis.app.JarvisApp
import com.jarvis.app.agent.JarvisA11yService
import com.jarvis.app.diag.Diagnostics
import com.jarvis.app.model.ModuleResult
import com.jarvis.app.wake.WakeMatcher
import kotlinx.coroutines.delay

/**
 * Telegram без TDLib: открывает установленный клиент и нажимает через службу доступности.
 * Пока служба выключена или Telegram не стоит, isReady = false и ничего не имитируется.
 */
class UiTelegramGateway(private val app: JarvisApp) : TelegramGateway {
    override val isReady: Boolean
        get() = Diagnostics.accessibilityOn(app) && telegramPackages(app).isNotEmpty()

    override val statusText: String
        get() = when {
            isReady -> "готов"
            telegramPackages(app).isEmpty() -> "Telegram не установлен"
            else -> "нужна служба доступности"
        }

    override suspend fun sendMessage(target: String, text: String): ModuleResult {
        if (!isReady) {
            return ModuleResult.fail("Сообщение для «$target» НЕ отправлено. ${statusText}. Это не имитация отправки.")
        }
        return TelegramFlow(app).send(target, text)
    }

    override suspend fun readChat(target: String): ModuleResult {
        if (!app.prefs.allowReadMessages()) {
            return ModuleResult.fail("Чтение чужих сообщений выключено. Включите его в «Агент экрана», если согласны, что текст уйдёт в облако ИИ. Сейчас ничего не читал.")
        }
        if (!isReady) return ModuleResult.fail("Чат «$target» не читался. ${statusText}.")
        return TelegramFlow(app).read(target)
    }

    override suspend fun forwardMessage(target: String): ModuleResult {
        return ModuleResult.fail("Пересылку без TDLib не делаю: легко отправить не то сообщение. Ничего не пересылал из «$target».")
    }
}

class UnconnectedHolder

private val KNOWN_TG = listOf(
    "org.telegram.messenger",
    "org.telegram.messenger.web",
    "org.telegram.messenger.beta",
    "org.thunderdog.challegram",
    "com.radolyn.ayugram",
    "com.exteragram.messenger"
)

internal fun telegramPackages(context: Context): List<String> {
    val pm = context.packageManager
    val found = LinkedHashSet<String>()
    for (pkg in KNOWN_TG) {
        try {
            pm.getPackageInfo(pkg, 0)
            found.add(pkg)
        } catch (_: Exception) {
        }
    }
    try {
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=telegram"))
        for (info in pm.queryIntentActivities(probe, 0)) {
            found.add(info.activityInfo.packageName)
        }
    } catch (_: Exception) {
    }
    val preferred = try {
        com.jarvis.app.data.UserPrefs(context.applicationContext).tgClient()
    } catch (_: Exception) {
        ""
    }
    val list = found.toMutableList()
    if (preferred.isNotEmpty() && list.remove(preferred)) list.add(0, preferred)
    return list
}

internal fun telegramClientLabels(context: Context): List<Pair<String, String>> {
    val pm = context.packageManager
    return telegramPackages(context).map { pkg ->
        val label = try {
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        } catch (_: Exception) {
            pkg
        }
        pkg to label
    }
}

class TelegramFlow(private val app: JarvisApp) {
    suspend fun send(targetRaw: String, text: String): ModuleResult {
        val svc = JarvisA11yService.instance ?: return ModuleResult.fail("Служба доступности пропала. Сообщение НЕ отправлено.")
        val who = resolve(targetRaw)
        val opened = if (who.username != null) openUser(who.username) else openApp()
        if (!opened) return ModuleResult.fail("Не открыл Telegram. Сообщение для «${who.label}» НЕ отправлено.")
        await(svc, 1400)
        if (who.username == null) {
            val found = searchAndOpen(svc, who.label)
            if (found != null) return found
            await(svc, 900)
        }
        val title = svc.probableTitle()
        val okTitle = fuzzy(title, who.label) || (who.username != null && fuzzy(title, who.username))
        if (!okTitle) {
            return ModuleResult.fail("Заголовок чата «$title» не совпал с «${who.label}». Сообщение НЕ отправлено.")
        }
        if (svc.observe().nodes.any { it.password }) {
            return ModuleResult.fail("На экране поле пароля. Ничего не ввожу и не отправляю.")
        }
        val typed = svc.typeText(null, text)
        if (!typed) return ModuleResult.fail("Не нашёл поле ввода. Сообщение НЕ отправлено.")
        await(svc, 400)
        val tapped = svc.tapText(listOf("Отправить", "Send"))
        if (!tapped) return ModuleResult.fail("Текст в поле есть, но кнопку «Отправить» не нажал. Сообщение не считаю отправленным.")
        await(svc, 700)
        val visible = svc.containsText(text.take(32))
        return if (visible) {
            ModuleResult.success("Сообщение для «${who.label}» отправил и вижу этот текст в чате.")
        } else {
            ModuleResult.warn("Нажал «Отправить» в чате «$title», но текст на экране не увидел. Проверьте чат сами — я не уверен, что оно ушло.")
        }
    }

    suspend fun read(targetRaw: String): ModuleResult {
        val svc = JarvisA11yService.instance ?: return ModuleResult.fail("Служба доступности выключена. Чат не читал.")
        val who = resolve(targetRaw)
        val opened = if (who.username != null) openUser(who.username) else openApp()
        if (!opened) return ModuleResult.fail("Не открыл Telegram. Чат не читал.")
        await(svc, 1200)
        if (who.username == null) {
            val err = searchAndOpen(svc, who.label)
            if (err != null) return err
            await(svc, 800)
        }
        val title = svc.probableTitle()
        if (!fuzzy(title, who.label) && (who.username == null || !fuzzy(title, who.username))) {
            return ModuleResult.fail("Чат «$title» не похож на «${who.label}». Вслух ничего не читаю.")
        }
        val lines = svc.observe().nodes.map { it.text }.filter { it.length in 2..180 }.takeLast(8)
        if (lines.isEmpty()) return ModuleResult.warn("Чат открыт, но видимого текста нет. Возможно, это холст или сообщения не попали в дерево.")
        val joined = lines.joinToString("\n")
        val spoken = if (app.secure.hasKey()) {
            try {
                val summary = app.center.summarizeChat(who.label, joined)
                "Пересказ ушёл в облако ИИ. $summary"
            } catch (e: Exception) {
                "Облако не ответило (${e.message ?: "ошибка"}). Читаю как на экране: $joined"
            }
        } else {
            "Ключа ИИ нет, в облако не отправлял. На экране: $joined"
        }
        app.tts.speak(spoken.take(500))
        return ModuleResult.success(spoken.take(700))
    }

    private suspend fun searchAndOpen(svc: JarvisA11yService, name: String): ModuleResult? {
        svc.tapText(listOf("Поиск", "Search"))
        await(svc, 500)
        val typed = svc.typeText(null, name)
        if (!typed) return ModuleResult.fail("Не нашёл строку поиска Telegram. Сообщение НЕ отправлено.")
        await(svc, 900)
        val hits = svc.clickablesContaining(name)
        if (hits.size > 1) {
            val question = "Нашёл несколько вариантов «$name». Кого открыть? Сообщение не отправлял."
            app.tts.speak(question)
            return ModuleResult.warn(question)
        }
        if (hits.isEmpty()) return ModuleResult.fail("Поиск не дал чат «$name». Сообщение НЕ отправлено.")
        svc.tapSeen(hits.first())
        return null
    }

    private fun resolve(raw: String): Who {
        val alias = app.prefs.aliases().firstOrNull {
            it.kind == "contact" && WakeMatcher.norm(it.alias) == WakeMatcher.norm(raw)
        }
        val value = alias?.value?.trim().orEmpty().ifBlank { raw.trim() }
        val user = value.removePrefix("@").trim()
        val asUser = value.startsWith("@") || user.matches(Regex("[A-Za-z0-9_]{5,32}"))
        return if (asUser) Who(value.removePrefix("@"), user) else Who(value, null)
    }

    private fun openApp(): Boolean {
        val pkg = telegramPackages(app).firstOrNull() ?: return false
        val launch = app.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            app.startActivity(launch)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun openUser(username: String): Boolean {
        val uri = Uri.parse("tg://resolve?domain=$username")
        val pkgs = telegramPackages(app)
        for (pkg in pkgs) {
            try {
                app.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: Exception) {
            }
        }
        return try {
            app.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            openApp()
        }
    }

    private suspend fun await(svc: JarvisA11yService, ms: Long) {
        val start = JarvisA11yService.generation.get()
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            if (JarvisA11yService.generation.get() != start && System.currentTimeMillis() + 250 > deadline - ms + 400) break
            delay(80)
        }
        delay(200)
        if (svc.observe().packageName.isBlank()) delay(300)
    }

    private fun fuzzy(a: String, b: String): Boolean {
        val x = WakeMatcher.norm(a)
        val y = WakeMatcher.norm(b).removePrefix("@")
        if (x.isBlank() || y.isBlank()) return false
        if (x.contains(y) || y.contains(x)) return true
        return WakeMatcher.levenshtein(x.take(32), y.take(32)) <= 2
    }

    private data class Who(val label: String, val username: String?)
}
