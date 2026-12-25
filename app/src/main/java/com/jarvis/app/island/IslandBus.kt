package com.jarvis.app.island

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Вид карточки острова. Меньше число — выше приоритет:
 * 1 голос / подтверждение шага, 2 звонок, 3 сообщение / зарядка / Bluetooth,
 * 4 ответ ИИ / сайт, 5 постоянные Live-виджеты.
 */
enum class Kind(val priority: Int) {
    /** Воздушная тревога: перебивает всё. */
    AIRALERT(0),
    VOICE(1), CONFIRM(1),
    CALL(2), CALL_ACTIVE(2), ALARM(2),
    MESSAGE(3), CHARGE(3), BLUETOOTH(3), TEST(3), HOOK(3), BATTERY(3), CLIP(3), OTP(3), PULSE(3),
    ANSWER(4), SITE_PROGRESS(4), SITE_READY(4), LOOKUP(4), TRACKID(4), QUICK(4), QR(4),
    MUSIC(5), TIMER(5), RECORD(5), DOWNLOAD(5), TRACKER(5), BUILD(5), SPEED(5), NEXT_ALARM(5),
    /** «Ядро Джарвиса» в ожидании: показывается, только когда больше ничего нет. */
    IDLE(6)
}

enum class Tone { NEUTRAL, ACCENT, POSITIVE, DANGER }

class IslandAction(
    val label: String,
    val tone: Tone = Tone.NEUTRAL,
    val dismissAfter: Boolean = true,
    val run: () -> Unit
)

class IslandItem(val id: String, val kind: Kind) {
    var title: String = ""
    var subtitle: String = ""
    var body: String = ""
    /** 0..1 — шкала; меньше нуля — шкалы нет. */
    var progress: Float = -1f
    var indeterminate: Boolean = false
    var icon: Bitmap? = null
    var actions: List<IslandAction> = emptyList()
    /** Быстрые ответы-чипсы под текстом сообщения. */
    var chips: List<IslandAction> = emptyList()
    /** Если больше нуля — карточка сама исчезает через столько мс после показа. */
    var ttlMs: Long = 0L
    /** Для таймера и записи: wall-clock (System.currentTimeMillis). */
    var whenMs: Long = 0L
    var countdown: Boolean = false
    var frozenText: String = ""
    var durationMs: Long = 0L
    var pkg: String = ""
    /** Тап по карточке (кроме кнопок): true — успешно, карточку можно убрать. */
    var onTap: (() -> Boolean)? = null
    /** Крупная картинка в раскрытой карточке (например, QR-код). */
    var image: Bitmap? = null
    /** Произвольные данные карточки (например, признак превышения скорости). */
    var aux: Any? = null
    var seq: Long = 0L
    var shownAt: Long = 0L
    val postedAt: Long = SystemClock.elapsedRealtime()
}

/**
 * Единая шина состояния острова. Все изменения идут через главный поток.
 * Окно рисует то, что вернёт [current]; когда карточек нет — окно целиком убирается.
 */
object IslandBus {
    interface Listener {
        fun onIslandChanged()
    }

    const val VOICE_ID = "voice"
    const val CONFIRM_ID = "confirm"

    private val main = Handler(Looper.getMainLooper())
    private val items = LinkedHashMap<String, IslandItem>()
    private var seqCounter = 0L
    private var pageId: String? = null
    @Volatile private var lastVoiceAt = 0L
    /** Копия [items] для чтения из любых потоков; сама [items] — только на Main. */
    private val index = java.util.concurrent.ConcurrentHashMap<String, IslandItem>()
    @Volatile private var hasVoice = false

    @Volatile var listener: Listener? = null
    @Volatile var voiceLevel: Float = 0f
    @Volatile var voicePartial: String = ""

    private val ticker: Runnable = Runnable {
        val now = SystemClock.elapsedRealtime()
        val cur = current()
        when {
            cur != null && cur.ttlMs > 0 && cur.shownAt != 0L && now - cur.shownAt >= cur.ttlMs -> {
                drop(cur.id)
                changed()
            }
            items.containsKey(VOICE_ID) && now - lastVoiceAt >= VOICE_TIMEOUT_MS -> {
                drop(VOICE_ID)
                changed()
            }
            // срок продлили (shownAt, lastVoiceAt) — досыпаем остаток
            else -> schedule()
        }
    }

    private const val VOICE_TIMEOUT_MS = 9000L

