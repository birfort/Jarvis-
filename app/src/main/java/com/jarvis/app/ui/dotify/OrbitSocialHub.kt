package com.jarvis.app.ui.dotify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.jarvis.app.ui.LocalThemeController
import java.io.File
import java.io.FileOutputStream
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.random.Random

// ─────────────────────────────────────────────────────────────────────────────
// 1. МОДЕЛИ ДАННЫХ
// ─────────────────────────────────────────────────────────────────────────────

data class OrbitFriendUi(
    val userId: String,
    val codeId: String,
    val nickname: String,
    val isOnline: Boolean,
    val currentTrack: String?,
    val currentArtist: String?,
    val equippedSkin: String,
    val equippedFrame: String,
    val equippedTitle: String,
    /** Бейджи для UserBadgeNameRow; null — у друга нет надетого/распознанного предмета. */
    val titleBadge: BadgeSpec? = null,
    val emblemBadge: BadgeSpec? = null
)

data class ListeningRoomUi(
    val roomId: String,
    val title: String,
    val hostName: String,
    val hostTrack: String,
    val membersCount: Int,
    val maxMembers: Int = 2,
    val isPrivate: Boolean = false,
    val hostTitleBadge: BadgeSpec? = null,
    val hostEmblemBadge: BadgeSpec? = null
)

/**
 * @param sharePercent доля артиста от всех прослушиваний за месяц, диапазон 0f..1f
 */
data class ArtistStatUi(
    val artist: String,
    val playCount: Int,
    val sharePercent: Float
)

// ─────────────────────────────────────────────────────────────────────────────
// 2. ЛОКАЛЬНАЯ АНАЛИТИКА ВКУСА
// ─────────────────────────────────────────────────────────────────────────────


/** Вес артиста/оттенка в рекомендациях. Порядок важен: используется при сортировке. */
enum class TasteWeight(val label: String) { MORE("Чаще"), MEDIUM("Средне"), LESS("Реже"), NONE("Нет") }

data class TasteShade(
    val key: String,
    val artists: List<ArtistStatUi>,
    val percent: Int,
    val plays: Int,
    val weight: TasteWeight
)

/** Мини-обложки артистов (первая увиденная обложка трека), нужны для коллажа 2×2. */
object TasteCovers {
    private fun dir(context: Context): File =
        File(context.applicationContext.filesDir, "taste_covers").also { if (!it.exists()) it.mkdirs() }

    private fun file(context: Context, artist: String): File =
        File(dir(context), "c" + artist.trim().lowercase().hashCode().toUInt().toString(16) + ".jpg")

    fun save(context: Context, artist: String, bmp: Bitmap) {
        try {
            val f = file(context, artist)
            if (f.exists()) return
            val side = 160
            val src = Bitmap.createScaledBitmap(bmp, side, side, true)
            FileOutputStream(f).use { src.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        } catch (_: Exception) {
        }
    }

    fun load(context: Context, artist: String): Bitmap? = try {
        val f = file(context, artist)
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    } catch (_: Exception) {
        null
    }
}

object TasteStatsTracker {

    private const val PREFS_NAME = "dotify_taste_stats"
    private const val KEY_TOTAL = "total_tracks"
    private const val KEY_NIGHT = "night_tracks"
    private const val KEY_MONTH_ID = "month_id"
    private const val KEY_MONTH_TOTAL = "month_total"
    private const val KEY_MONTH_NIGHT = "month_night"
    private const val KEY_MONTH_CYBER = "month_cyber"
    private const val KEY_MONTH_SAD = "month_sad"
    private const val KEY_MONTH_ARTISTS = "month_artists_json"
    private const val KEY_ALL_ARTISTS = "all_artists_json"
    private const val KEY_LINKS = "links_json"
    private const val KEY_LAST_ARTIST = "last_artist"
    private const val KEY_WEIGHTS = "weights_json"

    private const val NIGHT_START_HOUR = 0
    private const val NIGHT_END_HOUR = 5 // до 05:00, не включая

    private val lock = Any()

    private val cyberHints = listOf(
        "cyber", "rave", "techno", "hardstyle", "phonk", "drift", "neon", "glitch",
        "hyper", "digital", "kibr", "кибер", "рейв", "техно", "неон", "фонк", "дрифт"
    )

    private val sadHints = listOf(
        "sad", "cry", "tears", "pain", "hurt", "heartbreak", "heartbroken", "lonely",
        "hate", "alone", "dead", "lost", "слез", "слёз", "боль", "груст", "тоск",
        "одинок", "передоз", "умер", "потер"
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun currentMonthId(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.YEAR) * 100 + (cal.get(Calendar.MONTH) + 1)
    }

    private fun isNightHour(hour: Int): Boolean = hour in NIGHT_START_HOUR until NIGHT_END_HOUR

