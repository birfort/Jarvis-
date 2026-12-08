package com.jarvis.app.ui.dotify

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

// ───────────────────────────── МОДЕЛЬ ─────────────────────────────

data class HiddenAchievement(
    val id: String,
    val title: String,
    val artistQuery: String,
    val targetCount: Int,
    val currentCount: Int,
    val rewardGems: Int,
    val rewardLabel: String,
    val unlocked: Boolean,
    val unlockedDate: String? = null
)

private data class AchievementDef(
    val id: String,
    val title: String,
    val artistQuery: String, // варианты через '|'; пусто = общий счётчик
    val targetCount: Int,
    val rewardGems: Int,
    val rewardLabel: String
)

// ───────────────────────────── ДВИЖОК ШИФРА ─────────────────────────────

object FameCipherEngine {

    private const val PREFS = "jarvis_fame_prefs"
    private const val KEY_TOTAL = "total_plays"
    private const val KEY_MANUAL = "manual_target"
    private const val KEY_GEMS = "gems_balance"
    private const val SWITCH_COST = 20

    @Volatile
    private var manualTargetId: String? = null

    private val catalog: List<AchievementDef> = listOf(
        AchievementDef("kishlak", "Кишлак", "кишлак|kishlak", 50, 30, "Титул «11:11»"),
        AchievementDef("sleep_phase", "Автостопом по фазе сна", "автостопом по фазе сна", 40, 25, "Аура «Эхо 51»"),
        AchievementDef("lesopolosa", "ЛЕСОПОЛОСА", "лесополоса", 35, 25, "Рамка «Лес»"),
        AchievementDef("lazzy2wice", "LAZZY2WICE", "lazzy2wice|lazzy 2wice|lazzy2 wice", 45, 30, "Эффект «Сепия сетчатки»"),
        AchievementDef("ddlion", "ddlion", "ddlion", 30, 25, "Скин «Зеркало 2»"),
        AchievementDef("triplesixdelete", "triplesixdelete", "triplesixdelete", 60, 40, "Эмблема «zxc cat»"),
        AchievementDef("itai_maid", "Itai The Maid", "itai the maid|itai", 40, 30, "Титул «Firmamentum»"),
        AchievementDef("letov", "Егор Летов", "егор летов|летов|yegor letov", 50, 35, "Реликвия «Поезд ушёл»"),
        AchievementDef("total_3500", "Общий счётчик 3500", "", 3500, 80, "Титул «993 // VOID»"),
        AchievementDef("total_8000", "Общий счётчик 8000", "", 8000, 150, "Корона «APEX RELIC»")
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun normalize(s: String): String = s.lowercase(Locale.ROOT).replace('ё', 'е').trim()

    // ── Шифр ──

    /**
     * Детерминированно (по id.hashCode()) открывает буквы пропорционально progress.
     * Порядок открытия фиксирован, поэтому с ростом прогресса открытые буквы только добавляются.
     * Маскируются только буквы и цифры, пробелы и спецсимволы остаются.
     */
    fun maskTitle(title: String, id: String, progress: Float): String {
        val p = progress.coerceIn(0f, 1f)
        val maskable = title.indices.filter { title[it].isLetterOrDigit() }
        if (maskable.isEmpty()) return title
        if (p >= 1f) return title

        val order = maskable.shuffled(Random(id.hashCode()))
        val revealCount = Math.round(maskable.size * p).coerceIn(0, maskable.size)
        val revealed = order.take(revealCount).toHashSet()

        val sb = StringBuilder(title.length)
        for (i in title.indices) {
            val ch = title[i]
            when {
                !ch.isLetterOrDigit() -> sb.append(ch)
                i in revealed -> sb.append(ch)
                else -> sb.append('*')
            }
        }
        return sb.toString()
    }

    fun getActiveTarget(achievements: List<HiddenAchievement>): HiddenAchievement? {
        val manual = manualTargetId?.let { id ->
            achievements.firstOrNull { it.id == id && !it.unlocked }
        }
        if (manual != null) return manual
        val open = achievements.filter { !it.unlocked }
        val pool = open.filter { it.artistQuery.isNotBlank() }.ifEmpty { open }
        return pool.maxByOrNull { it.currentCount.toFloat() / it.targetCount.toFloat() }
    }

    // ── Прогресс ──

    @Synchronized
    fun recordTrackPlay(context: Context, artist: String, title: String) {
        if (artist.isBlank() && title.isBlank()) return
        val p = prefs(context)
        val editor = p.edit()
        val now = System.currentTimeMillis()
        val artistNorm = normalize(artist)

        val newTotal = p.getInt(KEY_TOTAL, 0) + 1
        editor.putInt(KEY_TOTAL, newTotal)

        var gemsGained = 0
        for (def in catalog) {
            if (p.getBoolean("unlocked_${def.id}", false)) continue

            val isTotal = def.artistQuery.isBlank()
            val count: Int = if (isTotal) {
                newTotal
            } else {
                val matches = def.artistQuery.split('|')
                    .map { normalize(it) }
                    .filter { it.isNotEmpty() }
                    .any { artistNorm.contains(it) }
                val old = p.getInt("count_${def.id}", 0)
                if (matches) {
                    editor.putInt("count_${def.id}", old + 1)
                    old + 1
                } else old
            }

            if (count >= def.targetCount) {
                editor.putBoolean("unlocked_${def.id}", true)
                editor.putLong("unlocked_at_${def.id}", now)
                gemsGained += def.rewardGems
            }
        }
        if (gemsGained > 0) {
            editor.putInt(KEY_GEMS, p.getInt(KEY_GEMS, 0) + gemsGained)
        }
        editor.apply()
    }

    fun loadAchievements(context: Context): List<HiddenAchievement> {
        val p = prefs(context)
        manualTargetId = p.getString(KEY_MANUAL, null)
        val total = p.getInt(KEY_TOTAL, 0)

        return catalog.map { def ->
            val isTotal = def.artistQuery.isBlank()
            val unlocked = p.getBoolean("unlocked_${def.id}", false)
            val raw = if (isTotal) total else p.getInt("count_${def.id}", 0)
            val shown = if (unlocked) def.targetCount else raw.coerceAtMost(def.targetCount)
            HiddenAchievement(
                id = def.id,
                title = def.title,
                artistQuery = def.artistQuery,
                targetCount = def.targetCount,
                currentCount = shown,
                rewardGems = def.rewardGems,
                rewardLabel = def.rewardLabel,
                unlocked = unlocked,
                unlockedDate = if (unlocked) formatDate(p.getLong("unlocked_at_${def.id}", 0L)) else null
            )
        }
    }

    /** Выбирает другую закрытую цель случайно. Списание гемов — на стороне вызывающего (см. trySpendGems). */
    fun switchTarget(context: Context): HiddenAchievement? {
        val list = loadAchievements(context)
        val current = getActiveTarget(list)
        val candidates = list.filter { !it.unlocked && it.id != current?.id }
        if (candidates.isEmpty()) return current
        val next = candidates.random()
        manualTargetId = next.id
        prefs(context).edit().putString(KEY_MANUAL, next.id).apply()
        return next
    }

    // ── Гемы (локальный баланс) ──

    fun getGems(context: Context): Int = prefs(context).getInt(KEY_GEMS, 0)

    fun addGems(context: Context, amount: Int) {
        val p = prefs(context)
        p.edit().putInt(KEY_GEMS, (p.getInt(KEY_GEMS, 0) + amount).coerceAtLeast(0)).apply()
    }

    fun trySpendGems(context: Context, amount: Int): Boolean {
        val p = prefs(context)
        val have = p.getInt(KEY_GEMS, 0)
        if (have < amount) return false
        p.edit().putInt(KEY_GEMS, have - amount).apply()
        return true
    }

    /** Смена цели за 20 💎: списывает гемы и переключает цель. Возвращает новую цель или null, если гемов не хватило. */
    fun switchTargetPaid(context: Context): HiddenAchievement? {
        if (!trySpendGems(context, SWITCH_COST)) return null
        return switchTarget(context)
    }

    fun getTotalPlays(context: Context): Int = prefs(context).getInt(KEY_TOTAL, 0)

    private fun formatDate(millis: Long): String {
        if (millis <= 0L) return ""
        val then = Calendar.getInstance().apply { timeInMillis = millis }
        val today = Calendar.getInstance()
        fun sameDay(a: Calendar, b: Calendar) =
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (sameDay(then, today)) return "Сегодня"
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        if (sameDay(then, yesterday)) return "Вчера"
        return SimpleDateFormat("d MMM", Locale("ru")).format(Date(millis))
    }
}

// ───────────────────────────── ПАЛИТРА / ХЕЛПЕРЫ ─────────────────────────────

private val FameGreen = Color(0xFF2EE59D)
private val FameGlass = Color(0xFF1A1E1D)
private val FameSheet = Color(0xFF0F1513)

private fun pluralTracks(n: Int): String {
    val m10 = n % 10
    val m100 = n % 100
    return when {
        m10 == 1 && m100 != 11 -> "трек"
        m10 in 2..4 && m100 !in 12..14 -> "трека"
        else -> "треков"
    }
}

private fun remainingText(n: Int): String {
    val m10 = n % 10
    val m100 = n % 100
    val verb = if (m10 == 1 && m100 != 11) "Остался" else "Осталось"
    return "$verb $n ${pluralTracks(n)}"
}

private fun progressOf(a: HiddenAchievement): Float =
    (a.currentCount.toFloat() / a.targetCount.toFloat()).coerceIn(0f, 1f)

@Composable
private fun FameProgressBar(progress: Float, height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(FameGreen, Color(0xFF7CFFCB))))
        )
    }
}

