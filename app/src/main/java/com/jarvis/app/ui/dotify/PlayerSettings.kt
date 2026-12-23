package com.jarvis.app.ui.dotify

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.jarvis.app.cloud.Tier
import com.jarvis.app.cloud.UNLIMITED
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Действия, которые можно повесить на жесты. */
object GestureAction {
    const val NONE = 0
    const val NEXT = 1
    const val PREV = 2
    const val LIKE = 3
    const val PLAY_PAUSE = 4
    const val OPEN_PLAYER = 5
    const val LYRICS = 6
    const val QUEUE = 7

    val all: List<Int> = listOf(NONE, NEXT, PREV, LIKE, PLAY_PAUSE, OPEN_PLAYER, LYRICS, QUEUE)

    fun label(id: Int): String = when (id) {
        NEXT -> "Следующий трек"
        PREV -> "Предыдущий трек"
        LIKE -> "Лайк"
        PLAY_PAUSE -> "Пауза / Играть"
        OPEN_PLAYER -> "Открыть плеер"
        LYRICS -> "Текст песни"
        QUEUE -> "Очередь"
        else -> "Ничего"
    }
}

/** Поверхности, на которых работают свайпы. */
object GestureSurface {
    const val LIBRARY = "library"
    const val QUEUE = "queue"
    const val MINI = "mini"
    const val PLAYER = "player"
    val all = listOf(LIBRARY, QUEUE, MINI, PLAYER)

    fun label(s: String): String = when (s) {
        LIBRARY -> "Библиотека"
        QUEUE -> "Очередь"
        MINI -> "Мини-плеер"
        else -> "Плеер"
    }
}

/** Целочисленная настройка с хранением в SharedPreferences. */
class IntPref(
    private val prefs: SharedPreferences,
    private val key: String,
    def: Int,
    private val max: Int
) {
    private val state = MutableStateFlow(prefs.getInt(key, def).coerceIn(0, max))
    val flow: StateFlow<Int> = state.asStateFlow()
    var value: Int
        get() = state.value
        set(v) {
            val x = v.coerceIn(0, max)
            state.value = x
            prefs.edit().putInt(key, x).apply()
        }
}

data class SavedPreset(val id: String, val name: String, val json: String)

/**
 * Всё, что относится к плееру, мини-плееру, жестам, своим пресетам и библиотеке ассетов.
 * Живёт внутри ThemeController (theme.player), хранится локально в SharedPreferences / filesDir.
 */
