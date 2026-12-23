package com.jarvis.app.ui.dotify

import androidx.compose.runtime.collectAsState
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

// ───────────────────────────── МОДЕЛЬ ─────────────────────────────

/** Жизненный цикл скрытой ачивки: LOCKED → CLAIMABLE (выполнена, не забрана) → CLAIMED (награда выдана). */
enum class FameState { LOCKED, CLAIMABLE, CLAIMED }

/** Слот, в который надевается награда Фейма. */
enum class RewardSlot(val label: String) {
    TITLE("Титул"), EMBLEM("Эмблема"), FRAME("Рамка"), SKIN("Скин"), EFFECT("Эффект")
}

data class HiddenAchievement(
    val id: String,
    val title: String,
    val artistQuery: String,
    val targetCount: Int,
    val currentCount: Int,
    val rewardGems: Int,
    val rewardLabel: String,
    /** Условие выполнено (currentCount >= targetCount). Награда может быть ещё не забрана — см. [state]. */
    val unlocked: Boolean,
    val unlockedDate: String? = null,
    val claimed: Boolean = false,
    val claimedDate: String? = null,
    val claimedAtMs: Long = 0L,
    val slot: RewardSlot = RewardSlot.TITLE,
    val rarity: String = "EPIC",
    val lore: String = ""
) {
    val state: FameState
        get() = when {
            !unlocked -> FameState.LOCKED
            !claimed -> FameState.CLAIMABLE
            else -> FameState.CLAIMED
        }

    /** «11:11» из «Титул «11:11»». */
    val rewardName: String
        get() = rewardLabel.substringAfter('«', rewardLabel).substringBefore('»')

    /** «Титул» из «Титул «11:11»». */
    val rewardKind: String
        get() = rewardLabel.substringBefore(" «", rewardLabel)

    val artKey: String get() = "fame:$id"

    val artCategory: String
        get() = when (slot) {
            RewardSlot.TITLE -> "TITLE"
            RewardSlot.EMBLEM -> "EMBLEM"
            RewardSlot.FRAME -> "FRAME"
            RewardSlot.SKIN -> "SKIN"
            RewardSlot.EFFECT -> "EFFECT"
        }

    fun badge(): BadgeSpec = BadgeSpec(label = rewardName, rarity = rarity, category = artCategory, artKey = artKey)

    /** «09 дек. 2026» — дата получения награды. */
    val claimedFull: String
        get() = if (claimedAtMs > 0L) SimpleDateFormat("dd MMM yyyy", Locale("ru")).format(Date(claimedAtMs)) else ""
}

data class ClaimResult(val gems: Int, val rewardLabel: String, val achievementId: String)

private data class AchievementDef(
    val id: String,
    val title: String,
    val artistQuery: String, // варианты через '|'; пусто = общий счётчик
    val targetCount: Int,
    val rewardGems: Int,
    val rewardLabel: String,
    val slot: RewardSlot,
    val rarity: String,
    val lore: String
)

// ───────────────────────────── ДВИЖОК ШИФРА ─────────────────────────────

object FameCipherEngine {

    private const val PREFS = "jarvis_fame_prefs"
    private const val KEY_TOTAL = "total_plays"
    private const val KEY_MANUAL = "manual_target"
    private const val KEY_GEMS = "gems_balance"
    private const val KEY_MIGRATED = "claim_v2_migrated"
    private const val SWITCH_COST = 20

    @Volatile
    private var manualTargetId: String? = null

