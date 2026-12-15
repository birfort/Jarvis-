package com.jarvis.app.island

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import com.jarvis.app.JarvisApp
import com.jarvis.app.agent.JarvisA11yService

/** Каталог плиток быстрого управления и их запуск. */
object QuickTiles {
    val catalog = listOf(
        "track" to "Что играет?",
        "bip" to "Bip (вкл/выкл)",
        "studio" to "Режим Студия",
        "clip" to "Буфер → QR",
        "xray" to "X-Ray экрана",
        "dnd" to "Без звука (DND)",
        "rotate" to "Автоповорот",
        "shot" to "Скриншот",
        "launch" to "Запуск приложения",
        "road" to "В дороге (GPS)",
        "timer5" to "Таймер 5 мин",
        "timer15" to "Таймер 15 мин",
        "torch" to "Фонарик",
        "wifi" to "Wi-Fi",
        "clipstack" to "Буфер обмена",
        "note" to "Заметка",
        "calc" to "Расчёт"
    )
    const val DEFAULT = "track,clip,dnd,launch,road,timer5"

    private val dynamicPrefixes = listOf("ps:", "sc:", "mc:", "tp:")

    /** v8.0: плитки-пресеты (ps:), сценарии (sc:), голосовые макросы (mc:) и безопасные шаблоны агента (tp:). */
    fun catalogAll(app: JarvisApp): List<Pair<String, String>> {
        val res = ArrayList<Pair<String, String>>(catalog)
        com.jarvis.app.v8.Presets.list.forEach { res += ("ps:" + it.id) to it.title }
        com.jarvis.app.data.UserScenarios.list(app.prefs).forEach { res += ("sc:" + it.id) to ("Сценарий: " + it.name) }
        Macros.names(app).forEach { res += ("mc:" + it) to ("Макрос: " + it) }
        com.jarvis.app.v8.AgentTemplates.list.filter { !it.risky && it.argHint.isBlank() }.forEach { res += ("tp:" + it.id) to ("Агент: " + it.title) }
        return res
    }

    private fun isDynamic(id: String) = dynamicPrefixes.any { id.startsWith(it) } && id.length > 3

    /** Включённые плитки в порядке пользователя: от 2 до 6. */
    fun enabled(): List<String> {
        val ids = IslandPrefs.s("quickTiles").split(',').map { it.trim() }
            .filter { id -> catalog.any { it.first == id } || isDynamic(id) }.distinct().take(6)
        return if (ids.size >= 2) ids else DEFAULT.split(',')
    }

    fun label(app: JarvisApp, id: String): String = if (isDynamic(id)) dynamicLabel(app, id) else staticLabel(app, id)

    private fun dynamicLabel(app: JarvisApp, id: String): String {
        val key = id.substring(3)
        return when (id.substring(0, 3)) {
            "ps:" -> com.jarvis.app.v8.Presets.list.firstOrNull { it.id == key }?.title?.let {
                if (com.jarvis.app.v8.Presets.active(app) == key) "$it: вкл" else it
            } ?: key
            "sc:" -> com.jarvis.app.data.UserScenarios.byId(app.prefs, key)?.name?.replaceFirstChar { it.uppercase() } ?: "Сценарий"
            "mc:" -> key.replaceFirstChar { it.uppercase() }
            else -> com.jarvis.app.v8.AgentTemplates.byId(key)?.title ?: "Агент"
        }
    }

    private fun staticLabel(app: JarvisApp, id: String): String = when (id) {
        "dnd" -> if (dndOn(app)) "Звук: вернуть" else "Без звука"
        "torch" -> if (QuickPanel.torchOn) "Фонарик вык." else "Фонарик"
        "bip" -> if (com.jarvis.app.bip.BipHost.inIsland) "Bip: вернуть" else if (com.jarvis.app.bip.BipPrefs.enabled(app)) "Bip: вкл" else "Bip: выкл"
        "road" -> if (IslandPrefs.b("roadManual")) "В дороге: вкл" else "В дороге"
        "launch" -> IslandPrefs.s("quickApp").takeIf { it.isNotBlank() }?.let { IslandUtil.appLabel(app, it) } ?: "Приложение"
        else -> catalog.firstOrNull { it.first == id }?.second ?: id
    }

    /** Плитки-переключатели не закрывают панель, а обновляют подписи. */
    fun isToggle(id: String) = id.startsWith("ps:") || id == "dnd" || id == "rotate" || id == "torch" || id == "road" || id == "bip"

    private fun dndOn(app: JarvisApp): Boolean = try {
        app.getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    } catch (_: Exception) {
        false
    }

