package com.jarvis.app.island

import android.os.SystemClock
import com.jarvis.app.agent.AgentControl
import kotlinx.coroutines.delay

/**
 * Подтверждение действия в острове: обратный отсчёт и кнопки «Отмена» / «Сразу».
 * Возвращает true, если действие можно выполнять.
 */
object IslandConfirm {
    @Volatile private var cancelled = false
    @Volatile private var skipped = false

    suspend fun await(
        title: String,
        detail: String,
        seconds: Int = 3,
        extraCancel: () -> Boolean = { false },
        onTick: (Int) -> Unit = {}
    ): Boolean {
        cancelled = false
        skipped = false
        val total = seconds.coerceIn(1, 10) * 1000L
        val item = IslandItem(IslandBus.CONFIRM_ID, Kind.CONFIRM).apply {
            this.title = title
            this.body = detail
            this.durationMs = total
            this.actions = listOf(
                IslandAction("Отмена", Tone.DANGER, dismissAfter = false) { cancelled = true },
                IslandAction("Сразу", Tone.ACCENT, dismissAfter = false) { skipped = true }
            )
        }
        IslandBus.post(item)
        val start = item.postedAt
        var lastLeft = -1
        try {
            while (true) {
                if (cancelled || extraCancel() || AgentControl.cancel.get()) return false
                if (skipped) return true
                val elapsed = SystemClock.elapsedRealtime() - start
                if (elapsed >= total) return true
                val left = ((total - elapsed + 999) / 1000).toInt()
                if (left != lastLeft) {
                    lastLeft = left
                    onTick(left)
                }
                delay(40)
            }
        } finally {
            IslandBus.remove(IslandBus.CONFIRM_ID)
        }
    }

    /**
     * v8.0: обязательное подтверждение для важных действий (отправка, удаление, оплата).
     * В отличие от [await] молчание — это отказ: без нажатия «Подтвердить» действие не выполняется.
     */
    suspend fun require(
        title: String,
        detail: String,
        timeoutSeconds: Int = 20,
        extraCancel: () -> Boolean = { false }
    ): Boolean {
        cancelled = false
        skipped = false
        val total = timeoutSeconds.coerceIn(5, 60) * 1000L
        val item = IslandItem(IslandBus.CONFIRM_ID, Kind.CONFIRM).apply {
            this.title = title
            this.subtitle = "Нужно ваше подтверждение"
            this.body = detail
            this.durationMs = total
            this.actions = listOf(
                IslandAction("Отмена", Tone.DANGER, dismissAfter = false) { cancelled = true },
                IslandAction("Подтвердить", Tone.POSITIVE, dismissAfter = false) { skipped = true }
            )
        }
        IslandBus.post(item)
        val start = item.postedAt
        try {
            while (true) {
                if (cancelled || extraCancel() || AgentControl.cancel.get()) return false
                if (skipped) return true
                if (SystemClock.elapsedRealtime() - start >= total) return false
                delay(60)
            }
        } finally {
            IslandBus.remove(IslandBus.CONFIRM_ID)
        }
    }
}