    private val catalog: List<AchievementDef> = listOf(
        AchievementDef(
            "kishlak", "Кишлак", "кишлак|kishlak", 50, 30, "Титул «11:11»", RewardSlot.TITLE, "EPIC",
            "Часы застыли на одинаковых цифрах. Загадай желание — оно прозвучит в тишине тёмного неона."
        ),
        AchievementDef(
            "sleep_phase", "Автостопом по фазе сна", "автостопом по фазе сна", 40, 25, "Аура «Эхо 51»", RewardSlot.EFFECT, "RARE",
            "Маяк, который светит в фазе сна. Радиоволны возвращаются эхом — ты не один на этой частоте."
        ),
        AchievementDef(
            "lesopolosa", "ЛЕСОПОЛОСА", "лесополоса", 35, 25, "Рамка «Лес»", RewardSlot.FRAME, "RARE",
            "Ночной хвойный лес по краю аватара. Холодный лунный свет и туман между стволов."
        ),
        AchievementDef(
            "lazzy2wice", "LAZZY2WICE", "lazzy2wice|lazzy 2wice|lazzy2 wice", 45, 30, "Эффект «Сепия сетчатки»", RewardSlot.EFFECT, "EPIC",
            "Тёплый плёночный кадр: виньетка, зерно и блик в зрачке. Мир выцветает до сепии."
        ),
        AchievementDef(
            "ddlion", "ddlion", "ddlion", 30, 25, "Скин «Зеркало 2»", RewardSlot.SKIN, "EPIC",
            "Хромированное зеркало с трещиной. Отражение смотрит в ответ — дважды."
        ),
        AchievementDef(
            "triplesixdelete", "triplesixdelete", "triplesixdelete", 60, 40, "Эмблема «zxc cat»", RewardSlot.EMBLEM, "MYTHIC",
            "Кибер-кот с неоновыми глазами. Контур рябит глитчем, когда он смотрит на тебя."
        ),
        AchievementDef(
            "itai_maid", "Itai The Maid", "itai the maid|itai", 40, 30, "Титул «Firmamentum»", RewardSlot.TITLE, "EPIC",
            "Небосвод над головой и тонкие линии созвездий. Каждая звезда — прослушанный трек."
        ),
        AchievementDef(
            "letov", "Егор Летов", "егор летов|летов|yegor letov", 50, 35, "Реликвия «Поезд ушёл»", RewardSlot.EMBLEM, "MYTHIC",
            "Рельсы уходят за горизонт, остаются искры и гул. Поезд ушёл — музыка осталась."
        ),
        AchievementDef(
            "total_3500", "Общий счётчик 3500", "", 3500, 80, "Титул «993 // VOID»", RewardSlot.TITLE, "MYTHIC",
            "Разлом в пустоте, на краю которого выгравировано 993. Заглянул — значит, дослушал."
        ),
        AchievementDef(
            "total_8000", "Общий счётчик 8000", "", 8000, 150, "Корона «APEX RELIC»", RewardSlot.EMBLEM, "RELIC",
            "Корона реликвии: золото, неон и частицы, что парят над тем, кто дослушал до конца."
        )
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun normalize(s: String): String = s.lowercase(Locale.ROOT).replace('ё', 'е').trim()

    // ── Шифр ──

    /**
     * Детерминированно (по id.hashCode()) открывает буквы пропорционально progress.
     * Порядок открытия фиксирован, поэтому с ростом прогресса открытые буквы только добавляются.
     * Маскируются только буквы и цифры, пробелы и спецсимволы остаются. Скрытая буква — «×».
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
                else -> sb.append('×')
            }
        }
        return sb.toString()
    }

    /** Активная цель — только среди невыполненных (LOCKED). Выполненные ждут кнопки «Забрать». */
    fun getActiveTarget(achievements: List<HiddenAchievement>): HiddenAchievement? {
        val manual = manualTargetId?.let { id ->
            achievements.firstOrNull { it.id == id && !it.unlocked }
        }
        if (manual != null) return manual
        val open = achievements.filter { !it.unlocked }
        val pool = open.filter { it.artistQuery.isNotBlank() }.ifEmpty { open }
        return pool.maxByOrNull { it.currentCount.toFloat() / it.targetCount.toFloat() }
    }

    /** Выполненные, но не забранные награды. */
    fun claimable(achievements: List<HiddenAchievement>): List<HiddenAchievement> =
        achievements.filter { it.state == FameState.CLAIMABLE }

    // ── Прогресс ──

    /** Растёт после каждого засчитанного прослушивания: экраны перечитывают прогресс сразу. */
    val revision = kotlinx.coroutines.flow.MutableStateFlow(0)

    @Synchronized
    fun recordTrackPlay(context: Context, artist: String, title: String) {
        if (artist.isBlank() && title.isBlank()) return
        val p = prefs(context)
        migrateIfNeeded(p)
        val editor = p.edit()
        val now = System.currentTimeMillis()
        val artistNorm = normalize(artist)

        val newTotal = p.getInt(KEY_TOTAL, 0) + 1
        editor.putInt(KEY_TOTAL, newTotal)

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

            // Условие выполнено → CLAIMABLE. Кристаллы и предмет выдаёт только claim().
            if (count >= def.targetCount) {
                editor.putBoolean("unlocked_${def.id}", true)
                editor.putLong("unlocked_at_${def.id}", now)
                val app = context.applicationContext
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(app, "Новое достижение! Заберите награду в профиле", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        editor.apply()
        revision.value += 1
    }

    /** Старые версии выдавали гемы сразу при выполнении: такие ачивки считаем уже забранными. */
    private fun migrateIfNeeded(p: android.content.SharedPreferences) {
        if (p.getBoolean(KEY_MIGRATED, false)) return
        val e = p.edit()
        for (def in catalog) {
            if (p.getBoolean("unlocked_${def.id}", false) && !p.getBoolean("claimed_${def.id}", false)) {
                e.putBoolean("claimed_${def.id}", true)
                e.putLong("claimed_at_${def.id}", p.getLong("unlocked_at_${def.id}", System.currentTimeMillis()))
            }
        }
        e.putBoolean(KEY_MIGRATED, true)
        e.apply()
    }

    @Synchronized
    fun loadAchievements(context: Context): List<HiddenAchievement> {
        val p = prefs(context)
        migrateIfNeeded(p)
        manualTargetId = p.getString(KEY_MANUAL, null)
        val total = p.getInt(KEY_TOTAL, 0)

        return catalog.map { def ->
            val isTotal = def.artistQuery.isBlank()
            val unlocked = p.getBoolean("unlocked_${def.id}", false)
            val claimed = unlocked && p.getBoolean("claimed_${def.id}", false)
            val claimedAt = if (claimed) p.getLong("claimed_at_${def.id}", 0L) else 0L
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
                unlockedDate = if (unlocked) formatDate(p.getLong("unlocked_at_${def.id}", 0L)) else null,
                claimed = claimed,
                claimedDate = if (claimed) formatDate(claimedAt) else null,
                claimedAtMs = claimedAt,
                slot = def.slot,
                rarity = def.rarity,
                lore = def.lore
            )
        }
    }

    /**
     * «Забрать награду»: начисляет кристаллы, выдаёт предмет (он появляется в «Полученных наградах»
     * и становится доступен для экипировки) и переводит ачивку в CLAIMED. Повторный вызов вернёт null.
     */
    @Synchronized
    fun claim(context: Context, id: String): ClaimResult? {
        val p = prefs(context)
        migrateIfNeeded(p)
        val def = catalog.firstOrNull { it.id == id } ?: return null
        if (!p.getBoolean("unlocked_$id", false)) return null
        if (p.getBoolean("claimed_$id", false)) return null
        p.edit()
            .putBoolean("claimed_$id", true)
            .putLong("claimed_at_$id", System.currentTimeMillis())
            .putInt(KEY_GEMS, p.getInt(KEY_GEMS, 0) + def.rewardGems)
            .apply()
        return ClaimResult(def.rewardGems, def.rewardLabel, id)
    }

    // ── Экипировка полученных наград (локально) ──

    private fun equipKey(slot: RewardSlot) = "equipped_${slot.name}"

    fun equippedId(context: Context, slot: RewardSlot): String? = prefs(context).getString(equipKey(slot), null)

    fun isEquipped(context: Context, id: String): Boolean {
        val def = catalog.firstOrNull { it.id == id } ?: return false
        return equippedId(context, def.slot) == id
    }

    /** Надевает уже забранную награду в её слот; прежняя в этом слоте заменяется. */
    fun equipLocal(context: Context, id: String): Boolean {
        val def = catalog.firstOrNull { it.id == id } ?: return false
        val p = prefs(context)
        if (!p.getBoolean("claimed_$id", false)) return false
        p.edit().putString(equipKey(def.slot), id).apply()
        return true
    }

    fun unequipLocal(context: Context, slot: RewardSlot) {
        prefs(context).edit().remove(equipKey(slot)).apply()
    }

    /** Надетая награда слота (null, если ничего не надето или награда не забрана). */
    fun equippedAchievement(context: Context, slot: RewardSlot): HiddenAchievement? {
        val id = equippedId(context, slot) ?: return null
        return loadAchievements(context).firstOrNull { it.id == id && it.claimed }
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

/** Яркая пульсирующая кнопка «Забрать награду». */
@Composable
private fun ClaimButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val t = rememberInfiniteTransition(label = "claimBtn")
    val glow by t.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "claimGlow"
    )
    val shape = RoundedCornerShape(if (compact) 16.dp else 20.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(FameGreen, Color(0xFF7CFFCB))))
            .border(1.5.dp, Color.White.copy(alpha = glow * 0.7f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 14.dp else 18.dp, vertical = if (compact) 9.dp else 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = Color(0xFF04140D),
            fontSize = if (compact) 13.sp else 17.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
    }
}

// ───────────────────────────── [Титул] Ник [Эмблема] ─────────────────────────────

/**
 * Описание бейджа возле ника. [artKey] = «fame:<id>» для наград Фейма, иначе — название предмета каталога
 * (по нему ItemArtwork подбирает отрисовку).
 */
data class BadgeSpec(
    val label: String,
    val rarity: String = "",
    val category: String = "",
    val artKey: String = label
)

private fun badgeChipColor(spec: BadgeSpec): Color = when (spec.artKey) {
    "fame:kishlak" -> Color(0xFFB388FF)
    "fame:itai_maid" -> Color(0xFF8FB8FF)
    "fame:total_3500" -> Color(0xFFB04CFF)
    else -> rarityColor(spec.rarity)
}

@Composable
private fun BadgeTitleChip(spec: BadgeSpec, nameSize: TextUnit, family: FontFamily?) {
    val rc = badgeChipColor(spec)
    val tr = rememberInfiniteTransition(label = "titleChip")
    val a by tr.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "titleChipA"
    )
    val shape = RoundedCornerShape(8.dp)
    val fs = (nameSize.value * 0.46f).coerceIn(9f, 15f).sp
    Box(
        Modifier
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(rc.copy(alpha = 0.34f), rc.copy(alpha = 0.10f))))
            .border(1.dp, rc.copy(alpha = a), shape)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            spec.label,
            color = Color.White.copy(alpha = 0.95f),
            fontSize = fs,
            fontWeight = FontWeight.Bold,
            fontFamily = family,
            maxLines = 1
        )
    }
}

