package com.jarvis.app.cloud

import android.app.Application
import android.content.Context
import com.jarvis.app.island.MediaIslandController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class CloudState(
    val phase: String = "boot", // boot | ready | offline | error
    val error: String = "",
    val deviceNote: String = "",
    val rt: String = "off", // off | connecting | live | error
    val me: Profile? = null,
    val peers: Map<String, Profile> = emptyMap(),
    val orbits: List<Orbit> = emptyList(),
    val search: Profile? = null,
    val searchMsg: String = "",
    val catalog: List<ItemDef> = emptyList(),
    val inventory: List<InvItem> = emptyList(),
    val listings: List<Listing> = emptyList(),
    val myRequests: List<AccessReq> = emptyList(),
    val users: List<Profile> = emptyList(),
    val requests: List<AccessReq> = emptyList(),
    val treasury: List<TreasuryRow> = emptyList(),
    val treasuryLoaded: Boolean = false,
    val loadErrors: Map<String, String> = emptyMap(),
    val busy: Boolean = false,
    val toast: String = "",
    val shareTrack: Boolean = false
) {
    fun itemFor(code: String): ItemDef? = if (code.isBlank()) null else catalog.firstOrNull { it.code == code }

    /** Подпись предмета инвентаря: свой текст (CUSTOM_TITLE) или название из каталога. */
    fun invLabel(inv: InvItem): String = inv.customText.ifBlank { itemFor(inv.itemCode)?.title ?: inv.itemCode }
}

object Cloud {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _s = MutableStateFlow(CloudState())
    val state: StateFlow<CloudState> = _s.asStateFlow()

    private var app: Application? = null
    private var initialized = false
    private var supervisorJob: Job? = null
    private var pollJob: Job? = null
    private var sessionUid = ""

    @Volatile private var booting = false
    private var toastJob: Job? = null
    private var lastSharedTrack = ""
    private var lastFameKey = ""
    private var lastUserQuery = ""

    // ===================== Запуск =====================

    /** Локальная инициализация без сети и без сессии. */
    @Synchronized
    fun init(ctx: Context) {
        if (initialized) return
        val a = ctx.applicationContext as Application
        app = a
        Supa.init(a)
        initialized = true
        _s.update { it.copy(shareTrack = Supa.kv("share_track") == "1") }
        scope.launch { trackWatcher() }
    }

    /** Единственная точка запуска облачной сессии: только после входа (CloudBridge.onAuthenticated). */
    @Synchronized
    fun startSession(ctx: Context? = null) {
        if (ctx != null) init(ctx)
        val uid = Supa.userId()
        if (!initialized || Supa.external == null || uid.isBlank()) return
        // смена аккаунта без выхода: данные и каналы прежнего пользователя не переносим
        if (sessionUid.isNotBlank() && sessionUid != uid) onSignedOut()
        sessionUid = uid
        val sup = supervisorJob
        if (sup == null || (sup.isCompleted && _s.value.phase != "ready")) {
            _s.update { it.copy(phase = "boot", error = "") }
            supervisorJob = scope.launch { supervisor() }
        }
        if (pollJob?.isActive != true) pollJob = scope.launch { pollLoop() }
    }

    fun retry() {
        if (!booting && _s.value.phase != "ready") startSession()
    }

    /** Сброс облачного состояния после выхода из аккаунта. */
    @Synchronized
    fun onSignedOut() {
        supervisorJob?.cancel()
        pollJob?.cancel()
        supervisorJob = null
        pollJob = null
        booting = false
        sessionUid = ""
        Realtime.stop()
        _s.update {
            it.copy(
                phase = "offline",
                error = "Вы вышли из аккаунта",
                deviceNote = "",
                rt = "off",
                me = null,
                peers = emptyMap(),
                orbits = emptyList(),
                search = null,
                searchMsg = "",
                inventory = emptyList(),
                myRequests = emptyList(),
                users = emptyList(),
                requests = emptyList(),
                treasury = emptyList(),
                treasuryLoaded = false,
                loadErrors = emptyMap(),
                busy = false
            )
        }
    }

    private suspend fun supervisor() {
        if (booting) return
        booting = true
        try {
            while (true) {
                try {
                    bootstrap()
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SupaException) {
                    _s.update { it.copy(phase = if (e.isNetwork) "offline" else "error", error = Humanize.err(e)) }
                    delay(if (e.isNetwork) 10_000L else if (e.code == "no_session") 2_000L else 30_000L)
                } catch (e: Exception) {
                    _s.update { it.copy(phase = "error", error = e.message ?: e.javaClass.simpleName) }
                    delay(30_000L)
                }
            }
        } finally {
            booting = false
        }
    }

    private suspend fun bootstrap() {
        _s.update { it.copy(phase = "boot", error = "") }
        Supa.ensureSession()
        bindDevice()
        loadMe()
        _s.update { it.copy(phase = "ready") }
        safe("orbits") { refreshOrbits(false) }
        safe("catalog") { loadCatalog() }
        safe("inventory") { loadInventory() }
        safe("market") { loadListings() }
        safe("requests") { loadMyRequests() }
        Realtime.start(scope, { t, ty, r -> onRealtime(t, ty, r) }) { st -> _s.update { it.copy(rt = st) } }
    }