    /** Записывает одно прослушивание. Вызывай, когда трек реально начал играть. */
    fun recordListen(context: Context, artist: String, title: String, art: Bitmap? = null) {
        val cleanArtist = artist.trim().ifEmpty { "Неизвестный артист" }
        if (art != null) TasteCovers.save(context, cleanArtist, art)
        val cleanTitle = title.trim()
        val monthId = currentMonthId()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val night = isNightHour(hour)
        val haystack = "$cleanArtist $cleanTitle".lowercase()
        val isCyber = cyberHints.any { haystack.contains(it) }
        val isSad = sadHints.any { haystack.contains(it) }

        // годовой срез: строго до общих счётчиков (иначе бэкфилл посчитает это прослушивание дважды)
        YearRecapStore.record(context, cleanArtist, cleanTitle)

        synchronized(lock) {
            val p = prefs(context)
            val e = p.edit()

            // Общая статистика за всё время
            e.putInt(KEY_TOTAL, p.getInt(KEY_TOTAL, 0) + 1)
            if (night) e.putInt(KEY_NIGHT, p.getInt(KEY_NIGHT, 0) + 1)

            // Месячная статистика (сбрасывается при смене месяца)
            val storedMonth = p.getInt(KEY_MONTH_ID, 0)
            val sameMonth = storedMonth == monthId
            val monthTotal = if (sameMonth) p.getInt(KEY_MONTH_TOTAL, 0) else 0
            val monthNight = if (sameMonth) p.getInt(KEY_MONTH_NIGHT, 0) else 0
            val monthCyber = if (sameMonth) p.getInt(KEY_MONTH_CYBER, 0) else 0
            val monthSad = if (sameMonth) p.getInt(KEY_MONTH_SAD, 0) else 0
            val artistsJson = if (sameMonth) readArtistsJson(p.getString(KEY_MONTH_ARTISTS, null)) else JSONObject()

            artistsJson.put(cleanArtist, artistsJson.optInt(cleanArtist, 0) + 1)

            e.putInt(KEY_MONTH_ID, monthId)
            e.putInt(KEY_MONTH_TOTAL, monthTotal + 1)
            e.putInt(KEY_MONTH_NIGHT, monthNight + if (night) 1 else 0)
            e.putInt(KEY_MONTH_CYBER, monthCyber + if (isCyber) 1 else 0)
            e.putInt(KEY_MONTH_SAD, monthSad + if (isSad) 1 else 0)
            e.putString(KEY_MONTH_ARTISTS, artistsJson.toString())

            // За всё время (для «оттенков вкуса») и связи «слушал подряд»
            val all = readArtistsJson(p.getString(KEY_ALL_ARTISTS, null))
            all.put(cleanArtist, all.optInt(cleanArtist, 0) + 1)
            e.putString(KEY_ALL_ARTISTS, all.toString())
            val last = p.getString(KEY_LAST_ARTIST, null)
            if (last != null && !last.equals(cleanArtist, ignoreCase = true)) {
                val links = readArtistsJson(p.getString(KEY_LINKS, null))
                val lk = linkKey(last, cleanArtist)
                links.put(lk, links.optInt(lk, 0) + 1)
                e.putString(KEY_LINKS, links.toString())
            }
            e.putString(KEY_LAST_ARTIST, cleanArtist)
            e.apply()
        }
    }

    /** Топ-5 исполнителей за текущий месяц. */
    fun getTopArtists(context: Context): List<ArtistStatUi> {
        synchronized(lock) {
            val p = prefs(context)
            if (p.getInt(KEY_MONTH_ID, 0) != currentMonthId()) return emptyList()
            val json = readArtistsJson(p.getString(KEY_MONTH_ARTISTS, null))
            val entries = ArrayList<Pair<String, Int>>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val count = json.optInt(name, 0)
                if (count > 0) entries.add(name to count)
            }
            val total = entries.sumOf { it.second }.coerceAtLeast(1)
            return entries
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
                .take(5)
                .map { ArtistStatUi(it.first, it.second, it.second.toFloat() / total.toFloat()) }
        }
    }

    /** Все артисты за всё время (для бэкфилла годовых итогов). */
    fun getAllTimeArtists(context: Context): Map<String, Int> = synchronized(lock) {
        val json = readArtistsJson(prefs(context).getString(KEY_ALL_ARTISTS, null))
        json.keys().asSequence().associateWith { json.optInt(it, 0) }
    }

    /** Всего прослушиваний за всё время. */
    fun getTotalTracks(context: Context): Int = synchronized(lock) { prefs(context).getInt(KEY_TOTAL, 0) }

    /** Ночных прослушиваний (00:00–05:00) за всё время. */
    fun getNightTracks(context: Context): Int = synchronized(lock) { prefs(context).getInt(KEY_NIGHT, 0) }

    /** Прослушиваний за текущий месяц. */
    fun getMonthTracks(context: Context): Int = synchronized(lock) {
        val p = prefs(context)
        if (p.getInt(KEY_MONTH_ID, 0) == currentMonthId()) p.getInt(KEY_MONTH_TOTAL, 0) else 0
    }

    /** Ночных прослушиваний за текущий месяц. */
    fun getMonthNightTracks(context: Context): Int = synchronized(lock) {
        val p = prefs(context)
        if (p.getInt(KEY_MONTH_ID, 0) == currentMonthId()) p.getInt(KEY_MONTH_NIGHT, 0) else 0
    }