    private fun open(app: JarvisApp, intent: Intent) {
        try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    private fun runDynamic(app: JarvisApp, id: String) {
        val key = id.substring(3)
        when (id.substring(0, 3)) {
            "ps:" -> com.jarvis.app.v8.Presets.toggle(app, key)
            "sc:" -> {
                val sc = com.jarvis.app.data.UserScenarios.byId(app.prefs, key)
                if (sc == null) IslandApi.note("Сценарий", "Не найден.") else
                    com.jarvis.app.v8.ScenarioEngine.run(app, com.jarvis.app.v8.Automation("scenario", sc.id, sc.name, sc.auto, sc.conditions, sc.steps), "quick")
            }
            "mc:" -> {
                val a = com.jarvis.app.v8.Automations.byRef(app, "macro", key)
                if (a == null) IslandApi.note("Макрос", "Не найден.") else com.jarvis.app.v8.ScenarioEngine.run(app, a, "quick")
            }
            else -> com.jarvis.app.v8.AgentTemplates.byId(key)?.let { com.jarvis.app.v8.AgentTemplates.start(app, it) }
        }
    }

    fun run(app: JarvisApp, id: String) {
        try {
            if (isDynamic(id)) {
                runDynamic(app, id)
                return
            }
            when (id) {
                "track" -> TrackId.identify(app)
                "bip" -> if (com.jarvis.app.bip.BipHost.inIsland) com.jarvis.app.bip.BipHost.releaseFromIsland() else com.jarvis.app.bip.BipHost.toggleEnabled(app)
                "studio" -> if (HookRecorder.recording) HookRecorder.stop(app) else HookRecorder.start(app)
                "clip" -> ClipProbeActivity.start(app, force = true, mode = "qr")
                "xray" -> XRay.run(app)
                "dnd" -> {
                    val nm = app.getSystemService(NotificationManager::class.java)
                    if (!nm.isNotificationPolicyAccessGranted) {
                        IslandApi.note("Без звука", "Разрешите доступ к режиму «Не беспокоить».")
                        open(app, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    } else {
                        val on = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
                        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_ALARMS)
                    }
                }
                "rotate" -> {
                    if (!Settings.System.canWrite(app)) {
                        IslandApi.note("Автоповорот", "Разрешите изменение системных настроек.")
                        open(app, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + app.packageName)))
                    } else {
                        val cr = app.contentResolver
                        val cur = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
                        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1 - cur)
                        IslandApi.note("Автоповорот", if (cur == 1) "Выключен" else "Включён", 1500L)
                    }
                }
                "shot" -> {
                    IslandBus.remove("quick")
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        val svc = JarvisA11yService.instance
                        if (svc == null || Build.VERSION.SDK_INT < 28) {
                            IslandApi.note("Скриншот", "Включите «Зрение и управление экраном».")
                        } else {
                            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                        }
                    }, 450L)
                }
                "launch" -> {
                    val pkg = IslandPrefs.s("quickApp")
                    val intent = if (pkg.isBlank()) null else app.packageManager.getLaunchIntentForPackage(pkg)
                    if (intent == null) IslandApi.note("Запуск", "Выберите приложение: Настройки → Динамический остров.") else open(app, intent)
                }
                "road" -> {
                    IslandPrefs.set(app, "roadManual", !IslandPrefs.b("roadManual"), refresh = false)
                    RoadMode.sync(app)
                }
                "timer5", "timer15" -> {
                    val sec = if (id == "timer5") 300 else 900
                    open(app, Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, sec)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, "Быстрый таймер")
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
                    IslandApi.note("Таймер", "Запущен на ${sec / 60} мин", 2000L)
                }
                "torch" -> QuickPanel.toggleTorch(app)
                "wifi" -> QuickPanel.openWifi(app)
                "clipstack" -> QuickPanel.clipStack(app)
                "note" -> QuickPanel.note(app)
                "calc" -> QuickPanel.calculator(app)
            }
        } catch (_: Exception) {
            IslandApi.note("Быстрые действия", "Не удалось выполнить действие.")
        }
    }
}

/** Панель быстрого управления: настраиваемый список плиток (2–6). */
object QuickPanel {
    var torchOn = false
        private set

    private fun notePrefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("birfort_island_note", Context.MODE_PRIVATE)

    fun show(app: JarvisApp) {
        val tiles = QuickTiles.enabled()
        val mapped = tiles.map { id ->
            IslandAction(QuickTiles.label(app, id), Tone.NEUTRAL, dismissAfter = !QuickTiles.isToggle(id)) {
                QuickTiles.run(app, id)
                if (QuickTiles.isToggle(id)) show(app)
            }
        }
        IslandBus.post(IslandItem("quick", Kind.QUICK).apply {
            title = "Быстрое управление"
            ttlMs = 20_000L
            chips = mapped.take(3)
            actions = mapped.drop(3).take(3)
        })
    }

