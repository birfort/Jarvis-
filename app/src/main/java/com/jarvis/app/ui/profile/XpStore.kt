package com.jarvis.app.ui.profile

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.jarvis.app.cloud.Cloud
import com.jarvis.app.cloud.Profile
import com.jarvis.app.cloud.Supa
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Единственный источник суммарного XP и уровня. Сумма только растёт. */
object XpStore {
    const val LISTEN = 15L
    const val LIKE = 10L
    const val STREAK_DAY = 50L
    const val NEW_ARTIST = 25L
    const val RECAP_VIEW = 50L
    const val RECAP_SHARE = 50L

    /** Растёт при каждом изменении: экраны перечитывают значения сразу. */
    val revision = MutableStateFlow(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pushedLevel = ""
    private var lastListen = ""
    private var lastListenAt = 0L

    private fun p(c: Context) = c.applicationContext.getSharedPreferences("birfort_xp", Context.MODE_PRIVATE)
    private fun uid() = Cloud.state.value.me?.userId.orEmpty()

    /** XP, с которого начинается уровень. */
    private fun floorOf(level: Long): Long = 250L * level * (level - 1L)

    @Synchronized
    fun total(ctx: Context): Long = p(ctx).getLong("total_${uid()}", 0L)

    /** Слияние с сервером: берём максимум, локальное значение не затирается. */
    @Synchronized
    fun sync(ctx: Context, me: Profile?): Long {
        val sp = p(ctx)
        val id = me?.userId.orEmpty()
        val key = "total_$id"
        val old = sp.getLong(key, 0L)
        var total = old
        val edit = sp.edit()
        if (me != null) {
            // XP, набранный до входа, и значение из прежнего хранилища переносим один раз
            val guest = if (id.isNotEmpty()) sp.getLong("total_", 0L) else 0L
            if (guest > 0L) edit.remove("total_")
            val legacy = ctx.applicationContext.getSharedPreferences("birfort_profile_v11", Context.MODE_PRIVATE)
                .getLong("xp_total_${me.publicId}", 0L)
            total = maxOf(old + guest, legacy, me.xp, floorOf(me.level.coerceIn(1L, 1000L)))
        }
        if (total != old) {
            edit.putLong(key, total).apply()
            changed(ctx, old, total, announce = old > 0L)
        }
        if (me != null) pushLevel(me, levelFromXp(total).level)
        return total
    }

    @Synchronized
    private fun add(ctx: Context, amount: Long) {
        val old = total(ctx)
        p(ctx).edit().putLong("total_${uid()}", old + amount).apply()
        changed(ctx, old, old + amount, announce = true)
        Cloud.state.value.me?.let { pushLevel(it, levelFromXp(old + amount).level) }
    }

    /** Начисляет один раз для данного ключа. */
    @Synchronized
    fun addOnce(ctx: Context, key: String, amount: Long) {
        val k = "once_${uid()}_$key"
        if (p(ctx).getBoolean(k, false)) return
        p(ctx).edit().putBoolean(k, true).apply()
        add(ctx, amount)
    }

    /** Одно засчитанное прослушивание. Повтор того же трека в течение минуты не считается. */
    @Synchronized
    fun onListen(ctx: Context, artist: String, title: String) {
        if (title.isBlank()) return
        val key = "${artist.trim().lowercase()}|${title.trim().lowercase()}"
        val now = System.currentTimeMillis()
        if (key == lastListen && now - lastListenAt < 60_000L) return
        lastListen = key
        lastListenAt = now
        add(ctx, LISTEN)
        if (artist.isNotBlank()) addOnce(ctx, "artist_${artist.trim().lowercase()}", NEW_ARTIST)
        streak(ctx)
    }

    fun onLike(ctx: Context, artist: String, title: String) =
        addOnce(ctx, "like_${artist.trim().lowercase()}|${title.trim().lowercase()}", LIKE)

    /** Бонус за второй и следующие дни подряд, не чаще раза в день. */
    private fun streak(ctx: Context) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val today = fmt.format(Calendar.getInstance().time)
        val yesterday = fmt.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.time)
        val key = "last_day_${uid()}"
        val last = p(ctx).getString(key, "")
        if (last == today) return
        p(ctx).edit().putString(key, today).apply()
        if (last == yesterday) add(ctx, STREAK_DAY)
    }

    private fun changed(ctx: Context, old: Long, new: Long, announce: Boolean) {
        revision.value += 1
        val level = levelFromXp(new).level
        if (!announce || level <= levelFromXp(old).level) return
        val app = ctx.applicationContext
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(app, "Новый уровень: $level!", Toast.LENGTH_LONG).show()
        }
    }

    /** Только колонка level через обычный PATCH; сигнатуры RPC не меняются. Отказ сервера не критичен. */
    private fun pushLevel(me: Profile, level: Int) {
        val mark = "${me.userId}:$level"
        if (me.userId.isBlank() || level <= me.level || mark == pushedLevel) return
        pushedLevel = mark
        scope.launch {
            runCatching { Supa.patch("profiles", listOf("id" to "eq.${me.userId}"), JSONObject().put("level", level)) }
        }
    }
}