    /** Вайб-титул вкуса по статистике текущего месяца. */
    fun getTasteTitle(context: Context): String {
        synchronized(lock) {
            val p = prefs(context)
            if (p.getInt(KEY_MONTH_ID, 0) != currentMonthId()) return "Вкус ещё не сформирован"
            val total = p.getInt(KEY_MONTH_TOTAL, 0)
            if (total <= 0) return "Вкус ещё не сформирован"

            val night = p.getInt(KEY_MONTH_NIGHT, 0)
            val cyber = p.getInt(KEY_MONTH_CYBER, 0)
            val sad = p.getInt(KEY_MONTH_SAD, 0)
            val artists = readArtistsJson(p.getString(KEY_MONTH_ARTISTS, null))

            val nightShare = night.toFloat() / total
            val cyberShare = cyber.toFloat() / total
            val sadShare = sad.toFloat() / total

            var topCount = 0
            var unique = 0
            val keys = artists.keys()
            while (keys.hasNext()) {
                val c = artists.optInt(keys.next(), 0)
                if (c > 0) {
                    unique++
                    if (c > topCount) topCount = c
                }
            }
            val topShare = topCount.toFloat() / total

            return when {
                total < 5 -> "Вкус только формируется"
                cyberShare >= 0.30f -> "Кибер-рейвер"
                nightShare >= 0.60f -> "Ваш вкус после полуночи"
                nightShare >= 0.35f || sadShare >= 0.30f -> "Ночной меланхолик"
                topShare >= 0.50f -> "Верный фанат"
                unique >= 10 -> "Всеядный коллекционер"
                else -> "Дневной странник"
            }
        }
    }


    // ── Оттенки вкуса и вес рекомендаций ──

    private fun linkKey(a: String, b: String): String {
        val x = a.lowercase()
        val y = b.lowercase()
        return if (x <= y) "$x\u0001$y" else "$y\u0001$x"
    }

    private fun weightKey(artist: String) = artist.trim().lowercase()

    /** Вес артиста для рекомендаций (по умолчанию «Средне»). */
    private var weightsRaw: String? = null
    private var weightsJson: org.json.JSONObject? = null

    /** Разбирает JSON весов заново только после изменения строки. Только для чтения, под lock. */
    private fun cachedWeights(context: Context): org.json.JSONObject {
        val raw = prefs(context).getString(KEY_WEIGHTS, null)
        weightsJson?.let { if (raw == weightsRaw) return it }
        return readArtistsJson(raw).also { weightsRaw = raw; weightsJson = it }
    }

    fun getWeight(context: Context, artist: String): TasteWeight = synchronized(lock) {
        val w = cachedWeights(context)
        val ord = w.optInt(weightKey(artist), TasteWeight.MEDIUM.ordinal)
        TasteWeight.values().getOrElse(ord) { TasteWeight.MEDIUM }
    }

    /** Сохраняет вес сразу для нескольких артистов (оттенок целиком). */
    fun setWeight(context: Context, artists: List<String>, weight: TasteWeight) {
        synchronized(lock) {
            val p = prefs(context)
            val w = readArtistsJson(p.getString(KEY_WEIGHTS, null))
            artists.forEach { a ->
                if (weight == TasteWeight.MEDIUM) w.remove(weightKey(a)) else w.put(weightKey(a), weight.ordinal)
            }
            p.edit().putString(KEY_WEIGHTS, w.toString()).apply()
        }
    }

    /** true — артист скрыт из рекомендаций (статус «Нет»). */
    fun isHidden(context: Context, artist: String): Boolean = getWeight(context, artist) == TasteWeight.NONE

    /**
     * Сортировка рекомендаций/очереди с учётом весов: «Нет» убираются, «Чаще» поднимаются выше,
     * «Реже» опускаются. Порядок внутри одной группы сохраняется.
     */
    fun <T> applyWeights(context: Context, items: List<T>, artistOf: (T) -> String): List<T> {
        val w = synchronized(lock) { cachedWeights(context) }
        fun ord(t: T): Int = w.optInt(weightKey(artistOf(t)), TasteWeight.MEDIUM.ordinal)
        return items
            .filter { ord(it) != TasteWeight.NONE.ordinal }
            .sortedBy { ord(it) } // MORE(0) < MEDIUM(1) < LESS(2); sortedBy стабилен
    }

