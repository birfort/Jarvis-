package com.jarvis.app.cloud

import okhttp3.OkHttpClient

/** Общая база: клиенты от newBuilder() делят пул соединений и диспетчер. */
object SharedHttp {
    val base: OkHttpClient by lazy { OkHttpClient() }
}
