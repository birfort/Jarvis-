package com.jarvis.app.island

import android.os.SystemClock
import com.jarvis.app.agent.AgentControl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Плашка «Подтвердить действие?» в острове с кнопками «Да» / «Отмена».
 * В отличие от [IslandConfirm] не выполняет действие по таймеру: молчание — это отказ.
 */
object IslandDecision {
    suspend fun ask(title: String, detail: String, seconds: Int = 60): Boolean {
        val answer = CompletableDeferred<Boolean>()
        val total = seconds.coerceIn(5, 120) * 1000L
        val item = IslandItem(IslandBus.CONFIRM_ID, Kind.CONFIRM).apply {
            this.title = title
            this.body = detail
            this.durationMs = total
            this.actions = listOf(
                IslandAction("Да", Tone.POSITIVE, dismissAfter = false) { answer.complete(true) },
                IslandAction("Отмена", Tone.DANGER, dismissAfter = false) { answer.complete(false) }
            )
        }
        IslandBus.post(item)
        val end = SystemClock.elapsedRealtime() + total
        try {
            while (true) {
                if (AgentControl.cancel.get() || SystemClock.elapsedRealtime() > end) return false
                // ответ приходит сразу, таймаут нужен только для проверки отмены
                withTimeoutOrNull(200L) { answer.await() }?.let { return it }
            }
        } finally {
            IslandBus.remove(IslandBus.CONFIRM_ID)
        }
    }
}