    /**
     * Оттенки: артисты, которые слушаются подряд (≥2 перехода), сливаются в один оттенок;
     * остальные остаются отдельными. Проценты — доля прослушиваний оттенка за всё время (сумма = 100).
     */
    fun getShades(context: Context): List<TasteShade> {
        synchronized(lock) {
            val p = prefs(context)
            var all = readArtistsJson(p.getString(KEY_ALL_ARTISTS, null))
            if (all.length() == 0) all = readArtistsJson(p.getString(KEY_MONTH_ARTISTS, null))
            val plays = HashMap<String, Int>()
            val names = ArrayList<String>()
            val it = all.keys()
            while (it.hasNext()) {
                val n = it.next()
                val c = all.optInt(n, 0)
                if (c > 0) { plays[n] = c; names.add(n) }
            }
            if (names.isEmpty()) return emptyList()

            val parent = HashMap<String, String>()
            names.forEach { parent[it.lowercase()] = it.lowercase() }
            fun find(x: String): String {
                var r = x
                while (parent[r] != r) r = parent[r] ?: break
                var c = x
                while (parent[c] != r) { val n = parent[c] ?: break; parent[c] = r; c = n }
                return r
            }
            val links = readArtistsJson(p.getString(KEY_LINKS, null))
            val lit = links.keys()
            while (lit.hasNext()) {
                val k = lit.next()
                if (links.optInt(k, 0) < 2) continue
                val parts = k.split('\u0001')
                if (parts.size != 2) continue
                if (!parent.containsKey(parts[0]) || !parent.containsKey(parts[1])) continue
                val ra = find(parts[0]); val rb = find(parts[1])
                if (ra != rb) parent[ra] = rb
            }
            val groups = LinkedHashMap<String, MutableList<String>>()
            names.sortedByDescending { plays[it] ?: 0 }.forEach { groups.getOrPut(find(it.lowercase())) { ArrayList() }.add(it) }

            var list: List<List<String>> = groups.values
                .map { g -> g.sortedByDescending { plays[it] ?: 0 } }
                .sortedByDescending { g -> g.sumOf { plays[it] ?: 0 } }
            val maxShades = 8
            if (list.size > maxShades) {
                val head = list.take(maxShades - 1)
                val tail = list.drop(maxShades - 1).flatten().sortedByDescending { plays[it] ?: 0 }
                list = head + listOf(tail)
            }
            val total = list.sumOf { g -> g.sumOf { plays[it] ?: 0 } }.coerceAtLeast(1)

            // largest remainder → сумма процентов ровно 100
            val raw = list.map { g -> g.sumOf { plays[it] ?: 0 } * 100f / total }
            val floors = raw.map { it.toInt() }.toMutableList()
            var left = 100 - floors.sum()
            raw.indices.sortedByDescending { raw[it] - floors[it] }.forEach { i ->
                if (left > 0) { floors[i] = floors[i] + 1; left-- }
            }
            val weights = readArtistsJson(p.getString(KEY_WEIGHTS, null))
            return list.mapIndexed { i, g ->
                val artists = g.map { a ->
                    val c = plays[a] ?: 0
                    ArtistStatUi(a, c, c.toFloat() / total)
                }
                val top = g.first()
                val ord = weights.optInt(weightKey(top), TasteWeight.MEDIUM.ordinal)
                TasteShade(
                    key = top,
                    artists = artists,
                    percent = floors[i],
                    plays = g.sumOf { plays[it] ?: 0 },
                    weight = TasteWeight.values().getOrElse(ord) { TasteWeight.MEDIUM }
                )
            }
        }
    }

