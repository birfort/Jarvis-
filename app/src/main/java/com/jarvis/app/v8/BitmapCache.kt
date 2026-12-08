package com.jarvis.app.v8

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.util.LruCache

/**
 * v8.0: LRU-кэш обложек треков и аватаров уведомлений с ограничением по памяти (1/16 кучи, не больше 24 МБ).
 * Bitmap не recycle-им: их могут держать view. Чистится по onTrimMemory и при остановке службы.
 */
object BitmapCache {
    private val limitKb: Int = (Runtime.getRuntime().maxMemory() / 1024 / 16).coerceIn(2048L, 24L * 1024L).toInt()

    private val cache = object : LruCache<String, Bitmap>(limitKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun get(key: String): Bitmap? = cache.get(key)?.takeIf { !it.isRecycled }

    fun put(key: String, bmp: Bitmap) {
        if (!bmp.isRecycled) cache.put(key, bmp)
    }

    /** Достать из кэша или создать. null из [make] не кэшируется. */
    inline fun getOrPut(key: String, make: () -> Bitmap?): Bitmap? {
        get(key)?.let { return it }
        val b = make() ?: return null
        put(key, b)
        return b
    }

    fun clear() {
        cache.evictAll()
    }

    fun sizeKb(): Int = cache.size()

    fun onTrim(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> cache.evictAll()
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> cache.trimToSize(cache.size() / 4)
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> cache.trimToSize(cache.size() / 2)
        }
    }
}