class PlayerSettings(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("jarvis_player_prefs", Context.MODE_PRIVATE)

    /** 0 по центру, 1 слева, 2 над обложкой. */
    val titlePos = IntPref(prefs, "title_pos", 0, 2)

    /** 0 значок, 1 круг, 2 скруглённый квадрат, 3 капсула. */
    val playShape = IntPref(prefs, "play_shape", 0, 3)

    /** 0 список, 1 компактный, 2 карточки. */
    val queueStyle = IntPref(prefs, "queue_style", 0, 2)

    /** 0 капсула, 1 стандартный, 2 минимализм, 3 колода. */
    val miniStyle = IntPref(prefs, "mini_style", 0, 3)

    /** 0 цвет обложки, 1 стекло, 2 акцент, 3 без фона. */
    val miniBg = IntPref(prefs, "mini_bg", 0, 3)

    /** 0 круг, 1 скруглённый квадрат. */
    val miniCover = IntPref(prefs, "mini_cover", 0, 1)

    /** 0 круглое, 1 мягкое, 2 острое. */
    val miniCorner = IntPref(prefs, "mini_corner", 0, 2)

    /** 0 заливка фона, 1 линия снизу, 2 нет. */
    val miniProgress = IntPref(prefs, "mini_progress", 0, 2)

    /** Параллакс текста от наклона: 1 вкл, 0 выкл. */
    val lyricsParallax = IntPref(prefs, "lyrics_parallax", 1, 1)

    val tapDouble = IntPref(prefs, "tap_double", GestureAction.LIKE, 7)
    val tapTriple = IntPref(prefs, "tap_triple", GestureAction.NEXT, 7)

    private val swipes = HashMap<String, IntPref>()

    private fun defaultSwipe(surface: String, left: Boolean): Int = when (surface) {
        GestureSurface.MINI, GestureSurface.PLAYER -> if (left) GestureAction.NEXT else GestureAction.PREV
        else -> GestureAction.NONE
    }

    fun swipe(surface: String, left: Boolean): IntPref = synchronized(swipes) {
        val k = "sw_${surface}_${if (left) "l" else "r"}"
        swipes.getOrPut(k) { IntPref(prefs, k, defaultSwipe(surface, left), 7) }
    }

    // ---------------- библиотека ассетов (свои курсоры бегунка) ----------------

    private fun assetDir(): File = File(app.filesDir, "player_assets").apply { mkdirs() }

    private val _assets = MutableStateFlow(listAssets())
    val assets: StateFlow<List<String>> = _assets.asStateFlow()

    private val _thumb = MutableStateFlow(prefs.getString("thumb", null)?.takeIf { File(assetDir(), it).exists() })

    /** Имя файла выбранного бегунка (или null — обычная точка). */
    val thumb: StateFlow<String?> = _thumb.asStateFlow()

    private fun listAssets(): List<String> =
        assetDir().listFiles { f -> f.isFile }?.map { it.name }?.sorted().orEmpty()

    fun assetPath(name: String?): String? = name?.let { File(assetDir(), it).takeIf { f -> f.exists() }?.absolutePath }

    /** 0 — ок, 1 — нет слотов на тарифе, 2 — плохой файл. */
    fun importAsset(uri: Uri, slotLimit: Int): Int {
        if (_assets.value.size >= slotLimit) return 1
        return try {
            val raw = app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "cursor.png"
            val safe = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val ok = listOf(".png", ".webp", ".jpg", ".jpeg").any { safe.endsWith(it, true) }
            if (!ok) return 2
            val out = File(assetDir(), safe)
            var total = 0L
            app.contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > 2L * 1024 * 1024) { out.delete(); return 2 }
                        o.write(buf, 0, n)
                    }
                }
            } ?: return 2
            val bmp = android.graphics.BitmapFactory.decodeFile(out.absolutePath)
            if (bmp == null) { out.delete(); return 2 }
            _assets.value = listAssets()
            setThumb(safe)
            0
        } catch (_: Exception) {
            2
        }
    }

    fun deleteAsset(name: String) {
        try { File(assetDir(), name).delete() } catch (_: Exception) {}
        _assets.value = listAssets()
        if (_thumb.value == name) setThumb(null)
    }

    fun setThumb(name: String?) {
        _thumb.value = name
        prefs.edit().apply { if (name == null) remove("thumb") else putString("thumb", name) }.apply()
    }

    // ---------------- пресеты ----------------

    private val _presets = MutableStateFlow(loadPresets())
    val presets: StateFlow<List<SavedPreset>> = _presets.asStateFlow()

    private fun loadPresets(): List<SavedPreset> = try {
        val arr = JSONArray(prefs.getString("presets_json", "[]") ?: "[]")
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            SavedPreset(o.getString("id"), o.getString("name"), o.getJSONObject("data").toString())
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun persistPresets(list: List<SavedPreset>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("data", JSONObject(it.json)))
        }
        prefs.edit().putString("presets_json", arr.toString()).apply()
        _presets.value = list
    }

    /** false — достигнут лимит тарифа. */
    fun savePreset(name: String, snapshot: JSONObject, tier: Tier): Boolean {
        val cur = _presets.value
        if (tier.limits.savedPresets < UNLIMITED && cur.size >= tier.limits.savedPresets) return false
        persistPresets(cur + SavedPreset(System.currentTimeMillis().toString(), name, snapshot.toString()))
        return true
    }

    fun deletePreset(id: String) = persistPresets(_presets.value.filter { it.id != id })

    /** Что тариф больше не разрешает — откатываем (данные библиотеки не удаляем). */
    fun enforceTier(tier: Tier) {
        if (!tier.atLeast(Tier.APEX) && _thumb.value != null) setThumb(null)
    }

    fun snapshot(): JSONObject = JSONObject().apply {
        put("titlePos", titlePos.value); put("playShape", playShape.value); put("queueStyle", queueStyle.value)
        put("miniStyle", miniStyle.value); put("miniBg", miniBg.value); put("miniCover", miniCover.value)
        put("miniCorner", miniCorner.value); put("miniProgress", miniProgress.value)
        put("tapDouble", tapDouble.value); put("tapTriple", tapTriple.value)
        GestureSurface.all.forEach {
            put("swl_$it", swipe(it, true).value); put("swr_$it", swipe(it, false).value)
        }
    }

    fun restore(o: JSONObject) {
        titlePos.value = o.optInt("titlePos", titlePos.value)
        playShape.value = o.optInt("playShape", playShape.value)
        queueStyle.value = o.optInt("queueStyle", queueStyle.value)
        miniStyle.value = o.optInt("miniStyle", miniStyle.value)
        miniBg.value = o.optInt("miniBg", miniBg.value)
        miniCover.value = o.optInt("miniCover", miniCover.value)
        miniCorner.value = o.optInt("miniCorner", miniCorner.value)
        miniProgress.value = o.optInt("miniProgress", miniProgress.value)
        tapDouble.value = o.optInt("tapDouble", tapDouble.value)
        tapTriple.value = o.optInt("tapTriple", tapTriple.value)
        GestureSurface.all.forEach {
            swipe(it, true).value = o.optInt("swl_$it", swipe(it, true).value)
            swipe(it, false).value = o.optInt("swr_$it", swipe(it, false).value)
        }
    }
}

