package com.jarvis.app.island

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Живой перевод субтитров иностранных видео: читает субтитры с экрана через службу доступности
 * и показывает русский перевод в острове. Текст субтитров уходит в публичный эндпоинт Google Translate.
 */
object VideoSubTranslator {
    private val pkgs = setOf(
        "com.google.android.youtube", "app.revanced.android.youtube", "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill", "tv.twitch.android.app", "com.android.chrome", "org.mozilla.firefox",
        "org.telegram.messenger", "org.telegram.messenger.web", "com.exteragram.messenger"
    )
    private val ignored = setOf(
        "subscribe", "share", "like", "dislike", "comments", "pause", "play", "settings", "skip", "next",
        "download", "save", "reply", "cancel", "autoplay", "subtitles", "captions", "quality", "speed", "live"
    )
    private val timecode = Regex("""^\s*\d{1,2}:\d{2}(:\d{2})?(\s*[/•]\s*\d{1,2}:\d{2}(:\d{2})?)?\s*$""")

    private val cache = LruCache<String, String>(200)
    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var lastScan = 0L
    private var lastOrig = ""
    private val clearTask = Runnable { clear() }

    /** Быстрая проверка, нужен ли разбор экрана для этого события. */
    fun wants(pkg: String): Boolean {
        if (!IslandPrefs.b("videoTrans") || pkg !in pkgs || !MediaIslandController.playing) return false
        val now = System.currentTimeMillis()
        if (now - lastScan < 150L) return false
        lastScan = now
        return true
    }

    /** Вызывается из службы доступности; leave вызывается при выходе из видеоприложения. */
    fun onScreen(pkg: String, root: AccessibilityNodeInfo?, screenH: Int) {
        if (root == null || screenH <= 0) return
        val found = try {
            findSubtitle(root, (screenH * 0.08f).toInt(), (screenH * 0.56f).toInt())
        } catch (_: Exception) {
            null
        }
        if (found == null) {
            if (lastOrig.isNotEmpty()) {
                main.removeCallbacks(clearTask)
                main.postDelayed(clearTask, 2500L)
            }
            return
        }
        main.removeCallbacks(clearTask)
        if (found == lastOrig) return
        lastOrig = found
        pending?.let { main.removeCallbacks(it) }
        val r = Runnable { translate(found) }
        pending = r
        main.postDelayed(r, 280L)
    }

    fun leave(pkg: String) {
        if (pkg !in pkgs && lastOrig.isNotEmpty()) clear()
    }

    fun clear() {
        pending?.let { main.removeCallbacks(it) }
        pending = null
        lastOrig = ""
        if (MediaIslandController.videoSubRu.isNotEmpty() || MediaIslandController.videoSubOrig.isNotEmpty()) {
            MediaIslandController.videoSubOrig = ""
            MediaIslandController.videoSubRu = ""
            IslandBus.touch()
        }
    }

    private fun isForeign(t: String): Boolean {
        var letters = 0
        var cyr = 0
        for (ch in t) {
            if (ch.isLetter()) {
                letters++
                if (ch in 'а'..'я' || ch in 'А'..'Я' || ch == 'ё' || ch == 'Ё') cyr++
            }
        }
        return letters >= 4 && cyr * 5 < letters
    }

    /** Самая нижняя подходящая строка в области видео (8%–56% высоты экрана). */
    private fun findSubtitle(root: AccessibilityNodeInfo, top: Int, bottom: Int): String? {
        var best: String? = null
        var bestBottom = -1
        val rect = Rect()
        var budget = 500
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && budget > 0) {
            val n = stack.removeLast()
            budget--
            val txt = (n.text ?: n.contentDescription)?.toString()?.trim()
            if (!txt.isNullOrEmpty() && n.isVisibleToUser && !n.isClickable && !n.isEditable &&
                txt.length in 6..180 && !timecode.matches(txt) && txt.lowercase() !in ignored && isForeign(txt)
            ) {
                n.getBoundsInScreen(rect)
                if (rect.top in top..bottom && rect.bottom > bestBottom) {
                    bestBottom = rect.bottom
                    best = txt
                }
            }
            for (i in 0 until n.childCount) {
                val child = n.getChild(i) ?: continue
                stack.addLast(child)
            }
        }
        return best
    }

    private fun translate(text: String) {
        val cached = cache.get(text)
        if (cached != null) {
            apply(text, cached)
            return
        }
        IslandAi.launch {
            val ru = try {
                request(text)
            } catch (_: Exception) {
                null
            }
            if (ru.isNullOrBlank()) return@launch
            cache.put(text, ru)
            IslandAi.ui { if (lastOrig == text) apply(text, ru) }
        }
    }

    /** Блокирующий перевод на русский (только из фонового потока) с общим кэшем. */
    fun translateBlocking(text: String): String? {
        cache.get(text)?.let { return it }
        val ru = request(text)
        if (!ru.isNullOrBlank()) cache.put(text, ru)
        return ru
    }

    private fun apply(orig: String, ru: String) {
        MediaIslandController.videoSubOrig = orig
        MediaIslandController.videoSubRu = ru
        IslandBus.touch()
    }

    private fun request(text: String): String? {
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=ru&dt=t&q=" +
            URLEncoder.encode(text, "UTF-8")
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 4000
            c.readTimeout = 5000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
            if (c.responseCode !in 200..299) return null
            val raw = c.inputStream.bufferedReader().use { it.readText() }
            val seg = JSONArray(raw).optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until seg.length()) sb.append(seg.optJSONArray(i)?.optString(0).orEmpty())
            sb.toString().trim().ifBlank { null }
        } finally {
            c.disconnect()
        }
    }
}
