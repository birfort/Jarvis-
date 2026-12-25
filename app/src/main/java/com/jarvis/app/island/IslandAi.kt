package com.jarvis.app.island

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.ChatTurn
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.LlmClient
import com.jarvis.app.brain.LlmGate
import com.jarvis.app.brain.V6Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

/**
 * Общий помощник острова для запросов к ИИ. С v8.0 работает через единый роутер [JarvisBrain] (app.v6):
 * Groq, OpenRouter или локальная LLM по тем же ключам, что и весь Джарвис.
 */
object IslandAi {
    private val legacy = LlmClient()
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())

    private const val TAG = "IslandAi"
    /** Не больше двух LLM-запросов одновременно. */
    private val slots = java.util.concurrent.Semaphore(2, true)

    /** Хоть один провайдер ядра настроен. */
    fun hasProvider(app: JarvisApp): Boolean = V6Provider.entries.any { app.v6.ready(it) }

    /** Ядро v6.0 или, для старых установок, прежний ключ из «Мозга». */
    fun hasKey(app: JarvisApp): Boolean = hasProvider(app) || app.secure.hasKey()

    /** Блокирующий вызов: только из фонового потока. */
    fun ask(app: JarvisApp, system: String, user: String, maxTokens: Int = 450): String {
        val text = user.take(8000)
        slots.acquire() // прерывается при отмене внутри runInterruptible
        try {
            if (hasProvider(app)) {
                LlmGate.begin()
                return JarvisBrain.complete(
                    app.v6, system, listOf(ChatTurn("user", text)), maxTokens, temperature = 0.7, readTimeoutSec = 45
                ).trim()
            }
            return legacy.complete(app.secure.config(), system, text, maxTokens).trim()
        } finally {
            slots.release()
        }
    }

    fun launch(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "Фоновый запрос не выполнен", e)
        }
    }

    fun ui(block: () -> Unit) {
        main.post(block)
    }

    /** При остановке службы: не оставляем висеть фоновые запросы. */
    fun cancelAll() {
        job.cancelChildren()
    }
}