@Composable
private fun LevelShield(level: Int, modifier: Modifier = Modifier, fontSize: Int = 17) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSizeCompat()) {
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(w * 0.5f, 0f)
                lineTo(w, h * 0.15f)
                lineTo(w, h * 0.55f)
                quadraticBezierTo(w, h * 0.85f, w * 0.5f, h)
                quadraticBezierTo(0f, h * 0.85f, 0f, h * 0.55f)
                lineTo(0f, h * 0.15f)
                close()
            }
            drawPath(path, Brush.verticalGradient(listOf(Color(0xFF3DF0AA), Color(0xFF1DBF7E))))
        }
        Text(
            text = level.toString(),
            fontSize = fontSize.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            modifier = Modifier.padding(bottom = 2.dp)
        )
    }
}

// matchParentSize доступен только внутри BoxScope, поэтому используем fillMaxSize-обёртку
private fun Modifier.matchParentSizeCompat(): Modifier = this.then(Modifier.fillMaxWidth().fillMaxHeight())

// ───────────────────────────── ПИЛЮЛЯ ПОД ПРОФИЛЕМ ─────────────────────────────

@Composable
fun FameProgressPill(
    level: Int,
    activeAchievement: HiddenAchievement?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(24.dp)
    val progress = activeAchievement?.let { progressOf(it) } ?: 1f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(FameGlass.copy(alpha = 0.78f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LevelShield(level, Modifier.size(width = 38.dp, height = 44.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val text = if (activeAchievement == null) {
                "Все скрытые награды получены"
            } else {
                val left = (activeAchievement.targetCount - activeAchievement.currentCount).coerceAtLeast(0)
                val masked = FameCipherEngine.maskTitle(activeAchievement.title, activeAchievement.id, progress)
                "${remainingText(left)} · $masked"
            }
            Text(
                text = text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(7.dp))
            FameProgressBar(progress, 3.dp)
        }
    }
}

// ───────────────────────────── ШТОРКА ФЕЙМА ─────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FameBottomSheet(
    level: Int,
    currentXp: Int,
    nextLevelXp: Int,
    achievements: List<HiddenAchievement>,
    gemsBalance: Int,
    onSwitchTargetFor20Gems: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val nf = NumberFormat.getIntegerInstance(Locale("ru"))
    val active = FameCipherEngine.getActiveTarget(achievements)
    val received = achievements.filter { it.unlocked }.asReversed()
    val xpProgress = if (nextLevelXp > 0) (currentXp.toFloat() / nextLevelXp.toFloat()).coerceIn(0f, 1f) else 0f
    val canSwitch = gemsBalance >= 20 && active != null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = FameSheet,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            // шапка
            Row(verticalAlignment = Alignment.CenterVertically) {
                LevelShield(level, Modifier.size(width = 58.dp, height = 68.dp), fontSize = 26)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("Фейм", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                    Text(
                        "Опыт за музыку и активность",
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            FameProgressBar(xpProgress, 6.dp)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${nf.format(currentXp)} / ${nf.format(nextLevelXp)} XP",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Text("До уровня ${level + 1}", fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f))
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Опыт за прослушивания, ежедневные заходы и функции",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.5f)
            )

            // следующая награда
            Spacer(Modifier.height(22.dp))
            Text("Следующая награда", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Spacer(Modifier.height(10.dp))
            NextRewardBlock(active)

            Spacer(Modifier.height(12.dp))
            val btnShape = RoundedCornerShape(18.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(btnShape)
                    .background(FameGlass.copy(alpha = if (canSwitch) 0.9f else 0.5f))
                    .border(
                        1.dp,
                        if (canSwitch) FameGreen.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f),
                        btnShape
                    )
                    .clickable(enabled = canSwitch, onClick = onSwitchTargetFor20Gems)
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Сменить за 20 💎",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = if (canSwitch) 1f else 0.4f)
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Баланс: $gemsBalance 💎",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )

            // полученные награды
            Spacer(Modifier.height(18.dp))
            Text("Полученные награды", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Spacer(Modifier.height(10.dp))
            if (received.isEmpty()) {
                Text(
                    "Пока пусто. Слушай треки — шифр сам раскроется.",
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.5f)
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(FameGlass.copy(alpha = 0.78f))
                        .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(20.dp))
                        .padding(vertical = 6.dp)
                ) {
                    received.forEach { ReceivedRow(it) }
                }
            }

            Spacer(Modifier.height(16.dp))
            val okShape = RoundedCornerShape(18.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(okShape)
                    .background(FameGlass.copy(alpha = 0.9f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), okShape)
                    .clickable(onClick = onDismiss)
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Понятно", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun NextRewardBlock(active: HiddenAchievement?) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(FameGlass.copy(alpha = 0.78f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), shape)
            .padding(14.dp)
    ) {
        if (active == null) {
            Text(
                "Все скрытые награды получены 🏆",
                fontSize = 14.sp,
                color = Color.White.copy(alpha = 0.8f)
            )
            return@Column
        }
        val progress = progressOf(active)
        val masked = FameCipherEngine.maskTitle(active.title, active.id, progress)
        val left = (active.targetCount - active.currentCount).coerceAtLeast(0)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🔒", fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                Text(
                    masked,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(12.dp))
            val hint = if (active.artistQuery.isBlank()) {
                "Чтобы получить это, осталось прослушать ${left} ${pluralTracks(left)}"
            } else {
                "Чтобы получить это, осталось послушать $left ${pluralTracks(left)} артиста $masked"
            }
            Text(
                hint,
                fontSize = 13.sp,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(12.dp))
        FameProgressBar(progress, 4.dp)
    }
}

@Composable
private fun ReceivedRow(a: HiddenAchievement) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Text("🏆", fontSize = 22.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                a.rewardLabel,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (a.artistQuery.isBlank()) "За общий счётчик прослушиваний" else "За треки артиста ${a.title}",
                fontSize = 13.sp,
                color = Color.White.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        a.unlockedDate?.let {
            Spacer(Modifier.width(8.dp))
            Text(it, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f))
        }
    }
}