    private fun readArtistsJson(raw: String?): JSONObject {
        if (raw.isNullOrEmpty()) return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 3. БАННЕР СИНХРОНИЗАЦИИ ПАРНЫХ СКИНОВ
// ─────────────────────────────────────────────────────────────────────────────

private const val SKIN_BRO_VOLTAGE = "Bro Voltage"
private const val SKIN_ECLIPSE_DUO = "Eclipse Duo"

private fun isDuoSkinMatch(mySkin: String, friendSkin: String): Boolean =
    mySkin == friendSkin && (mySkin == SKIN_BRO_VOLTAGE || mySkin == SKIN_ECLIPSE_DUO)

@Composable
fun DuoSkinSyncBanner(
    mySkin: String,
    friendSkin: String,
    friendName: String,
    accentColor: Color
) {
    if (!isDuoSkinMatch(mySkin, friendSkin)) return

    val isEclipse = mySkin == SKIN_ECLIPSE_DUO
    val transition = rememberInfiniteTransition(label = "duoSync")

    // Смыкание колец: 0 — далеко друг от друга, 1 — полное затмение
    val closing by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eclipseClosing"
    )
    // Мерцание разряда: целая часть — сид для формы молнии
    val flicker by transition.animateFloat(
        initialValue = 0f,
        targetValue = 12f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "voltageFlicker"
    )
    // Пульсация сфер
    val pulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "spherePulse"
    )

    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.28f))
            .border(1.dp, accentColor.copy(alpha = 0.35f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp)
        ) {
            val cy = size.height / 2f
            val cx = size.width / 2f

            if (isEclipse) {
                val r = size.height * 0.34f
                val maxOffset = size.width * 0.27f
                val off = maxOffset * (1f - closing)
                val leftCenter = Offset(cx - off, cy)
                val rightCenter = Offset(cx + off, cy)
                val mid = Offset(cx, cy)
                val glowRadius = r * (2f + closing)

                // Свечение за кольцами, усиливается к моменту затмения
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.12f + 0.35f * closing),
                            Color.Transparent
                        ),
                        center = mid,
                        radius = glowRadius
                    ),
                    radius = glowRadius,
                    center = mid
                )
                // «Солнце»
                drawCircle(color = accentColor.copy(alpha = 0.85f), radius = r, center = leftCenter)
                // «Луна»
                drawCircle(color = Color(0xFF050505), radius = r * 0.98f, center = rightCenter)
                drawCircle(
                    color = accentColor.copy(alpha = 0.9f),
                    radius = r,
                    center = rightCenter,
                    style = Stroke(width = 2.dp.toPx())
                )
                // Корона вокруг сомкнутых колец
                drawCircle(
                    color = accentColor.copy(alpha = closing),
                    radius = r * 1.12f,
                    center = mid,
                    style = Stroke(width = (1.5f + 3f * closing).dp.toPx())
                )
            } else {
                val r = size.height * 0.22f
                val pad = 12.dp.toPx()
                val x1 = pad + r
                val x2 = size.width - pad - r
                val seed = flicker.toInt()
                val rnd = Random(seed * 7919 + 13)
                val segments = 10
                val boltAlpha = if (seed % 4 == 0) 0.55f else 1f

                val bolt = Path().apply {
                    moveTo(x1 + r * 0.6f, cy)
                    for (i in 1 until segments) {
                        val x = x1 + (x2 - x1) * i / segments
                        val y = cy + (rnd.nextFloat() - 0.5f) * size.height * 0.7f
                        lineTo(x, y)
                    }
                    lineTo(x2 - r * 0.6f, cy)
                }

                // Разряд: внешнее свечение → основная линия → яркое ядро
                drawPath(
                    path = bolt,
                    color = accentColor.copy(alpha = 0.25f * boltAlpha),
                    style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = bolt,
                    color = accentColor.copy(alpha = 0.7f * boltAlpha),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = bolt,
                    color = Color.White.copy(alpha = boltAlpha),
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Две сферы
                listOf(Offset(x1, cy), Offset(x2, cy)).forEach { c ->
                    val glowR = r * 1.9f * pulse
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White, accentColor, Color.Transparent),
                            center = c,
                            radius = glowR
                        ),
                        radius = glowR,
                        center = c
                    )
                    drawCircle(color = Color.White.copy(alpha = 0.95f), radius = r * 0.6f, center = c)
                }
            }
        }
        Text(
            text = "Синхронизация орбит с $friendName",
            color = accentColor,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. ЭКРАН ОРБИТ
// ─────────────────────────────────────────────────────────────────────────────

private data class TasteSnapshot(
    val title: String,
    val monthTotal: Int,
    val monthNight: Int,
    val topArtists: List<ArtistStatUi>
)

private fun loadTasteSnapshot(context: Context): TasteSnapshot = TasteSnapshot(
    title = TasteStatsTracker.getTasteTitle(context),
    monthTotal = TasteStatsTracker.getMonthTracks(context),
    monthNight = TasteStatsTracker.getMonthNightTracks(context),
    topArtists = TasteStatsTracker.getTopArtists(context)
)

@Composable
fun OrbitSocialScreen(
    myCodeId: String,
    myEquippedSkin: String,
    friends: List<OrbitFriendUi>,
    rooms: List<ListeningRoomUi>,
    shareTrackEnabled: Boolean,
    onToggleShareTrack: (Boolean) -> Unit,
    onSearchAndAddFriend: (String) -> Unit,
    onSendWhisper: (friendId: String, text: String) -> Unit,
    onCreateRoom: (String) -> Unit,
    onJoinRoom: (String) -> Unit,
    accentColor: Color,
    glassBg: Color,
    borderColor: Color,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val taste = remember(context) { loadTasteSnapshot(context) }

    var searchQuery by remember { mutableStateOf("") }
    var showCreateRoom by remember { mutableStateOf(false) }
    var newRoomTitle by remember { mutableStateOf("") }

    val submitSearch = {
        val raw = searchQuery.trim()
        if (raw.isNotEmpty()) {
            onSearchAndAddFriend(if (raw.startsWith("#")) raw else "#$raw")
            searchQuery = ""
        }
    }
    val submitRoom = {
        val name = newRoomTitle.trim()
        if (name.isNotEmpty()) {
            onCreateRoom(name)
            newRoomTitle = ""
            showCreateRoom = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ── Шапка ──
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(glassBg)
                        .border(1.dp, borderColor, CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Text("←", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Орбита",
                    color = Color.White,
                    fontSize = 26.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // ── Блок 1: Комнаты прослушивания (1/2) ──
        item { SectionTitle(title = "Комнаты прослушивания", badge = "1/2", accent = accentColor) }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                PillButton(
                    text = if (showCreateRoom) "Отмена" else "+ Создать комнату",
                    accent = accentColor,
                    onClick = { showCreateRoom = !showCreateRoom }
                )
            }
        }

        if (showCreateRoom) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glass(glassBg, borderColor)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Название комнаты",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassInput(
                            value = newRoomTitle,
                            onValueChange = { newRoomTitle = it },
                            placeholder = "Например: Ночной вайб",
                            accent = accentColor,
                            modifier = Modifier.weight(1f),
                            imeAction = ImeAction.Done,
                            onImeAction = { submitRoom() }
                        )
                        PillButton(
                            text = "Создать",
                            accent = accentColor,
                            enabled = newRoomTitle.isNotBlank(),
                            onClick = { submitRoom() }
                        )
                    }
                }
            }
        }

        if (rooms.isEmpty()) {
            item { EmptyHint("Пока нет активных комнат. Создай свою и позови друга.") }
        } else {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(items = rooms, key = { it.roomId }, contentType = { "row" }) { room ->
                        RoomCard(
                            room = room,
                            accent = accentColor,
                            glassBg = glassBg,
                            borderColor = borderColor,
                            onJoin = { onJoinRoom(room.roomId) }
                        )
                    }
                }
            }
        }

        // ── Блок 2: Мои Орбиты (Друзья) ──
        item { SectionTitle(title = "Мои Орбиты", badge = null, accent = accentColor) }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glass(glassBg, borderColor)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Твой ID: $myCodeId  •  Скин: $myEquippedSkin",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassInput(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "Поиск по #ID, например #000123",
                        accent = accentColor,
                        modifier = Modifier.weight(1f),
                        imeAction = ImeAction.Search,
                        onImeAction = { submitSearch() }
                    )
                    PillButton(
                        text = "Найти",
                        accent = accentColor,
                        enabled = searchQuery.isNotBlank(),
                        onClick = { submitSearch() }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Делиться текущим треком",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = shareTrackEnabled,
                        onCheckedChange = onToggleShareTrack,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = accentColor,
                            checkedBorderColor = accentColor,
                            uncheckedThumbColor = Color.White.copy(alpha = 0.7f),
                            uncheckedTrackColor = Color.White.copy(alpha = 0.12f),
                            uncheckedBorderColor = Color.White.copy(alpha = 0.2f)
                        )
                    )
                }
            }
        }

        if (friends.isEmpty()) {
            item { EmptyHint("Орбита пуста. Найди друга по #ID и добавь его.") }
        } else {
            items(items = friends, key = { it.userId }, contentType = { "row" }) { friend ->
                FriendCard(
                    friend = friend,
                    mySkin = myEquippedSkin,
                    accent = accentColor,
                    glassBg = glassBg,
                    borderColor = borderColor,
                    onSendWhisper = onSendWhisper
                )
            }
        }

        // ── Блок 3: Мой вкус за месяц ──
        item { SectionTitle(title = "Мой вкус за месяц", badge = null, accent = accentColor) }

        item {
            TasteCard(
                taste = taste,
                accent = accentColor,
                glassBg = glassBg,
                borderColor = borderColor
            )
        }

        item { YearRecapEntryCard(accentColor) }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// ВНУТРЕННИЕ КОМПОНЕНТЫ
