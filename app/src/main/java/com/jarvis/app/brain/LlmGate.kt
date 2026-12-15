package com.jarvis.app.brain

import java.net.HttpURLConnection

/** Один активный HTTP-запрос к модели. «Стоп» рвёт сокет, не дожидаясь таймаута. */
object LlmGate {
    @Volatile
    var cancelled: Boolean = false

    @Volatile
    var connection: HttpURLConnection? = null

    fun begin() {
        cancelled = false
    }

    fun cancel() {
        cancelled = true
        JarvisBrain.cancelActive()
        try {
            connection?.disconnect()
        } catch (_: Exception) {
        }
    }

    fun attach(conn: HttpURLConnection) {
        connection = conn
        if (cancelled) {
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    fun detach(conn: HttpURLConnection) {
        if (connection === conn) connection = null
    }
}
