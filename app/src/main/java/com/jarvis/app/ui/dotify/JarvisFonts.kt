package com.jarvis.app.ui.dotify

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/**
 * Кастомные шрифты (.ttf / .otf), в том числе пиксельный «Minecraft».
 *
 * Источники (по приоритету для стиля 2 «Minecraft»):
 *  1) файл, выбранный пользователем (filesDir/fonts/имя_файла.ttf, активный — [activeName]);
 *  2) assets/fonts/pixel.ttf (кладётся в репозиторий);
 *  3) системный Monospace.
 *
 * Все обращения безопасны: битый файл не роняет приложение, а откатывается на Monospace.
 * Кириллица проверяется через Paint.hasGlyph — если шрифт её не содержит, Android подставит
 * системный шрифт для этих символов (квадратов не будет, но вид строки смешанный) —
 * [coversCyrillic] нужен, чтобы показать пользователю предупреждение.
 */
object JarvisFonts {
    const val ASSET_PIXEL = "fonts/pixel.ttf"
    private const val PREFS = "jarvis_fonts"
    private const val KEY_ACTIVE = "active_custom"
    private const val MAX_BYTES = 8L * 1024 * 1024

    /** Меняется при смене/импорте шрифта — Compose перестраивает Typography. */
    var version by mutableIntStateOf(0)
        private set

    private val cache = HashMap<String, Typeface?>()

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "fonts").apply { mkdirs() }

    fun activeName(ctx: Context): String? =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACTIVE, null)

    fun list(ctx: Context): List<String> =
        dir(ctx).listFiles { f -> f.isFile && (f.extension.equals("ttf", true) || f.extension.equals("otf", true)) }
            ?.map { it.name }?.sorted().orEmpty()

    fun setActive(ctx: Context, name: String?) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ACTIVE, name).apply()
        version++
    }

    /** Копирует выбранный файл в приватную папку. Возвращает имя или null при ошибке. */
    fun importFont(ctx: Context, uri: Uri, slotLimit: Int): ImportResult {
        val app = ctx.applicationContext
        val existing = list(app)
        if (existing.size >= slotLimit) return ImportResult.NoSlots
        return try {
            val raw = app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "font.ttf"
            val safe = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
            if (!safe.endsWith(".ttf", true) && !safe.endsWith(".otf", true)) return ImportResult.BadFile
            val out = File(dir(app), safe)
            app.contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) { out.delete(); return ImportResult.BadFile }
                        o.write(buf, 0, n)
                    }
                }
            } ?: return ImportResult.BadFile
            val tf = try { Typeface.createFromFile(out) } catch (_: Exception) { null }
            if (tf == null || !hasGlyph(tf, "A")) { out.delete(); return ImportResult.BadFile }
            cache.remove(safe)
            setActive(app, safe)
            ImportResult.Ok(safe, coversCyrillic(tf))
        } catch (_: Exception) {
            ImportResult.BadFile
        }
    }

    fun delete(ctx: Context, name: String) {
        try { File(dir(ctx), name).delete() } catch (_: Exception) {}
        cache.remove(name)
        if (activeName(ctx) == name) setActive(ctx, null) else version++
    }

    private fun load(ctx: Context, name: String): Typeface? = synchronized(cache) {
        if (cache.containsKey(name)) return cache[name]
        val tf = try { Typeface.createFromFile(File(dir(ctx), name)) } catch (_: Exception) { null }
        cache[name] = tf
        tf
    }

    /**
     * Встроенный шрифт: assets/fonts/pixel.ttf -> любой .ttf/.otf в assets/fonts (приоритет «minecraft»/«pixel»)
     * -> res/font/minecraft|pixel. Результат (в том числе «не найден») кэшируется.
     */
    private fun loadAsset(ctx: Context): Typeface? = synchronized(cache) {
        if (cache.containsKey(ASSET_PIXEL)) return cache[ASSET_PIXEL]
        val app = ctx.applicationContext
        var tf: Typeface? = try { Typeface.createFromAsset(app.assets, ASSET_PIXEL) } catch (_: Exception) { null }
        var src = if (tf != null) "assets/$ASSET_PIXEL" else ""
        if (tf == null) {
            val names = try {
                app.assets.list("fonts")?.filter { it.endsWith(".ttf", true) || it.endsWith(".otf", true) }.orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            val pick = names.sortedByDescending {
                val n = it.lowercase()
                (if (n.contains("minecraft")) 2 else 0) + (if (n.contains("pixel")) 1 else 0)
            }.firstOrNull()
            if (pick != null) {
                tf = try { Typeface.createFromAsset(app.assets, "fonts/$pick") } catch (_: Exception) { null }
                if (tf != null) src = "assets/fonts/$pick"
            }
        }
        if (tf == null) {
            for (n in listOf("minecraft", "pixel", "pixel_font")) {
                val id = app.resources.getIdentifier(n, "font", app.packageName)
                if (id != 0) {
                    tf = try { androidx.core.content.res.ResourcesCompat.getFont(app, id) } catch (_: Exception) { null }
                    if (tf != null) { src = "res/font/$n"; break }
                }
            }
        }
        bundledSource = src
        cache[ASSET_PIXEL] = tf
        tf
    }

    @Volatile
    private var bundledSource: String = ""

    /** Диагностика для экрана настроек: откуда взят шрифт, есть ли кириллица и цифры. */
    fun report(ctx: Context): FontReport {
        val custom = activeName(ctx)?.let { load(ctx, it) }
        val tf = custom ?: loadAsset(ctx)
        if (tf == null) return FontReport(false, "не найден (Monospace)", false, false)
        val src = if (custom != null) "файл «${activeName(ctx)}»" else bundledSource
        return FontReport(true, src, coversCyrillic(tf), hasGlyph(tf, "0123456789:%"))
    }

    private fun hasGlyph(tf: Typeface, s: String): Boolean =
        try { Paint().apply { typeface = tf }.hasGlyph(s) } catch (_: Exception) { true }

    fun coversCyrillic(tf: Typeface): Boolean = hasGlyph(tf, "Жщёя") && hasGlyph(tf, "ЪЫЭ")

    /** Семейство для стиля 2 («Minecraft»): пользовательский файл → asset → Monospace. */
    fun pixelFamily(ctx: Context): FontFamily {
        val custom = activeName(ctx)?.let { load(ctx, it) }
        val tf = custom ?: loadAsset(ctx)
        return if (tf != null) FontFamily(androidx.compose.ui.text.font.Typeface(tf)) else FontFamily.Monospace
    }

    /** Для текстов песен: тот же выбор, что и у приложения. */
    fun familyFor(ctx: Context, fontStyle: Int): FontFamily? = when (fontStyle) {
        1 -> FontFamily.Monospace
        2 -> pixelFamily(ctx)
        3 -> FontFamily.Serif
        else -> null
    }
}

data class FontReport(val found: Boolean, val source: String, val cyrillic: Boolean, val digits: Boolean)

sealed class ImportResult {
    data class Ok(val name: String, val cyrillic: Boolean) : ImportResult()
    object NoSlots : ImportResult()
    object BadFile : ImportResult()
}