    /** Мини-буфер: последние 3–4 скопированных фрагмента, тап копирует нужный заново. */
    fun clipStack(app: JarvisApp) {
        val items = IslandClip.historyItems().take(4)
        if (items.isEmpty()) {
            IslandApi.note("Буфер обмена", "Пока пусто: скопируйте что-нибудь.", 2500L)
            return
        }
        val mapped = items.map { full ->
            IslandAction(full.replace('\n', ' ').trim().take(18).ifBlank { "…" }, Tone.NEUTRAL, dismissAfter = true) {
                IslandClip.setClipboard(app, full)
                IslandApi.note("Буфер обмена", "Скопировано", 1200L)
            }
        }
        IslandBus.post(IslandItem("clipstack", Kind.QUICK).apply {
            title = "Буфер обмена"
            subtitle = "Нажмите, чтобы скопировать снова"
            ttlMs = 15_000L
            chips = mapped.take(3)
            actions = mapped.drop(3)
        })
    }

    fun toggleTorch(app: JarvisApp) {
        try {
            val cm = app.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull() ?: return
            torchOn = !torchOn
            cm.setTorchMode(id, torchOn)
        } catch (_: Exception) {
            torchOn = false
            IslandApi.note("Фонарик", "Не удалось переключить фонарик.")
        }
    }

    fun openWifi(app: JarvisApp) {
        val intents = listOf(Intent(Settings.Panel.ACTION_WIFI), Intent(Settings.ACTION_WIFI_SETTINGS))
        for (i in intents) {
            try {
                app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
    }

    /** Закреплённая заметка-шпаргалка: показать, а если пусто или нажали «Изменить» — ввести. */
    fun note(app: JarvisApp) {
        val saved = notePrefs(app).getString("note", "").orEmpty()
        if (saved.isBlank()) {
            editNote(app, "")
            return
        }
        IslandBus.post(IslandItem("note_pin", Kind.ANSWER).apply {
            title = "Заметка"
            subtitle = "Закреплена"
            body = saved
            ttlMs = 40_000L
            actions = listOf(
                IslandAction("Изменить", Tone.ACCENT, dismissAfter = false) { editNote(app, saved) },
                IslandAction("Очистить", Tone.DANGER) { notePrefs(app).edit().remove("note").apply() }
            )
        })
    }

    private fun editNote(app: JarvisApp, current: String) {
        IslandInput.request(app, "Закреплённая заметка", "Текст шпаргалки", current) { text ->
            notePrefs(app).edit().putString("note", text).apply()
            note(app)
        }
    }

    fun calculator(app: JarvisApp) {
        IslandInput.request(app, "Калькулятор", "Например: 12*(3+4) или 15% от 240") { expr ->
            val result = Calc.eval(expr)
            IslandApi.answer(app, if (result == null) "Не удалось посчитать: $expr" else "$expr = $result", "Калькулятор", "Результат")
        }
    }
}

/** Небольшой калькулятор: + − * / ^, скобки и проценты вида «15% от 240». */
object Calc {
    fun eval(raw: String): String? {
        var s = raw.lowercase().replace(',', '.').replace('×', '*').replace('÷', '/').replace(" ", "")
        val pct = Regex("""^(\d+(?:\.\d+)?)%от(\d+(?:\.\d+)?)$""").matchEntire(s)
        if (pct != null) return fmt(pct.groupValues[1].toDouble() * pct.groupValues[2].toDouble() / 100.0)
        s = s.replace(Regex("""(\d+(?:\.\d+)?)%"""), "($1/100)")
        return try {
            val p = Parser(s)
            val v = p.expr()
            if (p.pos != s.length || v.isNaN() || v.isInfinite()) null else fmt(v)
        } catch (_: Exception) {
            null
        }
    }

    private fun fmt(v: Double): String =
        if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else "%.8f".format(v).trimEnd('0').trimEnd('.')

    private class Parser(val s: String) {
        var pos = 0

        fun expr(): Double {
            var v = term()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]
                val r = term()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        private fun term(): Double {
            var v = power()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/')) {
                val op = s[pos++]
                val r = power()
                v = if (op == '*') v * r else v / r
            }
            return v
        }

        private fun power(): Double {
            val b = unary()
            if (pos < s.length && s[pos] == '^') {
                pos++
                return Math.pow(b, power())
            }
            return b
        }

        private fun unary(): Double {
            if (pos < s.length && s[pos] == '-') {
                pos++
                return -unary()
            }
            if (pos < s.length && s[pos] == '+') {
                pos++
                return unary()
            }
            if (pos < s.length && s[pos] == '(') {
                pos++
                val v = expr()
                if (pos >= s.length || s[pos] != ')') throw IllegalStateException("paren")
                pos++
                return v
            }
            val st = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            if (st == pos) throw IllegalStateException("num")
            return s.substring(st, pos).toDouble()
        }
    }
}