// ─────────────────────────────────────────────────────────────────────────────

private fun Modifier.glass(bg: Color, border: Color, radius: Dp = 20.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(bg)
        .border(1.dp, border, shape)
}

@Composable
private fun SectionTitle(title: String, badge: String?, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 20.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
        if (badge != null) {
            val shape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(accent.copy(alpha = 0.18f))
                    .border(1.dp, accent.copy(alpha = 0.5f), shape)
                    .padding(horizontal = 10.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badge,
                    color = accent,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.5f),
        fontSize = 13.sp,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    )
}

@Composable
private fun PillButton(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (enabled) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
            .border(
                1.dp,
                if (enabled) accent.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.15f),
                shape
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.4f),
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun GlassInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    accent: Color,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: () -> Unit = {}
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(
            color = Color.White,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace
        ),
        cursorBrush = SolidColor(accent),
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onDone = { onImeAction() },
            onSend = { onImeAction() },
            onSearch = { onImeAction() }
        ),
        modifier = modifier,
        decorationBox = { inner ->
            val shape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Color.White.copy(alpha = 0.07f))
                    .border(1.dp, accent.copy(alpha = 0.35f), shape)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = Color.White.copy(alpha = 0.35f),
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                inner()
            }
        }
    )
}

@Composable
private fun RoomCard(
    room: ListeningRoomUi,
    accent: Color,
    glassBg: Color,
    borderColor: Color,
    onJoin: () -> Unit
) {
    val isFull = room.membersCount >= room.maxMembers
    Column(
        modifier = Modifier
            .width(268.dp)
            .glass(glassBg, borderColor)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = room.title,
                color = Color.White,
                fontSize = 17.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (room.isPrivate) {
                Spacer(Modifier.width(6.dp))
                Text("🔒", fontSize = 14.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Хост: ",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
            UserBadgeNameRow(
                nickname = room.hostName,
                title = room.hostTitleBadge,
                emblem = room.hostEmblemBadge,
                nameSize = 12.sp,
                nameColor = Color.White.copy(alpha = 0.8f),
                fontFamily = FontFamily.Monospace,
                emblemSize = 16.dp,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        Text(
            text = "♪ ${room.hostTrack}",
            color = accent,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${room.membersCount} участников из ${room.maxMembers}",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            PillButton(
                text = if (isFull) "Занято" else "Войти",
                accent = accent,
                enabled = !isFull,
                onClick = onJoin
            )
        }
    }
}

@Composable
private fun FriendCard(
    friend: OrbitFriendUi,
    mySkin: String,
    accent: Color,
    glassBg: Color,
    borderColor: Color,
    onSendWhisper: (friendId: String, text: String) -> Unit
) {
    var whisperOpen by remember(friend.userId) { mutableStateOf(false) }
    var whisperText by remember(friend.userId) { mutableStateOf("") }

    val sendWhisper = {
        val text = whisperText.trim()
        if (text.isNotEmpty()) {
            onSendWhisper(friend.userId, text)
            whisperText = ""
            whisperOpen = false
        }
    }

    val trackLine: String = when {
        friend.currentTrack != null -> {
            val artist = friend.currentArtist
            if (artist.isNullOrBlank()) "♪ ${friend.currentTrack}" else "♪ ${friend.currentTrack} — $artist"
        }
        friend.isOnline -> "В сети · ничего не играет"
        else -> "Не в сети"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glass(glassBg, borderColor)
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Аватар с индикатором онлайна
            Box(modifier = Modifier.size(48.dp)) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.15f))
                        .border(1.dp, accent.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = friend.nickname.take(1).uppercase(),
                        color = Color.White,
                        fontSize = 18.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .size(13.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0F0D))
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(if (friend.isOnline) Color(0xFF3DDC84) else Color(0xFF6B7280))
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                UserBadgeNameRow(
                    nickname = friend.nickname,
                    title = friend.titleBadge,
                    emblem = friend.emblemBadge,
                    nameSize = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    emblemSize = 18.dp
                )
                Text(
                    text = "${friend.codeId}  •  ${friend.equippedTitle}",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = trackLine,
                    color = if (friend.currentTrack != null) accent else Color.White.copy(alpha = 0.45f),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            PillButton(
                text = if (whisperOpen) "Скрыть" else "Шёпот",
                accent = accent,
                onClick = { whisperOpen = !whisperOpen }
            )
        }

        if (isDuoSkinMatch(mySkin, friend.equippedSkin)) {
            Spacer(Modifier.height(12.dp))
            DuoSkinSyncBanner(
                mySkin = mySkin,
                friendSkin = friend.equippedSkin,
                friendName = friend.nickname,
                accentColor = accent
            )
        }

        if (whisperOpen) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassInput(
                    value = whisperText,
                    onValueChange = { whisperText = it },
                    placeholder = "Шёпот для ${friend.nickname}…",
                    accent = accent,
                    modifier = Modifier.weight(1f),
                    imeAction = ImeAction.Send,
                    onImeAction = { sendWhisper() }
                )
                PillButton(
                    text = "➤",
                    accent = accent,
                    enabled = whisperText.isNotBlank(),
                    onClick = { sendWhisper() }
                )
            }
        }
    }
}

