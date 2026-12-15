package com.jarvis.app.player

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Единый OkHttp-клиент для всего аудиотракта: воспроизведение (OkHttpDataSource), поиск потоков (StreamResolver)
 * и запросы NewPipeExtractor. Один пул соединений и один набор настроек вместо трёх.
 *
 * callTimeout намеренно не задан: он ограничивает весь вызов вместе с чтением тела и оборвал бы трек посреди потока.
 * Редиректы (в том числе http → https) следуют автоматически: потоки Audius и CDN часто отвечают 302.
 */
object MediaHttp {

    /** Обычный мобильный Chrome: часть CDN отдаёт 403 на «самодельные» User-Agent. */
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Mobile Safari/537.36"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}