@Composable
private fun BadgeEmblem(spec: BadgeSpec, size: Dp) {
    ItemArtwork(
        itemKey = spec.artKey,
        category = spec.category.ifBlank { "EMBLEM" },
        rarity = spec.rarity,
        modifier = Modifier.size(size)
    )
}

/**
 * Единый компонент имени пользователя: [Титул] Никнейм [Эмблема].
 * Применяется в шапке профиля, карточках друзей/комнат и окне предпросмотра наград.
 * [stacked] — титул над ником по центру (для предпросмотра).
 */
@Composable
fun UserBadgeNameRow(
    nickname: String,
    modifier: Modifier = Modifier,
    title: BadgeSpec? = null,
    emblem: BadgeSpec? = null,
    nameSize: TextUnit = 22.sp,
    nameColor: Color = Color.White,
    fontFamily: FontFamily? = null,
    stacked: Boolean = false,
    emblemSize: Dp = 22.dp
) {
    if (stacked) {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (title != null) BadgeTitleChip(title, nameSize, fontFamily)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    nickname,
                    modifier = Modifier.weight(1f, fill = false),
                    color = nameColor,
                    fontSize = nameSize,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = fontFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (emblem != null) BadgeEmblem(emblem, emblemSize)
            }
        }
    } else {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (title != null) BadgeTitleChip(title, nameSize, fontFamily)
            Text(
                nickname,
                modifier = Modifier.weight(1f, fill = false),
                color = nameColor,
                fontSize = nameSize,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = fontFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (emblem != null) BadgeEmblem(emblem, emblemSize)
        }
    }
}