    /** Один точный будильник на ближайший срок; если сроков нет — ничего не планируем. */
    private fun schedule() {
        main.removeCallbacks(ticker)
        val now = SystemClock.elapsedRealtime()
        var delay = Long.MAX_VALUE
        val cur = current()
        if (cur != null && cur.ttlMs > 0) {
            if (cur.shownAt == 0L) cur.shownAt = now
            delay = (cur.ttlMs - (now - cur.shownAt)).coerceAtLeast(50L)
        }
        // голос может быть перекрыт подтверждением, но его таймаут всё равно идёт
        if (items.containsKey(VOICE_ID)) {
            delay = minOf(delay, (VOICE_TIMEOUT_MS - (now - lastVoiceAt)).coerceAtLeast(100L))
        }
        if (delay != Long.MAX_VALUE) main.postDelayed(ticker, delay)
    }

    private fun drop(id: String): Boolean {
        index.remove(id)
        if (id == VOICE_ID) hasVoice = false
        return items.remove(id) != null
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun changed() {
        // shownAt ставится до отрисовки; после listener планируем заново
        val cur = current()
        // перебитые тревогой карточки потом отсчитывают свой ttl заново
        if (cur?.kind == Kind.AIRALERT) items.values.forEach { if (it !== cur) it.shownAt = 0L }
        if (cur != null && cur.ttlMs > 0 && cur.shownAt == 0L) cur.shownAt = SystemClock.elapsedRealtime()
        listener?.onIslandChanged()
        schedule()
    }

    fun post(item: IslandItem) = onMain {
        if (!IslandPrefs.kindAllowed(item.kind)) return@onMain
        val old = items[item.id]
        if (old == null) IslandHaptics.onShow(item.kind)
        item.seq = old?.seq ?: ++seqCounter
        items[item.id] = item
        index[item.id] = item
        if (item.id == VOICE_ID) hasVoice = true
        if (item.kind.priority == 4) pageId = item.id
        changed()
    }

    fun remove(id: String) = onMain {
        if (drop(id)) changed()
    }

    fun removeKind(kind: Kind) = onMain {
        val ids = items.values.filter { it.kind == kind }.map { it.id }
        if (ids.isNotEmpty()) {
            ids.forEach { drop(it) }
            changed()
        }
    }

    fun get(id: String): IslandItem? = index[id]

    fun has(kind: Kind): Boolean = index.values.any { it.kind == kind }

    fun touch() = onMain { changed() }

    private fun alert(): IslandItem? =
        items.values.filter { it.kind.priority <= 3 }
            .minWithOrNull(compareBy<IslandItem>({ it.kind.priority }, { -it.seq }))

    fun pages(): List<IslandItem> {
        val all = items.values.filter { it.kind.priority >= 4 }
            .sortedWith(compareBy<IslandItem>({ it.kind.priority }, { it.seq }))
        val real = all.filter { it.kind != Kind.IDLE }
        return if (real.isEmpty()) all else real
    }

    fun current(): IslandItem? {
        alert()?.let { return it }
        val list = pages()
        if (list.isEmpty()) return null
        return list.firstOrNull { it.id == pageId } ?: list.first()
    }

    /** Сколько точек показывать снизу: только когда нет перекрывающего оповещения. */
    fun pageCount(): Int = if (alert() != null) 1 else pages().size

    fun pageIndex(): Int {
        val list = pages()
        val cur = current() ?: return 0
        return list.indexOfFirst { it.id == cur.id }.coerceAtLeast(0)
    }

    /** Показать виджет сейчас (один раз, например при включении режима «В дороге»). */
    fun focus(id: String) = onMain {
        if (items.containsKey(id)) {
            pageId = id
            changed()
        }
    }

    fun movePage(delta: Int) = onMain {
        val list = pages()
        if (list.size < 2 || alert() != null) return@onMain
        val idx = pageIndex()
        val next = ((idx + delta) % list.size + list.size) % list.size
        pageId = list[next].id
        changed()
    }

    fun clearAll() = onMain {
        items.clear()
        index.clear()
        hasVoice = false
        changed()
    }

    // ---- голосовой ввод ----

    fun voiceStart() = onMain {
        lastVoiceAt = SystemClock.elapsedRealtime()
        voicePartial = ""
        voiceLevel = 0f
        if (items[VOICE_ID] == null) post(IslandItem(VOICE_ID, Kind.VOICE).apply { title = "Слушаю" })
    }

    fun voiceLevel(level: Float) {
        voiceLevel = level
        com.jarvis.app.bip.BipHost.voiceLevel(level)
        if (hasVoice) lastVoiceAt = SystemClock.elapsedRealtime()
    }

    fun voicePartial(text: String) {
        if (!hasVoice) return
        voicePartial = text
        lastVoiceAt = SystemClock.elapsedRealtime()
    }

    fun voiceStop() = remove(VOICE_ID)
}