@Composable
private fun TasteCard(
    taste: TasteSnapshot,
    accent: Color,
    glassBg: Color,
    borderColor: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glass(glassBg, borderColor)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Твой вайб за месяц",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = taste.title,
                color = accent,
                fontSize = 22.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatChip(
                label = "Треков",
                value = taste.monthTotal.toString(),
                accent = accent,
                modifier = Modifier.weight(1f)
            )
            StatChip(
                label = "Ночных (00–05)",
                value = taste.monthNight.toString(),
                accent = accent,
                modifier = Modifier.weight(1f)
            )
        }

        if (taste.topArtists.isEmpty()) {
            EmptyHint("Послушай пару треков, и тут появится твой топ артистов.")
        } else {
            val maxCount = taste.topArtists.maxOf { it.playCount }.coerceAtLeast(1)
            Text(
                text = "Топ-5 артистов",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            taste.topArtists.forEachIndexed { index, stat ->
                ArtistRow(
                    rank = index + 1,
                    stat = stat,
                    fraction = (stat.playCount.toFloat() / maxCount).coerceIn(0.03f, 1f),
                    accent = accent
                )
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, accent.copy(alpha = 0.25f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = value,
            color = Color.White,
            fontSize = 20.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArtistRow(rank: Int, stat: ArtistStatUi, fraction: Float, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$rank",
                color = accent,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(20.dp)
            )
            Text(
                text = stat.artist,
                color = Color.White,
                fontSize = 14.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${stat.playCount} • ${(stat.sharePercent * 100f).roundToInt()}%",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        val barShape = RoundedCornerShape(50)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(barShape)
                .background(Color.White.copy(alpha = 0.08f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(barShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = 0.55f), accent)
                        )
                    )
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 5. ЭКРАН «ВКУС» И «ОТТЕНКИ ВКУСА»
// ─────────────────────────────────────────────────────────────────────────────

private val ShadePalette = listOf(
    Color(0xFFE8E8EE), Color(0xFFFF8FB1), Color(0xFFFFB3C7), Color(0xFFD8E0FF),
    Color(0xFFE6E6E6), Color(0xFFEFF27A), Color(0xFFBFC4CC), Color(0xFF9AF0C8)
)

/** 2D-матрица точек: плотность и яркость зависят от доли оттенка, цвет — от номера оттенка. */
@Composable
private fun ShadeMatrix(index: Int, share: Float, modifier: Modifier = Modifier) {
    val color = ShadePalette[index % ShadePalette.size]
    Canvas(modifier) {
        val cols = 7
        val rows = 7
        val cw = size.width / cols
        val ch = size.height / rows
        val rnd = Random(index * 31 + 5)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val dx = (c - (cols - 1) / 2f) / (cols / 2f)
                val dy = (r - (rows - 1) / 2f) / (rows / 2f)
                val falloff = (1f - (dx * dx + dy * dy) * 0.45f).coerceIn(0.25f, 1f)
                val noise = 0.55f + 0.45f * rnd.nextFloat()
                val a = (0.25f + 0.75f * share.coerceIn(0f, 1f)) * falloff * noise
                drawCircle(color.copy(alpha = a.coerceIn(0.12f, 1f)), cw * 0.20f, Offset((c + 0.5f) * cw, (r + 0.5f) * ch))
            }
        }
    }
}

@Composable
private fun ShadeCollage(artists: List<ArtistStatUi>, index: Int, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val covers = remember(artists) {
        artists.take(8).mapNotNull { a -> TasteCovers.load(ctx, a.artist) }.take(4)
    }
    val tint = ShadePalette[index % ShadePalette.size]
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
    ) {
        if (covers.isEmpty()) {
            Box(Modifier.fillMaxSize().background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Text(
                    artists.firstOrNull()?.artist?.take(1)?.uppercase().orEmpty(),
                    color = tint, fontSize = 26.sp, fontWeight = FontWeight.Bold
                )
            }
        } else {
            // 2×2: недостающие ячейки повторяют имеющиеся обложки
            Column(Modifier.fillMaxSize()) {
                for (row in 0 until 2) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        for (col in 0 until 2) {
                            val bmp = covers[(row * 2 + col) % covers.size]
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun shadeNames(shade: TasteShade): String {
    val names = shade.artists.map { it.artist }
    return when {
        names.size <= 3 -> names.joinToString(", ")
        else -> names.take(3).joinToString(", ") + " и ещё ${names.size - 3}"
    }
}

@Composable
private fun WeightSelector(
    selected: TasteWeight,
    onPick: (TasteWeight) -> Unit,
    family: FontFamily?
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TasteWeight.values().forEach { w ->
            val sel = w == selected
            val shape = RoundedCornerShape(50)
            Box(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (sel) Color(0xFFEFFBF5) else Color.White.copy(alpha = 0.08f))
                    .clickable { onPick(w) }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    w.label,
                    color = if (sel) Color(0xFF04140D) else Color.White.copy(alpha = 0.85f),
                    fontSize = 14.sp,
                    fontFamily = family,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Полноэкранный раздел «Вкус»: сводка распределения, «Оттенки вкуса» с коллажем 2×2, процентом и
 * переключателем веса рекомендаций (Чаще | Средне | Реже | Нет). Выбор сохраняется в TasteStatsTracker.
 */
@Composable
fun TasteScreen(
    accentColor: Color,
    glassBg: Color,
    borderColor: Color,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val theme = LocalThemeController.current
    val family = if (theme != null) rememberFontFamily(theme) else null
    var rev by remember { mutableIntStateOf(0) }
    val shades = remember(rev) { TasteStatsTracker.getShades(ctx) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(glassBg)
                    .border(1.dp, borderColor, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Text("‹", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 3.dp))
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(glassBg)
                    .border(1.dp, borderColor, RoundedCornerShape(26.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("Вкус", color = Color.White, fontSize = 20.sp, fontFamily = family, fontWeight = FontWeight.Bold)
            }
        }

        if (shades.isEmpty()) {
            Text(
                "Послушай пару треков — и здесь появится распределение твоего вкуса.",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 14.sp,
                fontFamily = family,
                modifier = Modifier.padding(24.dp)
            )
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // сводка
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .glass(glassBg, borderColor, 24.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    shades.forEachIndexed { i, sh ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ShadeMatrix(i, sh.percent / 100f, Modifier.size(34.dp))
                            Spacer(Modifier.width(14.dp))
                            Text(
                                shadeNames(sh),
                                color = Color.White,
                                fontSize = 17.sp,
                                fontFamily = family,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("${sh.percent}%", color = Color.White.copy(alpha = 0.55f), fontSize = 16.sp, fontFamily = family)
                        }
                    }
                }
            }
            item {
                Text(
                    "Оттенки вкуса",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontFamily = family,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp, start = 2.dp)
                )
            }
            items(items = shades, key = { it.key }, contentType = { "row" }) { sh ->
                val idx = shades.indexOf(sh)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        ShadeCollage(sh.artists, idx, Modifier.size(68.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${sh.percent}%",
                                color = Color.White,
                                fontSize = 40.sp,
                                fontFamily = family,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                shadeNames(sh),
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 15.sp,
                                fontFamily = family,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "в оттенке ${sh.percent} %",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 13.sp,
                                fontFamily = family,
                                maxLines = 1
                            )
                        }
                    }
                    WeightSelector(sh.weight, family = family, onPick = { w ->
                        TasteStatsTracker.setWeight(ctx, sh.artists.map { it.artist }, w)
                        rev++
                    })
                }
            }
        }
    }
}