    /**
     * Мягкая проверка отсутствия таблицы/колонки в схеме PostgREST (PGRST205 / PGRST204 / 42P01 / 42703),
     * чтобы вкладки Магазина, Рынка и Орбит не перекрывались красными ошибками схемы.
     */
    private fun isMissingSchemaError(code: String, message: String): Boolean {
        val c = code.uppercase()
        val m = message.lowercase()
        return c == "PGRST205" ||
            c == "PGRST204" ||
            c == "42P01" ||
            c == "42703" ||
            m.contains("pgrst205") ||
            m.contains("pgrst204") ||
            m.contains("could not find the table") ||
            (m.contains("could not find the") && m.contains("column")) ||
            m.contains("does not exist") ||
            m.contains("schema cache")
    }

    private suspend fun safe(name: String, block: suspend () -> Unit) {
        try {
            block()
            _s.update { it.copy(loadErrors = it.loadErrors - name) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SupaException) {
            if (isMissingSchemaError(e.code, e.message)) {
                _s.update { it.copy(loadErrors = it.loadErrors - name) }
            } else {
                _s.update { it.copy(loadErrors = it.loadErrors + (name to Humanize.err(e))) }
            }
        } catch (e: Exception) {
            val msg = e.message ?: "ошибка"
            if (isMissingSchemaError("", msg)) {
                _s.update { it.copy(loadErrors = it.loadErrors - name) }
            } else {
                _s.update { it.copy(loadErrors = it.loadErrors + (name to msg)) }
            }
        }
    }

    private suspend fun bindDevice() {
        val a = app ?: return
        val fp = DeviceFingerprint.get(a)
        if (Supa.kv("fp_bound") == fp + "|" + Supa.userId()) return
        val r = Supa.rpc("bind_device_fingerprint", JSONObject().put("p_fingerprint", fp))
        if (r.ok) {
            Supa.setKv("fp_bound", fp + "|" + Supa.userId())
            _s.update { it.copy(deviceNote = "") }
        } else if (isMissingSchemaError(r.raw, r.message)) {
            _s.update { it.copy(deviceNote = "") }
        } else {
            _s.update { it.copy(deviceNote = r.message) }
        }
    }

    // ===================== Утилиты =====================

    /** PATCH ровно по фильтрам; пустой ответ значит, что RLS не пустил или записи нет. */
    private suspend fun patchOne(table: String, filters: List<Pair<String, String>>, body: JSONObject): JSONArray {
        val r = Supa.patch(table, filters, body)
        if (r.length() == 0) throw SupaException(403, "no_rows", "Сервер не изменил запись: нет прав или записи не существует")
        return r
    }

    private fun nowIso(): String = Instant.now().toString()

    private fun act(block: suspend () -> Unit) {
        scope.launch {
            _s.update { it.copy(busy = true) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SupaException) {
                toast(explain(e))
            } catch (e: Exception) {
                toast("Ошибка: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                _s.update { it.copy(busy = false) }
            }
        }
    }

    /** Человеческий текст + точный текст сервера в скобках, если они различаются. */
    private fun explain(e: SupaException): String {
        val h = Humanize.err(e)
        return if (e.isNetwork || h == e.message) h else "$h [${e.message}]"
    }

    private fun fail(r: Supa.RpcResult): String =
        if (r.raw.isBlank() || r.raw == r.message) r.message else "${r.message} [${r.raw}]"

    private fun mintLabel(mint: Long, supply: Long): String = when {
        mint <= 0L -> ""
        supply > 0L -> "Mint #$mint/$supply"
        else -> "Mint #$mint"
    }

    private fun slotName(slot: String): String = when (slot) {
        "skin" -> "скин"
        "frame" -> "рамка"
        "title" -> "титул"
        "emblem" -> "эмблема"
        else -> slot
    }

    fun toast(m: String) {
        _s.update { it.copy(toast = m) }
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(5000)
            _s.update { s -> if (s.toast == m) s.copy(toast = "") else s }
        }
    }

    fun clearToast() = _s.update { it.copy(toast = "") }

    private fun applyMe(p: Profile) = _s.update { it.copy(me = p) }

    private fun normalizePublicId(input: String): String? {
        val digits = input.trim().removePrefix("#").trim()
        if (digits.isEmpty() || digits.length > 6 || !digits.all { it.isDigit() }) return null
        return "#" + digits.padStart(6, '0')
    }

    // ===================== Профиль =====================

    private suspend fun loadMe() {
        val uid = Supa.userId()
        var p: Profile? = null
        for (attempt in 0 until 4) {
            try {
                val arr = Supa.get(Schema.PROFILES, "select" to "*", "id" to "eq.$uid", "limit" to "1")
                p = arr.objects().firstOrNull()?.let { Profile.from(it) }
                if (p != null) break
            } catch (e: SupaException) {
                if (!isMissingSchemaError(e.code, e.message) && attempt == 3) throw e
            }
            delay(700)
        }
        val me = p ?: buildFallbackProfile(uid)
        applyMe(me)
    }

    private fun buildFallbackProfile(uid: String): Profile {
        val snap = CloudBridge.snapshot.value
        val dto = snap?.profile
        val sub = snap?.subscription
        val emailNick = CloudBridge.currentEmail()?.substringBefore("@").orEmpty()
        return Profile(
            userId = uid,
            publicId = "",
            nickname = dto?.username?.ifBlank { emailNick } ?: emailNick.ifBlank { "User" },
            role = "USER",
            creatorBadge = "",
            tier = sub?.tier?.name ?: "FREE",
            tierExpiresAt = 0L,
            trialUsed = false,
            crystals = (dto?.crystals ?: 0).toLong(),
            xp = 0L,
            level = 1L,
            streakDays = 0L,
            tracksListened = (snap?.stats?.totalPlays ?: 0).toLong(),
            activeSkin = dto?.activeSkin.orEmpty(),
            activeFrame = "",
            activeTitleItem = dto?.activeTitle.orEmpty(),
            activeEmblemItem = dto?.activeEmblem.orEmpty(),
            fameTarget = "",
            isBanned = false,
            isAdmin = false
        )
    }

    fun refreshAll() = act {
        if (Supa.userId().isBlank()) {
            toast("Сначала войди в аккаунт")
            return@act
        }
        loadMe()
        _s.update { it.copy(phase = "ready", error = "") }
        safe("orbits") { refreshOrbits(false) }
        safe("catalog") { loadCatalog() }
        safe("inventory") { loadInventory() }
        safe("market") { loadListings() }
        safe("requests") { loadMyRequests() }
        val errs = _s.value.loadErrors
        toast(if (errs.isEmpty()) "Данные обновлены" else "Обновлено не полностью: " + errs.entries.joinToString("; ") { it.key + " — " + it.value })
    }

    fun saveNickname(raw: String) = act {
        val nick = raw.trim()
        if (nick.length !in 2..24 || nick.any { it.isISOControl() }) {
            toast("Ник: от 2 до 24 символов")
            return@act
        }
        val uid = Supa.userId()
        if (uid.isBlank()) {
            toast("Сначала войди в аккаунт")
            return@act
        }
        // Синхронизируем через JarvisCloudManager в колонку username
        val sdkRes = CloudBridge.manager().updateProfile(userId = uid, username = nick)
        if (sdkRes.isFailure) {
            patchOne(Schema.PROFILES, listOf("id" to "eq.$uid"), JSONObject().put("username", nick))
        }
        CloudBridge.refreshSnapshot(uid)
        loadMe()
        toast("Ник сохранён")
    }

    /**
     * slot: skin | frame | title | emblem.
     * Пишет в актуальные колонки profiles (active_skin, active_frame, active_title, active_emblem)
     * с автоматическим фолбэком на устаревшие имена колонок при необходимости.
     */
    fun equip(slot: String, value: String?) = act {
        val (col, legacyCol) = when (slot) {
            "skin" -> "active_skin" to "active_skin_id"
            "frame" -> "active_frame" to "active_frame_id"
            "title" -> "active_title" to "active_title_item_id"
            "emblem" -> "active_emblem" to "active_emblem_item_id"
            else -> return@act
        }
        if (value == null && (slot == "skin" || slot == "frame")) {
            toast("Скин и рамку можно только заменить другими")
            return@act
        }
        val uid = Supa.userId()
        try {
            patchOne(Schema.PROFILES, listOf("id" to "eq.$uid"), JSONObject().put(col, value ?: JSONObject.NULL))
        } catch (e: SupaException) {
            if (isMissingSchemaError(e.code, e.message)) {
                patchOne(Schema.PROFILES, listOf("id" to "eq.$uid"), JSONObject().put(legacyCol, value ?: JSONObject.NULL))
            } else {
                throw e
            }
        }
        CloudBridge.refreshSnapshot(uid)
        loadMe()
        if (value == null) {
            toast("Снято: " + slotName(slot))
        } else {
            val st = _s.value
            val label = if (slot == "title" || slot == "emblem") {
                st.inventory.firstOrNull { it.id == value }?.let { st.invLabel(it) } ?: "предмет"
            } else {
                st.itemFor(value)?.title ?: value
            }
            toast("Надето ($label)")
        }
    }

    /** Цель Фейма: item_catalog.code предмета, к которому идёт игрок; null сбрасывает цель. */
    fun setFameTarget(code: String?) = act {
        val uid = Supa.userId()
        patchOne(Schema.PROFILES, listOf("id" to "eq.$uid"), JSONObject().put("fame_target_code", code ?: JSONObject.NULL))
        loadMe()
        toast(if (code == null) "Цель Фейма сброшена" else "Цель Фейма выбрана")
    }

    /**
     * Смена цели Фейма за кристаллы. Списание делает сервер (RPC switch_fame_target, параметр p_cost):
     * прямой UPDATE profiles.crystals закрыт RLS. Локально цель меняется только после успешного ответа.
     */
    fun switchFameTarget(cost: Long, onDone: () -> Unit) = act {
        val r = Supa.rpc("switch_fame_target", JSONObject().put("p_cost", cost))
        if (r.ok) {
            loadMe()
            android.os.Handler(android.os.Looper.getMainLooper()).post(onDone)
            toast("Цель Фейма изменена: −$cost ◈")
        } else {
            toast(fail(r))
        }
    }

    // ===================== Орбиты =====================

    private suspend fun loadPeers(ids: Collection<String>) {
        val need = ids.filter { it.isNotBlank() && !_s.value.peers.containsKey(it) }.distinct()
        if (need.isEmpty()) return
        try {
            val arr = Supa.get(Schema.PROFILES, "select" to "*", "id" to "in.(${need.joinToString(",")})")
            val m = arr.objects().map { Profile.from(it) }.associateBy { it.userId }
            if (m.isNotEmpty()) _s.update { it.copy(peers = it.peers + m) }
        } catch (e: SupaException) {
            if (e.isNetwork) throw e
        }
    }

    private suspend fun refreshOrbits(effects: Boolean) {
        val me = Supa.userId()
        val rows = Supa.get(Schema.ORBITS, "select" to "*", "or" to "(user_a.eq.$me,user_b.eq.$me)", "limit" to "300").objects()
        val list = rows.map { Orbit.from(it) }
        val old = _s.value.orbits.associateBy { it.id }
        loadPeers(list.map { it.peer(me) })
        _s.update { it.copy(orbits = list) }
        if (effects) list.forEach { applyDiff(old[it.id], it) }
    }

    /** Пульс и шёпот второго устройства. Свои собственные отправки не эхом возвращаются себе. */
    private fun applyDiff(old: Orbit?, n: Orbit) {
        if (!n.accepted) return
        val a = app ?: return
        val now = System.currentTimeMillis()
        val me = Supa.userId()
        val label = _s.value.peers[n.peer(me)]?.label() ?: "Орбита"
        // Свои отправки не эхом возвращаются себе: смотрим на last_pulse_from / whisper_from.
        if (old != null && n.lastPulseFrom.isNotBlank() && n.lastPulseFrom != me &&
            n.lastPulseMs > old.lastPulseMs && now - n.lastPulseMs < 30_000L
        ) {
            OrbitFx.pulse(a, label)
        }
        if (n.whisperText.isNotBlank() && n.whisperFrom != me && n.whisperExpMs > now && n.whisperKey != (old?.whisperKey ?: "")) {
            OrbitFx.whisper(a, label, n.whisperText, n.whisperExpMs - now) { }
        }
    }

    private fun onRealtime(table: String, type: String, rec: JSONObject) {
        scope.launch {
            try {
                val me = Supa.userId()
                when (table) {
                    Schema.ORBITS -> {
                        if (type == "DELETE") {
                            val id = rec.str("id")
                            _s.update { s -> s.copy(orbits = s.orbits.filter { it.id != id }) }
                            return@launch
                        }
                        val n = Orbit.from(rec)
                        if (!n.involves(me)) return@launch
                        val old = _s.value.orbits.firstOrNull { it.id == n.id }
                        loadPeers(listOf(n.peer(me)))
                        _s.update { s -> s.copy(orbits = s.orbits.filter { it.id != n.id } + n) }
                        applyDiff(old, n)
                    }
                    Schema.PROFILES -> {
                        val p = Profile.from(rec)
                        if (p.userId == me) {
                            applyMe(p)
                        } else {
                            _s.update { s -> if (s.peers.containsKey(p.userId)) s.copy(peers = s.peers + (p.userId to p)) else s }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** Запасной канал: если Realtime не поднялся (таблица не в публикации), опрашиваем раз в 15 секунд. */
    private suspend fun pollLoop() {
        while (true) {
            delay(15_000L)
            if (_s.value.phase != "ready") continue
            try {
                if (!Realtime.isLive(Schema.ORBITS)) refreshOrbits(true)
                if (!Realtime.isLive(Schema.PROFILES)) loadMe()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun trackWatcher() {
        while (true) {
            delay(5000L)
            val s = _s.value
            val t = MediaIslandController.shownTitle
            val a = MediaIslandController.shownArtist
            // Фейм считает прослушивания независимо от «делиться треком» и от готовности облака
            val fameKey = "$a|$t"
            // встроенный плеер сам засчитывает прослушивание в момент старта звука: не дублируем
            val builtInPlaying = com.jarvis.app.player.JarvisAudioPlayer.isPlaying.value
            if (t.isNotBlank() && fameKey != lastFameKey) {
                lastFameKey = fameKey
                // на паузе встроенный плеер тоже считает сам (после порога) — иначе XP задвоится
                val own = com.jarvis.app.player.JarvisAudioPlayer.hasStarted.value &&
                    com.jarvis.app.player.JarvisAudioPlayer.currentTrack.value.title == t
                if (!builtInPlaying && !own) app?.let {
                    com.jarvis.app.ui.dotify.FameCipherEngine.recordTrackPlay(it, a, t)
                    com.jarvis.app.ui.dotify.TasteStatsTracker.recordListen(it, a, t)
                    CloudBridge.onListenRecorded(it, a, t)
                    com.jarvis.app.ui.profile.XpStore.onListen(it, a, t)
                }
            }
            if (!s.shareTrack || s.phase != "ready") continue
            val key = "$a|$t"
            if (t.isBlank() || key == lastSharedTrack) continue
            lastSharedTrack = key
            try {
                s.orbits.filter { it.accepted }.forEach { pushTrack(it, t, a) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun searchUser(input: String) = act {
        val pid = normalizePublicId(input)
        if (pid == null) {
            _s.update { it.copy(search = null, searchMsg = "Введи ID в формате #000123") }
            return@act
        }
        val p = Supa.get(Schema.PROFILES, "select" to "*", "public_id" to "eq.$pid", "limit" to "1")
            .objects().firstOrNull()?.let { Profile.from(it) }
        _s.update { it.copy(search = p, searchMsg = if (p == null) "Пользователь $pid не найден" else "") }
    }

    fun clearSearch() = _s.update { it.copy(search = null, searchMsg = "") }

    /** PARTNER — только для #000001, BRO — только для #000002, остальным SQUAD или FRIEND. */
    fun orbitKindFor(target: Profile, choice: String): String = when (target.publicId) {
        "#000001" -> "PARTNER"
        "#000002" -> "BRO"
        else -> if (choice == "SQUAD") "SQUAD" else "FRIEND"
    }

    fun sendOrbitRequest(target: Profile, choice: String) = act {
        val me = Supa.userId()
        if (target.userId == me) {
            toast("Это ты сам")
            return@act
        }
        if (_s.value.orbits.any { it.peer(me) == target.userId }) {
            toast("Орбита с ${target.publicId} уже есть или заявка отправлена")
            return@act
        }
        val kind = orbitKindFor(target, choice)
        Supa.insert(
            Schema.ORBITS,
            JSONObject()
                .put("user_a", me)
                .put("user_b", target.userId)
                .put("orbit_type", kind)
                .put("status", Schema.ST_PENDING)
        )
        refreshOrbits(false)
        toast("Заявка в орбиту ($kind) отправлена")
    }

    fun acceptOrbit(o: Orbit) = act {
        patchOne(Schema.ORBITS, listOf("id" to "eq.${o.id}"), JSONObject().put("status", Schema.ST_ACTIVE))
        refreshOrbits(false)
        toast("Орбита принята")
    }

    fun removeOrbit(o: Orbit) = act {
        Supa.delete(Schema.ORBITS, "id" to "eq.${o.id}")
        _s.update { s -> s.copy(orbits = s.orbits.filter { it.id != o.id }) }
        toast(
            when {
                o.accepted -> "Ты вышел из орбиты"
                o.userA == Supa.userId() -> "Заявка отменена"
                else -> "Заявка отклонена"
            }
        )
    }

    fun pulse(o: Orbit) = act {
        patchOne(
            Schema.ORBITS,
            listOf("id" to "eq.${o.id}"),
            JSONObject().put("last_pulse_at", nowIso()).put("last_pulse_from", Supa.userId())
        )
        app?.let { OrbitFx.heartbeat(it) }
        refreshOrbits(false)
        toast("Пульс отправлен ♥")
    }

    fun whisper(o: Orbit, text: String, minutes: Int) = act {
        val t = text.trim()
        if (t.isEmpty()) {
            toast("Напиши текст шёпота")
            return@act
        }
        val exp = System.currentTimeMillis() + minutes * 60_000L
        patchOne(
            Schema.ORBITS,
            listOf("id" to "eq.${o.id}"),
            JSONObject()
                .put("whisper_text", t.take(280))
                .put("whisper_from", Supa.userId())
                .put("whisper_expires_at", Instant.ofEpochMilli(exp).toString())
        )
        refreshOrbits(false)
        toast("Шёпот отправлен на $minutes мин")
    }

    fun clearWhisper(o: Orbit) = act {
        patchOne(
            Schema.ORBITS,
            listOf("id" to "eq.${o.id}"),
            JSONObject()
                .put("whisper_text", JSONObject.NULL)
                .put("whisper_from", JSONObject.NULL)
                .put("whisper_expires_at", JSONObject.NULL)
        )
        refreshOrbits(false)
        toast("Шёпот убран")
    }

    private suspend fun pushTrack(o: Orbit, title: String, artist: String) {
        patchOne(
            Schema.ORBITS,
            listOf("id" to "eq.${o.id}"),
            JSONObject().put("sync_track_title", title).put("sync_track_artist", artist).put("sync_updated_at", nowIso())
        )
    }

    fun syncTrack(o: Orbit) = act {
        val t = MediaIslandController.shownTitle
        val a = MediaIslandController.shownArtist
        if (t.isBlank()) {
            toast("Сейчас ничего не играет")
            return@act
        }
        pushTrack(o, t, a)
        refreshOrbits(false)
        toast("Трек отправлен: $a — $t")
    }

    fun setShareTrack(on: Boolean) {
        Supa.setKv("share_track", if (on) "1" else "0")
        lastSharedTrack = ""
        _s.update { it.copy(shareTrack = on) }
    }

    // ===================== Экономика =====================

    private suspend fun loadCatalog() {
        val rows = Supa.get(Schema.CATALOG, "select" to "*", "limit" to "500").objects()
        val list = rows.map { ItemDef.from(it) }.sortedWith(compareBy({ it.slot }, { it.price }))
        _s.update { it.copy(catalog = list) }
    }

    private suspend fun loadInventory() {
        val me = Supa.userId()
        val rows = Supa.get(Schema.INVENTORY, "select" to "*", "user_id" to "eq.$me", "order" to "unlocked_at.desc", "limit" to "500").objects()
        val list = rows.map { InvItem.from(it) }
        _s.update { it.copy(inventory = list) }
    }

    private suspend fun loadListings() {
        val rows = Supa.get(Schema.MARKET, "select" to "*", "status" to "eq.ACTIVE", "order" to "price_crystals.asc", "limit" to "300").objects()
        val list = rows.map { Listing.from(it) }
        _s.update { it.copy(listings = list) }
    }

    private suspend fun loadMyRequests() {
        val me = Supa.userId()
        val rows = Supa.get(Schema.REQUESTS, "select" to "*", "user_id" to "eq.$me", "order" to "created_at.desc", "limit" to "100").objects()
        val list = rows.map { AccessReq.from(it) }
        _s.update { it.copy(myRequests = list) }
    }

    fun reloadEconomy() = act {
        loadMe()
        safe("catalog") { loadCatalog() }
        safe("inventory") { loadInventory() }
        safe("market") { loadListings() }
        safe("requests") { loadMyRequests() }
        toast(if (_s.value.loadErrors.isEmpty()) "Данные обновлены" else "Обновлено не полностью")
    }

    /** Ответ redeem_promo_code: {ok, type?, tier?, amount?}. */
    private fun rewardText(d: JSONObject?): String {
        if (d == null) return ""
        val amount = d.lng("amount")
        return when (d.str("type")) {
            "CRYSTALS" -> "+$amount ◈"
            "SUBSCRIPTION" -> d.str("tier") + " на $amount мин"
            else -> ""
        }
    }

    /** [onResult] (успех, текст награды или ошибки) вызывается на главном потоке ровно один раз. */
    fun redeem(code: String, onResult: ((Boolean, String) -> Unit)? = null) {
        if (_s.value.busy) {
            if (onResult != null) android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(false, "Подожди, идёт другая операция") }
            return
        }
        redeemNow(code, onResult)
    }

    private fun redeemNow(code: String, onResult: ((Boolean, String) -> Unit)?) = act {
        var reported = false
        fun report(ok: Boolean, text: String) {
            if (reported) return
            reported = true
            if (onResult != null) android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(ok, text) }
        }
        try {
            val c = code.trim()
            val problem = when {
                c.isEmpty() -> "Введи промокод"
                Supa.userId().isBlank() -> "Сначала войди в аккаунт"
                else -> ""
            }
            if (problem.isNotEmpty()) {
                toast(problem)
                report(false, problem)
                return@act
            }
            val r = Supa.rpc("redeem_promo_code", JSONObject().put("p_code", c))
            if (r.ok) {
                val reward = rewardText(r.data).ifBlank { r.message }
                toast("Код принят" + if (reward.isNotBlank()) ": $reward" else "")
                report(true, reward.ifBlank { "Код принят" })
                loadMe()
                safe("inventory") { loadInventory() }
            } else {
                toast(fail(r))
                report(false, r.message.ifBlank { "Код не принят" })
            }
        } finally {
            report(false, "Не удалось активировать код")
        }
    }

    fun submitRequest(kind: String, note: String) = act {
        if (kind !in Schema.REQUEST_TYPES) {
            toast("Неизвестный тип заявки")
            return@act
        }
        val text = note.trim().take(500)
        if (kind == "CUSTOM_TITLE" && text.isEmpty()) {
            toast("Напиши желаемый титул")
            return@act
        }
        Supa.insert(
            Schema.REQUESTS,
            JSONObject()
                .put("user_id", Supa.userId())
                .put("request_type", kind)
                .put("payload", if (text.isEmpty()) JSONObject.NULL else text)
                .put("status", Schema.ST_PENDING)
        )
        safe("requests") { loadMyRequests() }
        toast("Заявка $kind отправлена")
    }

    fun buy(item: ItemDef) = act {
        val before = _s.value.inventory.map { it.id }.toSet()
        val r = Supa.rpc("buy_store_item", JSONObject().put("p_item_code", item.code))
        if (r.ok) loadMe()
        safe("inventory") { loadInventory() }
        safe("catalog") { loadCatalog() }
        if (r.ok) {
            // номер Mint берём из ответа RPC, а если его там нет — из новой записи инвентаря
            var mint = r.data?.lng("mint_number") ?: 0L
            if (mint <= 0L) {
                mint = _s.value.inventory.firstOrNull { it.itemCode == item.code && it.id !in before }?.mintNumber ?: 0L
            }
            val supply = if (item.maxSupply > 0L) item.maxSupply else (r.data?.lng("max_supply") ?: 0L)
            val ml = mintLabel(mint, supply)
            toast("Куплено: ${item.title}" + if (ml.isNotBlank()) " — $ml" else "")
        } else {
            toast(fail(r))
        }
    }

    /** Прямой INSERT в market_listings и UPDATE user_inventory закрыты RLS: только RPC. */
    fun listOnMarket(inv: InvItem, price: Long) = act {
        if (price <= 0) {
            toast("Укажи цену больше нуля")
            return@act
        }
        val r = Supa.rpc(
            "create_market_listing",
            JSONObject().put("p_inventory_item_id", inv.id).put("p_price_crystals", price)
        )
        val ml = mintLabel(inv.mintNumber, _s.value.itemFor(inv.itemCode)?.maxSupply ?: 0L)
        toast(if (r.ok) "Лот выставлен: ${_s.value.invLabel(inv)}" + (if (ml.isNotBlank()) " ($ml)" else "") + " за $price ◈" else fail(r))
        safe("market") { loadListings() }
        safe("inventory") { loadInventory() }
    }

    fun buyListing(l: Listing) = act {
        val r = Supa.rpc("buy_market_listing", JSONObject().put("p_listing_id", l.id))
        if (r.ok) loadMe()
        safe("market") { loadListings() }
        safe("inventory") { loadInventory() }
        if (r.ok) {
            val fee = r.data?.lng("fee_burned") ?: 0L
            val d = _s.value.itemFor(l.itemCode)
            val ml = mintLabel(l.mintNumber, d?.maxSupply ?: 0L)
            toast("Куплено на рынке: ${d?.title ?: l.itemCode}" + (if (ml.isNotBlank()) " — $ml" else "") + " за ${l.price} ◈" + if (fee > 0L) ". Комиссия рынка: $fee ◈" else "")
        } else {
            toast(fail(r))
        }
    }

    fun cancelListing(l: Listing) = act {
        val r = Supa.rpc("cancel_market_listing", JSONObject().put("p_listing_id", l.id))
        toast(if (r.ok) "Лот снят с продажи" else fail(r))
        safe("market") { loadListings() }
        safe("inventory") { loadInventory() }
    }

    // ===================== Админ-панель (#000000) =====================
    // Клиент скрывает вкладку по public_id, но настоящая защита — проверка внутри RPC и RLS на сервере.

    private fun requireRoot(): Boolean {
        val ok = _s.value.me?.isRoot == true
        if (!ok) toast("Нет прав")
        return ok
    }

    private suspend fun fetchUsers(query: String): List<Profile> {
        val clean = query.replace(Regex("[,()*]"), "").trim()
        val args = mutableListOf("select" to "*", "limit" to "200")
        if (clean.isNotEmpty()) args.add("or" to "(public_id.ilike.*$clean*,username.ilike.*$clean*)")
        return Supa.get(Schema.PROFILES, *args.toTypedArray()).objects().map { Profile.from(it) }.sortedBy { it.publicId }
    }

    fun adminLoadUsers(query: String) = act {
        if (!requireRoot()) return@act
        lastUserQuery = query
        val list = fetchUsers(query)
        _s.update { it.copy(users = list, peers = it.peers + list.associateBy { p -> p.userId }) }
    }

    private suspend fun afterAdmin(targetId: String) {
        if (targetId == Supa.userId()) loadMe()
        val list = fetchUsers(lastUserQuery)
        _s.update { it.copy(users = list) }
    }

    fun adminAssign(target: Profile, newId: String, role: String) = act {
        if (!requireRoot()) return@act
        val id = normalizePublicId(newId)
        val n = id?.drop(1)?.toIntOrNull() ?: -1
        if (id == null || n !in 1..99) {
            toast("Элитный ID должен быть от #000001 до #000099")
            return@act
        }
        if (role !in Schema.ASSIGN_ROLES) {
            toast("Недопустимая роль")
            return@act
        }
        val r = Supa.rpc(
            "admin_assign_id",
            JSONObject().put("p_target_user_id", target.userId).put("p_new_public_id", id).put("p_new_role", role)
        )
        toast(if (r.ok) "${target.nickname.ifBlank { target.publicId }} → $id ($role)" else fail(r))
        if (r.ok) afterAdmin(target.userId)
    }

    fun adminDemote(target: Profile) = act {
        if (!requireRoot()) return@act
        val r = Supa.rpc("admin_demote_to_public", JSONObject().put("p_target_user_id", target.userId))
        toast(if (r.ok) "${target.publicId} сброшен в общий пул" else fail(r))
        if (r.ok) afterAdmin(target.userId)
    }

    fun adminGrant(target: Profile, tier: String, minutes: Long) = act {
        if (!requireRoot()) return@act
        if (minutes <= 0) {
            toast("Минуты должны быть больше нуля")
            return@act
        }
        val r = Supa.rpc(
            "admin_grant_subscription",
            JSONObject().put("p_target_user_id", target.userId).put("p_tier", tier).put("p_minutes", minutes)
        )
        toast(if (r.ok) "$tier выдан на $minutes мин" else fail(r))
        if (r.ok) afterAdmin(target.userId)
    }

    fun adminCreatePromo(code: String, rewardType: String, rewardTier: String?, amount: Long, maxUses: Long, validHours: Long) = act {
        if (!requireRoot()) return@act
        val c = code.trim()
        if (c.length < 3) {
            toast("Код слишком короткий")
            return@act
        }
        if (rewardType !in Schema.PROMO_TYPES) {
            toast("Тип награды: CRYSTALS или SUBSCRIPTION")
            return@act
        }
        if (rewardType == "SUBSCRIPTION" && rewardTier != "CORE" && rewardTier != "APEX") {
            toast("Для подписки выбери тариф CORE или APEX")
            return@act
        }
        if (amount <= 0 || maxUses <= 0 || validHours <= 0) {
            toast("Количество, активации и срок должны быть больше нуля")
            return@act
        }
        val r = Supa.rpc(
            "admin_create_promo",
            JSONObject()
                .put("p_code", c)
                .put("p_reward_type", rewardType)
                .put("p_reward_tier", if (rewardType == "SUBSCRIPTION") rewardTier else JSONObject.NULL)
                .put("p_amount", amount)
                .put("p_max_uses", maxUses)
                .put("p_valid_hours", validHours)
        )
        toast(if (r.ok) "Промокод $c создан" else fail(r))
    }

    private suspend fun fetchRequests(): List<AccessReq> =
        Supa.get(Schema.REQUESTS, "select" to "*", "order" to "created_at.desc", "limit" to "200").objects().map { AccessReq.from(it) }

    fun adminLoadRequests() = act {
        if (!requireRoot()) return@act
        val list = fetchRequests()
        loadPeers(list.map { it.userId })
        _s.update { it.copy(requests = list) }
    }

    /** Для TRIAL_CORE / TRIAL_APEX одобрение сразу выдаёт подписку на [trialMinutes] через admin_grant_subscription. */
    fun adminResolve(req: AccessReq, approve: Boolean, trialMinutes: Long) = act {
        if (!requireRoot()) return@act
        var granted = 0L
        if (approve && (req.kind == "TRIAL_CORE" || req.kind == "TRIAL_APEX")) {
            if (trialMinutes <= 0) {
                toast("Минуты триала должны быть больше нуля")
                return@act
            }
            val tier = if (req.kind == "TRIAL_CORE") "CORE" else "APEX"
            val g = Supa.rpc(
                "admin_grant_subscription",
                JSONObject().put("p_target_user_id", req.userId).put("p_tier", tier).put("p_minutes", trialMinutes)
            )
            if (!g.ok) {
                toast(fail(g))
                return@act
            }
            granted = trialMinutes
        }
        val body = JSONObject()
            .put("status", if (approve) Schema.ST_APPROVED else Schema.ST_REJECTED)
            .put("reviewed_at", nowIso())
        if (granted > 0) body.put("granted_minutes", granted)
        patchOne(Schema.REQUESTS, listOf("id" to "eq.${req.id}"), body)
        val list = fetchRequests()
        _s.update { it.copy(requests = list) }
        toast(if (approve) "Заявка одобрена" else "Заявка отклонена")
    }

    fun adminLoadTreasury() = act {
        if (!requireRoot()) return@act
        _s.update { it.copy(loadErrors = it.loadErrors - "treasury") }
        var staleSchema = false
        repeat(2) { attempt ->
            try {
                val rows = Supa.get(Schema.TREASURY, "select" to "*", "order" to "created_at.desc", "limit" to "200").objects()
                _s.update { it.copy(treasury = rows.map { r -> TreasuryRow.from(r) }, treasuryLoaded = true) }
                return@act
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                staleSchema = e is SupaException && isMissingSchemaError(e.code, e.message)
                if (attempt == 0) delay(1500L)
            }
        }
        _s.update { it.copy(loadErrors = it.loadErrors + ("treasury" to if (staleSchema)
            "Supabase не видит public.treasury_ledger. В SQL Editor выполните: NOTIFY pgrst, 'reload schema'; (reload schema cache) и нажмите «Обновить»."
        else "Не удалось загрузить казну. Нажмите «Обновить».")) }
    }
}
