package com.jarvis.app.business

import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.ToolCall
import com.jarvis.app.memory.ClientProject
import com.jarvis.app.memory.MemoryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Мини-CRM голосом: «Запиши заказ на лендинг за 15 000, сдать в пятницу», «Сколько я заработал за месяц?». Числа считаются кодом, не моделью. */
object CrmEngine {
    private val dayFmt = SimpleDateFormat("d MMM", Locale("ru"))
    private val dayFull = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun statusTitle(s: String) = when (s) {
        "wait_pay" -> "ждёт оплату"
        "done" -> "завершён"
        else -> "в работе"
    }

    fun nextStatus(s: String) = when (s) {
        "in_work" -> "wait_pay"
        "wait_pay" -> "done"
        else -> "in_work"
    }

    fun money(v: Double, currency: String = "грн"): String {
        val n = String.format(Locale("ru"), "%,.0f", v).replace('\u00A0', ' ').replace('\u202F', ' ')
        return "$n $currency"
    }

    fun deadlineLabel(ms: Long): String = if (ms <= 0L) "без срока" else dayFmt.format(Date(ms))

    private fun normStatus(raw: String?): String? {
        val s = raw?.lowercase()?.trim().orEmpty()
        if (s.isBlank()) return null
        return when {
            s.contains("wait") || s.contains("оплат") || s.contains("ждёт") || s.contains("ждет") -> "wait_pay"
            s.contains("done") || s.contains("заверш") || s.contains("закры") || s.contains("готов") -> "done"
            s.contains("work") || s.contains("работ") -> "in_work"
            else -> null
        }
    }

    private fun parseDeadline(raw: String?): Long {
        val s = raw?.trim().orEmpty()
        if (s.isBlank()) return 0L
        return try {
            val d = dayFull.parse(s) ?: return 0L
            Calendar.getInstance().apply {
                time = d
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        } catch (_: Exception) {
            0L
        }
    }

    private fun tokens(s: String): Set<String> =
        s.lowercase().replace('ё', 'е').split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.map { it.take(5) }.toSet()

    private fun find(all: List<ClientProject>, query: String): ClientProject? {
        val q = tokens(query)
        if (q.isEmpty()) return all.firstOrNull { it.status != "done" }
        return all.map { p ->
            val t = tokens(p.title + " " + p.client)
            Triple(p, t.count { it in q }, if (p.status != "done") 1 else 0)
        }.filter { it.second > 0 }.sortedWith(compareByDescending<Triple<ClientProject, Int, Int>> { it.second }.thenByDescending { it.third }).firstOrNull()?.first
    }

    private fun periodRange(period: String): Pair<Long, Long> {
        val now = System.currentTimeMillis()
        val c = Calendar.getInstance()
        return when (period) {
            "week" -> (now - 7L * 86_400_000L) to now
            "year" -> c.apply { set(Calendar.DAY_OF_YEAR, 1); zero() }.timeInMillis to now
            "all" -> 0L to now
            else -> c.apply { set(Calendar.DAY_OF_MONTH, 1); zero() }.timeInMillis to now
        }
    }

    private fun Calendar.zero() {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    suspend fun handle(app: JarvisApp, call: ToolCall): String = withContext(Dispatchers.IO) {
        val dao = MemoryManager.database().crm()
        val p = call.params
        val now = System.currentTimeMillis()
        val currency = p.optString("currency", "грн").ifBlank { "грн" }
        when (p.optString("op", "list").lowercase()) {
            "add" -> {
                val title = p.optString("title").trim()
                if (title.isBlank()) return@withContext "Как назвать заказ?"
                val amount = p.optDouble("amount", 0.0).let { if (it.isNaN() || it < 0) 0.0 else it }
                val deadline = parseDeadline(p.optString("deadline"))
                val status = normStatus(p.optString("status")) ?: "in_work"
                dao.insert(
                    ClientProject(
                        title = title.take(120), client = p.optString("client").trim().take(80), amount = amount,
                        status = status, deadline = deadline, createdAt = now, updatedAt = now,
                        closedAt = if (status == "done") now else 0L
                    )
                )
                "Записал заказ «$title»: ${money(amount, currency)}, срок: ${deadlineLabel(deadline)}."
            }
            "update" -> {
                val all = dao.all()
                val found = find(all, p.optString("title")) ?: return@withContext "Не нашёл такой заказ."
                val status = normStatus(p.optString("status")) ?: found.status
                val amount = if (p.has("amount") && !p.isNull("amount")) p.optDouble("amount", found.amount) else found.amount
                val deadline = if (p.optString("deadline").isNotBlank()) parseDeadline(p.optString("deadline")) else found.deadline
                val upd = found.copy(
                    amount = amount, status = status, deadline = deadline, updatedAt = now,
                    closedAt = if (status == "done" && found.status != "done") now else if (status != "done") 0L else found.closedAt,
                    remindedAt = if (deadline != found.deadline) 0L else found.remindedAt
                )
                dao.update(upd)
                "Обновил «${found.title}»: ${money(upd.amount, currency)}, ${statusTitle(upd.status)}, срок: ${deadlineLabel(upd.deadline)}."
            }
            "close" -> {
                val found = find(dao.all(), p.optString("title")) ?: return@withContext "Не нашёл такой заказ."
                dao.update(found.copy(status = "done", closedAt = now, updatedAt = now))
                "Закрыл «${found.title}». В доход: ${money(found.amount, currency)}."
            }
            "income" -> {
                val period = p.optString("period", "month").lowercase()
                val (from, to) = periodRange(period)
                val earned = dao.earned(from, to)
                val waiting = dao.sumByStatus("wait_pay")
                val inWork = dao.sumByStatus("in_work")
                val label = when (period) {
                    "week" -> "за неделю"
                    "year" -> "с начала года"
                    "all" -> "за всё время"
                    else -> "за этот месяц"
                }
                "Заработано $label: ${money(earned, currency)}. Ждут оплату: ${money(waiting, currency)}. В работе: ${money(inWork, currency)}."
            }
            else -> {
                val active = dao.all().filter { it.status != "done" }
                if (active.isEmpty()) "Открытых заказов нет."
                else "Открытые заказы (${active.size}): " + active.take(8).joinToString("; ") {
                    "${it.title} — ${money(it.amount, currency)}, ${statusTitle(it.status)}, ${deadlineLabel(it.deadline)}"
                } + "."
            }
        }
    }
}