/** Снимок всей кастомизации (тема + плеер) для пресета. */
fun ThemeController.snapshotAll(): JSONObject = JSONObject().apply {
    put("preset", currentPreset.value.id)
    put("fontStyle", fontStyle.value)
    put("glassType", glassType.value)
    put("glassBlur", glassBlurDp.value.toDouble())
    put("glassAlpha", glassAlpha.value.toDouble())
    put("borderAlpha", borderAlpha.value.toDouble())
    put("canvasMode", canvasBgMode.value)
    put("dim", bgDimAlpha.value.toDouble())
    put("playerStyle", playerStyle.value)
    put("playerBg", playerBgStyle.value)
    put("seek", seekBarStyle.value)
    put("coverInCover", coverInCover.value)
    put("player", player.snapshot())
}

fun ThemeController.applySnapshot(o: JSONObject, tier: Tier) {
    o.optString("preset", "").takeIf { it.isNotBlank() }?.let { selectPreset(it) }
    setFontStyle(o.optInt("fontStyle", fontStyle.value))
    setGlassType(o.optInt("glassType", glassType.value))
    setGlassBlurDp(o.optDouble("glassBlur", glassBlurDp.value.toDouble()).toFloat())
    setGlassAlpha(o.optDouble("glassAlpha", glassAlpha.value.toDouble()).toFloat())
    setBorderAlpha(o.optDouble("borderAlpha", borderAlpha.value.toDouble()).toFloat())
    setCanvasBgMode(o.optInt("canvasMode", canvasBgMode.value))
    setBgDimAlpha(o.optDouble("dim", bgDimAlpha.value.toDouble()).toFloat())
    setPlayerStyle(o.optInt("playerStyle", playerStyle.value))
    setPlayerBgStyle(o.optInt("playerBg", playerBgStyle.value))
    setSeekBarStyle(o.optInt("seek", seekBarStyle.value))
    setCoverInCover(o.optBoolean("coverInCover", coverInCover.value))
    o.optJSONObject("player")?.let { player.restore(it) }
    enforceTier(tier) // пресет, сохранённый на старшем тарифе, не даёт лишнего на младшем
}
