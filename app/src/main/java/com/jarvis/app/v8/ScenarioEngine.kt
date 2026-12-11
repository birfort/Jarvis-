package com.jarvis.app.v8

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import com.jarvis.app.JarvisApp
import com.jarvis.app.island.IslandUtil
import com.jarvis.app.island.Macros
import com.jarvis.app.data.UserScenarios
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

/** Все автоматизации приложения одним списком: сценарии и записанные голосом макросы. */
object Automations {
    fun all(app: JarvisApp): List<Automation> {
        val res = ArrayList<Automation>()
        for (s in UserScenarios.list(app.prefs)) {
            res += Automation("scenario", s.id, s.name, s.auto, s.conditions, s.steps)
        }
        val macros = Macros.all(app)
        for ((name, steps) in macros) {
            val (auto, conds) = Macros.autoOf(app, name)
            res += Automation("macro", name, name, auto, conds, steps)
        }
        return res
    }

    fun find(app: JarvisApp, phrase: String): Automation? {
        UserScenarios.find(app.prefs, phrase)?.let { s ->
            return Automation("scenario", s.id, s.name, s.auto, s.conditions, s.steps)
        }
        Macros.find(app, phrase.lowercase())?.let { (name, steps) ->
            val (auto, conds) = Macros.autoOf(app, name)
            return Automation("macro", name, name, auto, conds, steps)
        }
        return null
    }

    fun byRef(app: JarvisApp, kind: String, id: String): Automation? = all(app).firstOrNull { it.kind == kind && it.id == id }
}

/**
 * Движок цепочек «Триггер → Условие → Действия»: последовательные шаги с паузами, проверки условий,
 * журнал выполнения. Каждая автоматизация идёт в своей корутине, повторный запуск пока идёт первый игнорируется.
 */
object ScenarioEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val lastStart = ConcurrentHashMap<String, Long>()

    fun isRunning(a: Automation): Boolean = jobs[a.kind + ":" + a.id]?.isActive == true

    /** source: manual, voice, quick или имя события — для журнала. Не-ручные запуски защищены от дребезга 2,5 с. */
    fun run(app: JarvisApp, a: Automation, source: String): Boolean {
        val key = a.kind + ":" + a.id
        if (jobs[key]?.isActive == true) {
            MacroLog.add(a.name, "Пропущен: уже выполняется", false)
            return false
        }
        val now = SystemClock.elapsedRealtime()
        if (source != "manual" && source != "voice" && source != "quick" && now - (lastStart[key] ?: 0L) < 2500L) return false
        lastStart[key] = now
        jobs[key] = scope.launch {
            try {
                execute(app, a, source)
            } catch (e: CancellationException) {
                MacroLog.add(a.name, "Остановлен", false)
                throw e
            } catch (e: Exception) {
                MacroLog.add(a.name, "Сбой: " + (e.message ?: e.javaClass.simpleName), false)
            } finally {
                jobs.remove(key)
            }
        }
        return true
    }

    /** Запуск по фразе: сначала сценарии, затем голосовые макросы. true — нашлось и стартовало. */
    fun runByPhrase(app: JarvisApp, phrase: String, source: String = "voice"): Boolean {
        val a = Automations.find(app, phrase) ?: return false
        return run(app, a, source)
    }

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
    }

    private suspend fun execute(app: JarvisApp, a: Automation, source: String) {
        MacroLog.add(a.name, "Старт ($source)")
        FeedbackProfile.fire(FeedbackProfile.Event.MACRO)
        for (c in a.conds) {
            if (!check(app, c)) {
                MacroLog.add(a.name, "Условие не выполнено: ${c.label()}. Сценарий пропущен.")
                return
            }
        }
        var n = 0
        for (raw in a.steps) {
            n++
            when (val step = StepParser.parse(raw)) {
                is Step.Delay -> {
                    MacroLog.add(a.name, "Шаг $n: пауза ${step.ms / 1000.0} с")
                    delay(step.ms)
                }
                is Step.Guard -> {
                    val ok = check(app, step.cond)
                    MacroLog.add(a.name, "Шаг $n: проверка «${step.cond.label()}» — " + if (ok) "да" else "нет, остановлено", ok)
                    if (!ok) return
                }
                is Step.PresetStep -> {
                    val done = withContext(Dispatchers.Main) { Presets.activate(app, step.id) }
                    MacroLog.add(a.name, "Шаг $n: пресет ${step.id}" + if (done) "" else " — неизвестный пресет", done)
                }
                is Step.Cmd -> {
                    try {
                        withContext(Dispatchers.Main) { app.center.runAutomation(step.text) }
                        MacroLog.add(a.name, "Шаг $n: ${step.text.take(60)}")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        MacroLog.add(a.name, "Шаг $n: ${step.text.take(40)} — ошибка: ${e.message ?: "сбой"}", false)
                    }
                    delay(700)
                }
            }
        }
        MacroLog.add(a.name, "Готово: $n шаг(ов)")
    }

    // ------------------------------------------------------------------ условия

    fun check(ctx: Context, c: Cond): Boolean {
        val raw = try {
            when (c.type) {
                "time_between" -> timeBetween(c.arg)
                "battery_below" -> batteryLevel(ctx) in 0 until (c.arg.toIntOrNull() ?: 0)
                "battery_above" -> batteryLevel(ctx) > (c.arg.toIntOrNull() ?: 100)
                "charging" -> isCharging(ctx)
                "bt_connected" -> TriggerHub.btConnected(ctx, c.arg)
                "app_active" -> appActive(ctx, c.arg)
                else -> true
            }
        } catch (_: Exception) {
            false
        }
        return if (c.negate) !raw else raw
    }

    private fun minutes(hhmm: String): Int {
        val p = hhmm.trim().split(':')
        return (p.getOrNull(0)?.toIntOrNull() ?: 0).coerceIn(0, 23) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0).coerceIn(0, 59)
    }

    private fun timeBetween(range: String): Boolean {
        val parts = range.split('-')
        if (parts.size != 2) return false
        val from = minutes(parts[0])
        val to = minutes(parts[1])
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (from <= to) now in from until to else (now >= from || now < to)
    }

    private fun sticky(ctx: Context): Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    fun batteryLevel(ctx: Context): Int {
        val i = sticky(ctx) ?: return -1
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        return if (level < 0 || scale <= 0) -1 else level * 100 / scale
    }

    fun isCharging(ctx: Context): Boolean {
        val st = sticky(ctx)?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: return false
        return st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun appActive(ctx: Context, want: String): Boolean {
        val pkg = TriggerHub.currentPkg
        if (pkg.isBlank() || want.isBlank()) return false
        if (pkg.equals(want, true) || pkg.contains(want, true)) return true
        return IslandUtil.appLabel(ctx, pkg).contains(want, true)
    }
}