// ───────────────────────────── ПИЛЮЛЯ ПОД ПРОФИЛЕМ ─────────────────────────────

/**
 * Пилюля уровня и Фейма. Слева — щит с уровнем; справа — счётчик и зашифрованное название активной цели + полоска.
 * Если есть выполненная, но не забранная награда — вместо цели показывается она и кнопка «Забрать».
 */
@Composable
fun FameProgressPill(
    level: Int,
    activeAchievement: HiddenAchievement?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    claimable: HiddenAchievement? = null,
    claimableCount: Int = 0,
    onClaim: () -> Unit = {}
) {
    val shape = RoundedCornerShape(24.dp)
    val progress = if (claimable != null) 1f else activeAchievement?.let { progressOf(it) } ?: 1f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(FameGlass.copy(alpha = 0.78f))
            .border(1.dp, if (claimable != null) FameGreen.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LevelShield(level, Modifier.size(width = 38.dp, height = 44.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (claimable != null) {
                Text(
                    text = if (claimableCount > 1) "Наград готово: $claimableCount" else "Награда готова",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = FameGreen,
                    maxLines = 1
                )
                Text(
                    text = claimable.rewardLabel,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (activeAchievement == null) {
                Text(
                    "Все скрытые награды получены",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                val masked = FameCipherEngine.maskTitle(activeAchievement.title, activeAchievement.id, progress)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "${activeAchievement.currentCount} ${pluralTracks(activeAchievement.currentCount)}",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = masked,
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            FameProgressBar(progress, 3.dp)
        }
        if (claimable != null) {
            Spacer(Modifier.width(10.dp))
            ClaimButton("Забрать", onClaim, compact = true)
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
    onDismiss: () -> Unit,
    nickname: String = "",
    onChanged: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val nf = NumberFormat.getIntegerInstance(Locale("ru"))
    var rev by remember { mutableIntStateOf(0) }
    var previewId by remember { mutableStateOf<String?>(null) }
    var banner by remember { mutableStateOf<String?>(null) }

    // всегда читаем свежее состояние: после «Забрать» / «Надеть» rev меняется
    val liveRev by FameCipherEngine.revision.collectAsState()
    val list = remember(rev, liveRev, achievements) { FameCipherEngine.loadAchievements(ctx) }
    val gems = remember(rev, liveRev, gemsBalance) { FameCipherEngine.getGems(ctx) }
    val active = FameCipherEngine.getActiveTarget(list)
    val ready = list.filter { it.state == FameState.CLAIMABLE }
    val received = list.filter { it.state == FameState.CLAIMED }.sortedByDescending { it.claimedAtMs }
    val xpProgress = if (nextLevelXp > 0) (currentXp.toFloat() / nextLevelXp.toFloat()).coerceIn(0f, 1f) else 0f
    val canSwitch = gems >= 20 && active != null

    LaunchedEffect(banner) {
        if (banner != null) {
            delay(3000)
            banner = null
        }
    }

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

            AnimatedVisibility(
                visible = banner != null,
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 }
            ) {
                Box(
                    Modifier
                        .padding(top = 14.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(FameGreen.copy(alpha = 0.18f))
                        .border(1.dp, FameGreen.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Text(banner.orEmpty(), color = FameGreen, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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

            // готово к получению
            if (ready.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Готово к получению", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(FameGreen),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(ready.size.toString(), color = Color(0xFF04140D), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                ready.forEach { a ->
                    ClaimableCard(a) {
                        val res = FameCipherEngine.claim(ctx, a.id)
                        if (res != null) {
                            banner = "+${res.gems} 💎 · ${res.rewardLabel} получена"
                            rev++
                            onChanged()
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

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
                    .clickable(enabled = canSwitch) {
                        onSwitchTargetFor20Gems()
                        rev++
                    }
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
                "Баланс: $gems 💎",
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
                    received.forEach { a ->
                        ReceivedRow(a, equipped = FameCipherEngine.isEquipped(ctx, a.id)) { previewId = a.id }
                    }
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

    val pv = previewId?.let { id -> list.firstOrNull { it.id == id && it.claimed } }
    if (pv != null) {
        FameRewardPreviewSheet(
            a = pv,
            nickname = nickname,
            onDismiss = { previewId = null },
            onChanged = {
                rev++
                onChanged()
            }
        )
    }
}

@Composable
private fun ClaimableCard(a: HiddenAchievement, onClaim: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(FameGlass.copy(alpha = 0.85f))
            .border(1.dp, FameGreen.copy(alpha = 0.45f), shape)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ItemArtwork(itemKey = a.artKey, category = a.artCategory, rarity = a.rarity, modifier = Modifier.size(56.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    a.rewardLabel,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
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
                Text("+${a.rewardGems} 💎", fontSize = 13.sp, color = FameGreen, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(12.dp))
        ClaimButton("Забрать награду", onClaim, Modifier.fillMaxWidth())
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
private fun ReceivedRow(a: HiddenAchievement, equipped: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ItemArtwork(
            itemKey = a.artKey,
            category = a.artCategory,
            rarity = a.rarity,
            modifier = Modifier.size(48.dp)
        )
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
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (equipped) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(FameGreen.copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) { Text("надето", fontSize = 11.sp, color = FameGreen, fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(3.dp))
            }
            a.claimedDate?.let {
                Text(it, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f))
            }
        }
    }
}

// ───────────────────────────── ПРЕДПРОСМОТР НАГРАДЫ ─────────────────────────────

/**
 * Шторка предпросмотра полученной награды: анимированная карточка, как предмет выглядит рядом с ником,
 * название, описание, «Получено: …» и «Надеть» / «Снять».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FameRewardPreviewSheet(
    a: HiddenAchievement,
    nickname: String,
    onDismiss: () -> Unit,
    onChanged: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var rev by remember { mutableIntStateOf(0) }
    val equipped = remember(rev, a.id) { FameCipherEngine.isEquipped(ctx, a.id) }
    val curTitle = remember(rev) { FameCipherEngine.equippedAchievement(ctx, RewardSlot.TITLE) }
    val curEmblem = remember(rev) { FameCipherEngine.equippedAchievement(ctx, RewardSlot.EMBLEM) }

    // в превью подставляем именно эту награду; остальной слот — как сейчас надето
    val titleSpec = if (a.slot == RewardSlot.TITLE) a.badge() else curTitle?.badge()
    val emblemSpec = if (a.slot == RewardSlot.EMBLEM) a.badge() else curEmblem?.badge()
    val nick = nickname.ifBlank { "birfort" }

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
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val cardShape = RoundedCornerShape(24.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(FameGlass.copy(alpha = 0.6f))
                    .border(1.dp, Color.White.copy(alpha = 0.06f), cardShape)
                    .padding(vertical = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ItemArtwork(
                        itemKey = a.artKey,
                        category = a.artCategory,
                        rarity = a.rarity,
                        modifier = Modifier.size(150.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    UserBadgeNameRow(
                        nickname = nick,
                        title = titleSpec,
                        emblem = emblemSpec,
                        nameSize = 22.sp,
                        stacked = true,
                        emblemSize = 24.dp
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                a.rewardLabel,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                a.lore,
                fontSize = 15.sp,
                color = Color.White.copy(alpha = 0.78f),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            if (a.claimedFull.isNotBlank()) {
                Text(
                    "Получено: ${a.claimedFull}",
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(18.dp))
            ClaimButton(
                text = if (equipped) "Снять" else "Надеть",
                onClick = {
                    if (equipped) {
                        FameCipherEngine.unequipLocal(ctx, a.slot)
                        Toast.makeText(ctx, "Снято: ${a.rewardLabel}", Toast.LENGTH_SHORT).show()
                    } else if (FameCipherEngine.equipLocal(ctx, a.id)) {
                        Toast.makeText(ctx, "Надето: ${a.rewardLabel}", Toast.LENGTH_SHORT).show()
                    }
                    rev++
                    onChanged()
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Награды прямо в профиле: забрать, надеть, прогресс закрытых. */
@androidx.compose.runtime.Composable
fun FameGiftsRow(accent: androidx.compose.ui.graphics.Color) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rev by FameCipherEngine.revision.collectAsState()
    val list = androidx.compose.runtime.remember(rev) {
        FameCipherEngine.loadAchievements(ctx)
            .sortedBy { if (it.unlocked && !it.claimed) 0 else if (it.claimed) 1 else 2 }
    }
    val white = androidx.compose.ui.graphics.Color.White
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    androidx.compose.material3.Text("Подарки и рамки", color = white)
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
    ) {
        items(list.size, key = { list[it].id }) { i ->
            val a = list[i]
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier
                    .width(170.dp)
                    .background(white.copy(alpha = if (a.unlocked) 0.14f else 0.06f), shape)
                    .border(1.dp, accent.copy(alpha = if (a.unlocked) 0.8f else 0.2f), shape)
                    .padding(12.dp)
            ) {
                androidx.compose.material3.Text(a.title, color = white, maxLines = 1)
                androidx.compose.material3.Text(a.rewardLabel, color = white.copy(alpha = 0.65f), maxLines = 2, minLines = 2)
                if (!a.unlocked) {
                    androidx.compose.material3.Text(
                        "${a.currentCount.coerceAtMost(a.targetCount)} / ${a.targetCount}", color = accent
                    )
                } else {
                    val worn = a.claimed && FameCipherEngine.isEquipped(ctx, a.id)
                    androidx.compose.material3.TextButton(
                        enabled = !worn,
                        onClick = {
                            if (!a.claimed) FameCipherEngine.claim(ctx, a.id) else FameCipherEngine.equipLocal(ctx, a.id)
                            FameCipherEngine.revision.value += 1
                        }
                    ) {
                        androidx.compose.material3.Text(if (!a.claimed) "Забрать" else if (worn) "Надето" else "Надеть", color = accent)
                    }
                }
            }
        }
    }
}
