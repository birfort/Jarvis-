package com.jarvis.app.v101

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.jarvis.app.player.JarvisAudioPlayer
import java.nio.ByteBuffer
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.Realtime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

// ============================================================================
// JARVIS v10.1.0 — ALL-IN-ONE KOTLIN MODULE (com.jarvis.app)
// Включает:
// 1. Supabase CloudBridge + JarvisCloudManager (профили, чужие профили, подписки,
//    магазин, аукцион, инвентарь, промокоды, орбиты, Фейм XP)
// 2. JarvisAuthGate (регистрация и вход по Email без задержек)
// 3. AudioFxEngine + JarvisBuiltInPlayer (Media3 ExoPlayer, 6-полосный эквалайзер,
//    Slowed / Default / Sped Up / Своя, 8D / 16D, Реверб)
// 4. Полноэкранный плеер в стиле Dotify, плавный текст караоке, шторка очереди/истории
// 5. Карточки предметов с предпросмотром, Профиль с настройками и «О приложении»
// ============================================================================

object JarvisAppMeta {
    const val VERSION_NAME = "10.6.0"
    const val VERSION_CODE = 11
    const val GITHUB_REPO = "birfort/Jarvis-"

    const val SUPABASE_URL = "https://ufyzbxjfkiseqzjhqzxd.supabase.co"
    const val SUPABASE_ANON_KEY = "sb_publishable_-4gQDWhlAsmXN6B1UccNHA_CcLlc2u2"
}

private val BgDeep = Color(0xFF0C1410)
private val CardGlass = Color(0xFF14211B)
private val PillSurface = Color(0xFF1E3028)
private val Emerald = Color(0xFF2EE585)
private val EmeraldBright = Color(0xFF39D98A)
private val CyanBadge = Color(0xFF7BE8FF)

// ============================================================================
// 1. МОДЕЛИ ДАННЫХ SUPABASE
// ============================================================================

@Serializable
data class UserProfileDto(
    val id: String = "",
    val email: String? = null,
    @SerialName("public_id") val publicId: String = "#000000",
    val username: String? = null,
    val nickname: String = "User",
    val bio: String = "",
    @SerialName("avatar_url") val avatarUrl: String = "",
    val role: String = "USER",
    @SerialName("subscription_tier") val subscriptionTier: String = "FREE",
    @SerialName("is_subscribed") val isSubscribed: Boolean = false,
    val crystals: Int = 100,
    val diamonds: Int = 100,
    @SerialName("fame_level") val fameLevel: Int = 1,
    @SerialName("fame_xp") val fameXp: Int = 0,
    @SerialName("streak_days") val streakDays: Int = 1,
    @SerialName("tracks_played") val tracksPlayed: Int = 0,
    @SerialName("equipped_skin") val equippedSkin: String? = null,
    @SerialName("equipped_frame") val equippedFrame: String? = null,
    @SerialName("equipped_title") val equippedTitle: String? = null,
    @SerialName("equipped_emblem") val equippedEmblem: String? = null,
    @SerialName("equipped_effect") val equippedEffect: String? = null,
    @SerialName("current_track_title") val currentTrackTitle: String? = null,
    @SerialName("current_track_artist") val currentTrackArtist: String? = null,
    @SerialName("is_online") val isOnline: Boolean = true,
    @SerialName("is_public") val isPublic: Boolean = true,
    @SerialName("allow_orbit_requests") val allowOrbitRequests: Boolean = true,
    @SerialName("show_now_playing") val showNowPlaying: Boolean = true
)

@Serializable
data class CatalogItemDto(
    val id: String = "",
    val code: String = "",
    val title: String = "",
    val name: String = "",
    val description: String = "",
    val lore: String = "",
    val category: String = "title",
    val rarity: String = "rare",
    val price: Int = 50,
    @SerialName("price_crystals") val priceCrystals: Int = 50,
    @SerialName("duration_days") val durationDays: Int? = null
)

@Serializable
data class InventoryItemDto(
    val id: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("item_code") val itemCode: String = "",
    val title: String = "",
    val name: String = "",
    val description: String = "",
    val category: String = "title",
    val rarity: String = "rare",
    @SerialName("is_equipped") val isEquipped: Boolean = false,
    @SerialName("is_listed") val isListed: Boolean = false,
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class MarketListingDto(
    val id: String = "",
    @SerialName("seller_id") val sellerId: String = "",
    @SerialName("inventory_id") val inventoryId: String = "",
    @SerialName("item_code") val itemCode: String = "",
    val title: String = "",
    val name: String = "",
    val category: String = "title",
    val rarity: String = "rare",
    val price: Int = 50,
    @SerialName("price_crystals") val priceCrystals: Int = 50,
    val status: String = "active"
)

@Serializable
data class FameQuestDto(
    val id: String = "",
    @SerialName("artist_name") val artistName: String = "Кишлак",
    @SerialName("target_tracks") val targetTracks: Int = 30,
    @SerialName("current_tracks") val currentTracks: Int = 0,
    @SerialName("reward_title") val rewardTitle: String = "Титул «11:11»",
    @SerialName("is_completed") val isCompleted: Boolean = false
)

@Serializable
data class FameRewardDto(
    val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val category: String = "title",
    @SerialName("artist_name") val artistName: String = ""
)

@Serializable
data class ListeningHistoryDto(
    val id: String = "",
    @SerialName("track_title") val trackTitle: String = "",
    @SerialName("artist_name") val artistName: String = "",
    @SerialName("duration_sec") val durationSec: Int = 180,
    @SerialName("xp_earned") val xpEarned: Int = 15,
    @SerialName("played_at") val playedAt: String = ""
)

@Serializable
data class OrbitDto(
    val id: String = "",
    @SerialName("user_a") val userA: String = "",
    @SerialName("user_b") val userB: String = "",
    val status: String = "active",
    val compatibility: Int = 88
)

@Serializable
data class AccessRequestDto(
    val id: String = "",
    @SerialName("from_user_id") val fromUserId: String = "",
    @SerialName("to_user_id") val toUserId: String = "",
    val message: String = "",
    val status: String = "pending"
)

// ============================================================================
// 2. CLOUD BRIDGE & JARVIS CLOUD MANAGER (SUPABASE)
// ============================================================================

object CloudBridge {
    /**
     * Интеграция v10.1.0: используем ТОТ ЖЕ SupabaseClient, что и старый слой
     * (com.jarvis.app.cloud.CloudBridge.manager().client). Один клиент = одна сессия,
     * без двойного refresh-токена и рассинхрона Supa.external.
     */
    val client: SupabaseClient by lazy {
        com.jarvis.app.cloud.CloudBridge.manager().client
    }

    /** Автономный клиент (только если нужен модуль без старого слоя). В приложении не используется. */
    @Suppress("unused")
    fun createStandaloneClient(): SupabaseClient = createSupabaseClient(
        supabaseUrl = JarvisAppMeta.SUPABASE_URL,
        supabaseKey = JarvisAppMeta.SUPABASE_ANON_KEY
    ) {
        install(Auth)
        install(Postgrest)
        install(Realtime)
    }
}

class JarvisCloudManager {
    private val db = CloudBridge.client

    private val _currentUser = MutableStateFlow<UserProfileDto?>(null)
    val currentUser: StateFlow<UserProfileDto?> = _currentUser.asStateFlow()

    private val _catalog = MutableStateFlow<List<CatalogItemDto>>(emptyList())
    val catalog: StateFlow<List<CatalogItemDto>> = _catalog.asStateFlow()

    private val _inventory = MutableStateFlow<List<InventoryItemDto>>(emptyList())
    val inventory: StateFlow<List<InventoryItemDto>> = _inventory.asStateFlow()

    private val _market = MutableStateFlow<List<MarketListingDto>>(emptyList())
    val market: StateFlow<List<MarketListingDto>> = _market.asStateFlow()

    private val _activeQuest = MutableStateFlow<FameQuestDto?>(null)
    val activeQuest: StateFlow<FameQuestDto?> = _activeQuest.asStateFlow()

    private val _fameRewards = MutableStateFlow<List<FameRewardDto>>(emptyList())
    val fameRewards: StateFlow<List<FameRewardDto>> = _fameRewards.asStateFlow()

    private val _history = MutableStateFlow<List<ListeningHistoryDto>>(emptyList())
    val history: StateFlow<List<ListeningHistoryDto>> = _history.asStateFlow()

    private val _orbits = MutableStateFlow<List<OrbitDto>>(emptyList())
    val orbits: StateFlow<List<OrbitDto>> = _orbits.asStateFlow()

    private val _incomingRequests = MutableStateFlow<List<AccessRequestDto>>(emptyList())
    val incomingRequests: StateFlow<List<AccessRequestDto>> = _incomingRequests.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun currentUserId(): String? = db.auth.currentUserOrNull()?.id

    suspend fun signUpWithEmail(email: String, password: String, nickname: String): Result<Unit> = runCatching {
        db.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
            val nick = nickname.trim().ifEmpty { email.substringBefore("@") }
            data = buildJsonObject {
                put("nickname", nick)
                put("username", nick)
            }
        }
        refreshAll()
    }

    suspend fun signInWithEmail(email: String, password: String): Result<Unit> = runCatching {
        db.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
        refreshAll()
    }

    suspend fun signOut() {
        runCatching { db.auth.signOut() }
        clearLocalState()
    }

    /** Сбрасывает все локальные снимки данных (при выходе / смене аккаунта). */
    fun clearLocalState() {
        _currentUser.value = null
        _catalog.value = emptyList()
        _inventory.value = emptyList()
        _market.value = emptyList()
        _activeQuest.value = null
        _fameRewards.value = emptyList()
        _history.value = emptyList()
        _orbits.value = emptyList()
        _incomingRequests.value = emptyList()
        _statusMessage.value = null
    }

    private val refreshMutex = Mutex()

    /**
     * Начальная загрузка после авторизации. Идемпотентна: если профиль этого пользователя
     * уже подгружен (например, внутри signInWithEmail), повторный запрос не делается.
     */
    suspend fun ensureLoaded(userId: String) {
        refreshMutex.withLock {
            if (_currentUser.value?.id != userId) refreshAllLocked()
        }
    }

    suspend fun refreshAll() = refreshMutex.withLock { refreshAllLocked() }

    private suspend fun refreshAllLocked() {
        val uid = currentUserId() ?: return
        runCatching {
            val profile = db.from("profiles")
                .select { filter { eq("id", uid) } }
                .decodeSingleOrNull<UserProfileDto>()
            _currentUser.value = profile
        }.onFailure { _statusMessage.value = "Профиль: ${it.message}" }

        runCatching {
            _catalog.value = db.from("item_catalog")
                .select { filter { eq("is_available", true) } }
                .decodeList<CatalogItemDto>()
        }

        runCatching {
            _inventory.value = db.from("user_inventory")
                .select { filter { eq("user_id", uid) } }
                .decodeList<InventoryItemDto>()
        }

        runCatching {
            _market.value = db.from("market_listings")
                .select { filter { eq("status", "active") } }
                .decodeList<MarketListingDto>()
        }

        runCatching {
            _activeQuest.value = db.from("fame_quests")
                .select { filter { eq("user_id", uid); eq("is_completed", false) } }
                .decodeList<FameQuestDto>()
                .firstOrNull()
        }

        runCatching {
            _fameRewards.value = db.from("fame_rewards")
                .select { filter { eq("user_id", uid) } }
                .decodeList<FameRewardDto>()
        }

        runCatching {
            _history.value = db.from("listening_history")
                .select { filter { eq("user_id", uid) } }
                .decodeList<ListeningHistoryDto>()
                .reversed()
        }

        runCatching {
            _orbits.value = db.from("orbits")
                .select()
                .decodeList<OrbitDto>()
                .filter { it.userA == uid || it.userB == uid }
        }

        runCatching {
            _incomingRequests.value = db.from("access_requests")
                .select { filter { eq("to_user_id", uid); eq("status", "pending") } }
                .decodeList<AccessRequestDto>()
        }
    }

    suspend fun updateProfile(
        nickname: String,
        bio: String,
        isPublic: Boolean,
        allowOrbitRequests: Boolean,
        showNowPlaying: Boolean
    ): Result<Unit> = runCatching {
        val uid = currentUserId() ?: error("Не авторизован")
        db.from("profiles").update({
            set("nickname", nickname.trim())
            set("bio", bio.trim())
            set("is_public", isPublic)
            set("allow_orbit_requests", allowOrbitRequests)
            set("show_now_playing", showNowPlaying)
        }) {
            filter { eq("id", uid) }
        }
        refreshAll()
    }

    suspend fun searchPublicProfiles(query: String): List<UserProfileDto> = runCatching {
        val clean = query.trim()
        val all = db.from("profiles").select().decodeList<UserProfileDto>()
        if (clean.isEmpty()) {
            all.filter { it.isPublic }.take(25)
        } else {
            all.filter {
                it.isPublic && (
                    it.nickname.contains(clean, ignoreCase = true) ||
                    it.publicId.contains(clean, ignoreCase = true) ||
                    (it.username?.contains(clean, ignoreCase = true) == true)
                )
            }
        }
    }.getOrDefault(emptyList())

    suspend fun recordTrackPlay(title: String, artist: String, durationSec: Int = 180) {
        if (currentUserId() == null) return
        runCatching {
            db.postgrest.rpc(
                function = "record_track_play",
                parameters = buildJsonObject {
                    put("p_track_title", title)
                    put("p_artist_name", artist)
                    put("p_duration_sec", durationSec)
                }
            )
            refreshAll()
        }
    }

    suspend fun buyCatalogItem(itemId: String) {
        runCatching {
            db.postgrest.rpc(
                function = "buy_catalog_item",
                parameters = buildJsonObject { put("p_item_id", itemId) }
            )
            refreshAll()
        }.onFailure { _statusMessage.value = it.message }
    }

    suspend fun equipInventoryItem(inventoryId: String) {
        runCatching {
            db.postgrest.rpc(
                function = "equip_inventory_item",
                parameters = buildJsonObject { put("p_inventory_id", inventoryId) }
            )
            refreshAll()
        }
    }

    suspend fun listItemOnMarket(inventoryId: String, price: Int) {
        runCatching {
            db.postgrest.rpc(
                function = "list_item_on_market",
                parameters = buildJsonObject {
                    put("p_inventory_id", inventoryId)
                    put("p_price", price)
                }
            )
            refreshAll()
        }
    }

    suspend fun buyMarketListing(listingId: String) {
        runCatching {
            db.postgrest.rpc(
                function = "buy_market_listing",
                parameters = buildJsonObject { put("p_listing_id", listingId) }
            )
            refreshAll()
        }
    }

    suspend fun redeemPromoCode(code: String) {
        runCatching {
            db.postgrest.rpc(
                function = "redeem_promo_code",
                parameters = buildJsonObject { put("p_code", code.trim()) }
            )
            refreshAll()
        }.onFailure { _statusMessage.value = it.message }
    }

    suspend fun sendOrbitRequest(targetUserId: String, message: String = "Привет! Давай на одну орбиту") {
        runCatching {
            db.postgrest.rpc(
                function = "send_orbit_request",
                parameters = buildJsonObject {
                    put("p_target_user_id", targetUserId)
                    put("p_message", message)
                }
            )
            refreshAll()
        }
    }

    suspend fun respondOrbitRequest(requestId: String, accept: Boolean) {
        runCatching {
            db.postgrest.rpc(
                function = "respond_orbit_request",
                parameters = buildJsonObject {
                    put("p_request_id", requestId)
                    put("p_accept", accept)
                }
            )
            refreshAll()
        }
    }
}

// ============================================================================
// 3. ВСТРОЕННЫЙ АУДИОДВИЖОК (EXOPLAYER + 6-BAND EQ + 8D/16D + SLOWED/SPED UP)
// ============================================================================

enum class SpeedMode(val label: String, val speed: Float, val pitch: Float) {
    SLOWED("Slowed", 0.85f, 0.87f),
    DEFAULT("Default", 1.00f, 1.00f),
    SPED_UP("Sped Up", 1.20f, 1.17f),
    CUSTOM("Своя", 1.00f, 1.00f)
}

enum class SpaceMode(val label: String) {
    NORMAL("Обычный"),
    MODE_8D("8D"),
    MODE_16D("16D")
}

data class AudioFxState(
    val speedMode: SpeedMode = SpeedMode.DEFAULT,
    val customSpeed: Float = 1.0f,
    val eqPreset: String = "Нейтральный",
    val bands: List<Float> = listOf(0f, 0f, 0f, 0f, 0f, 0f),
    val spaceMode: SpaceMode = SpaceMode.NORMAL,
    val reverbPercent: Float = 0.0f,
    /** Бас-буст 0..1. */
    val bassPercent: Float = 0.0f,
    /** Частота вращения 8D/16D в Гц; 0 — по режиму (8D 0.16 Гц, 16D 0.38 Гц). */
    val spinHz: Float = 0.0f,
    /** Точный тон из шторки звука (SoundSettings.pitch); null — тон считается по режиму скорости. */
    val pitchOverride: Float? = null
) {
    /** Скорость, которую реально получает ExoPlayer. */
    val effectiveSpeed: Float
        get() = if (speedMode == SpeedMode.CUSTOM) customSpeed else speedMode.speed

    /** Тон: из шторки звука как есть; у пресетов фиксированный, у «Своей» скорости — «ленточный» (тон следует за скоростью). */
    val effectivePitch: Float
        get() = pitchOverride ?: if (speedMode == SpeedMode.CUSTOM) {
            com.jarvis.app.ui.dotify.SoundSettings.pitchFor(customSpeed)
        } else speedMode.pitch

    /** Отличается ли хоть что-то от значений по умолчанию (для подсветки иконки звука). */
    val isActive: Boolean
        get() = kotlin.math.abs(effectiveSpeed - 1.0f) > 0.001f ||
            spaceMode != SpaceMode.NORMAL ||
            reverbPercent > 0.01f ||
            bassPercent > 0.01f ||
            bands.any { kotlin.math.abs(it) > 0.001f }
}

/**
 * Постоянный по мощности (constant-power) стерео-панорамер + встроенный ревербератор для Media3.
 *
 * Угол панорамы angle ∈ [0, π/2] плавно ходит по LFO: angle = π/4 · (1 + depth · sin φ).
 * leftGain = √2·cos(angle), rightGain = √2·sin(angle); так как cos² + sin² = 1, суммарная мощность
 * не меняется при вращении звука между ушами, а в центре (angle = π/4) усиление ровно 1.
 * Коэффициенты gainL/gainR сглаживаются ПО-СЭМПЛОВО (one-pole), поэтому нет ступенек и щелчков;
 * стерео-база (side) не ужимается, а лёгкая компенсация громкости (×1.12 при полной глубине)
 * делает 8D/16D не тише обычного режима. Частоты LFO: 8D — 0.16 Гц, 16D — 0.38 Гц
 * (с поправкой на скорость воспроизведения, потому что процессор стоит до Sonic).
 *
 * Реверб — стерео-Freeverb/Schroeder: на каждый канал 4 параллельных comb-фильтра и 2 allpass подряд.
 * Силой управляет setReverbMix(0..1); хвост очищается в onFlush()/onReset().
 */
@androidx.annotation.OptIn(UnstableApi::class)
class StereoPanAudioProcessor : BaseAudioProcessor() {

    @Volatile private var targetMode: Int = 0
    @Volatile private var speedFactor: Float = 1f
    @Volatile private var reverbMix: Float = 0f
    @Volatile private var rotationHz: Float = 0f

    private var sampleRate = 44100
    private var inChannels = 2
    private var pcmEncoding = C.ENCODING_PCM_16BIT
    private var phase = 0.0
    private var depth = 0f
    private var gainL = 1f
    private var gainR = 1f

    // реверб
    private var combsL: Array<CombFilter> = emptyArray()
    private var combsR: Array<CombFilter> = emptyArray()
    private var allpassL: Array<AllpassFilter> = emptyArray()
    private var allpassR: Array<AllpassFilter> = emptyArray()
    private var mixSmooth = 0f
    private var reverbDirty = false

    /** 0 — выключено, 1 — 8D, 2 — 16D. */
    fun setMode(mode: Int) {
        targetMode = mode.coerceIn(0, 2)
    }

    /** Скорость воспроизведения: LFO идёт по времени источника, поэтому подгоняем частоту. */
    fun setPlaybackSpeed(speed: Float) {
        speedFactor = speed.coerceIn(0.25f, 4f)
    }

    /** Доля реверба 0..1 (0 — выключен). */
    fun setReverbMix(mix: Float) {
        reverbMix = mix.coerceIn(0f, 1f)
    }

    /** Частота вращения звука в Гц (0.05..2). 0 — брать по режиму: 8D 0.16 Гц, 16D 0.38 Гц. */
    fun setRotationHz(hz: Float) {
        rotationHz = if (hz <= 0f) 0f else hz.coerceIn(0.05f, 2f)
    }

    /** true, если процессор настроен на текущий формат и реально обрабатывает звук (не пропускает его мимо). */
    fun isProcessing(): Boolean = isActive()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if ((enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) ||
            inputAudioFormat.channelCount !in 1..2
        ) {
            // неподдерживаемый формат: процессор неактивен, звук идёт без обработки
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        inChannels = inputAudioFormat.channelCount
        pcmEncoding = enc
        buildReverb()
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, enc)
    }

    /** Длины линий задержки Freeverb (для 44.1 кГц) пересчитываются под текущую частоту дискретизации. */
    private fun buildReverb() {
        val k = sampleRate / 44100.0
        fun len(base: Int, spread: Int) = ((base + spread) * k).toInt().coerceAtLeast(8)
        combsL = Array(COMB_TUNING.size) { CombFilter(len(COMB_TUNING[it], 0)) }
        combsR = Array(COMB_TUNING.size) { CombFilter(len(COMB_TUNING[it], STEREO_SPREAD)) }
        allpassL = Array(ALLPASS_TUNING.size) { AllpassFilter(len(ALLPASS_TUNING[it], 0)) }
        allpassR = Array(ALLPASS_TUNING.size) { AllpassFilter(len(ALLPASS_TUNING[it], STEREO_SPREAD)) }
        reverbDirty = false
    }

    private fun clearReverb() {
        for (c in combsL) c.clear()
        for (c in combsR) c.clear()
        for (a in allpassL) a.clear()
        for (a in allpassR) a.clear()
        mixSmooth = 0f
        reverbDirty = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val isFloat = pcmEncoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val frames = inputBuffer.remaining() / (bytesPerSample * inChannels)
        if (frames <= 0) return
        val out = replaceOutputBuffer(frames * bytesPerSample * 2)

        val mode = targetMode
        val freq = if (rotationHz > 0f) rotationHz.toDouble() else if (mode == 2) 0.38 else 0.16
        // Процессор стоит ДО Sonic, а Sonic ускоряет/замедляет поток: за секунду реального времени он потребляет
        // speed секунд источника. Чтобы вращение шло с заданной частотой в реальном времени, фазу на отсчёт источника
        // нужно делить на скорость (раньше умножали: при 1.2x вращение было 1.44x, при 0.85x — 0.72x).
        val phaseInc = 2.0 * PI * freq / (sampleRate * speedFactor.toDouble())
        val depthTarget = if (mode == 0) 0f else 1f
        val depthStep = 1f / (sampleRate * 0.25f)
        val mixTarget = reverbMix

        for (i in 0 until frames) {
            val l: Float
            val r: Float
            if (isFloat) {
                l = inputBuffer.getFloat()
                r = if (inChannels == 2) inputBuffer.getFloat() else l
            } else {
                l = inputBuffer.getShort() / 32768f
                r = if (inChannels == 2) inputBuffer.getShort() / 32768f else l
            }

            if (depth < depthTarget) depth = minOf(depthTarget, depth + depthStep)
            else if (depth > depthTarget) depth = maxOf(depthTarget, depth - depthStep)

            var oL = l
            var oR = r
            val panActive = depth > 0f ||
                kotlin.math.abs(gainL - 1f) > 1e-4f || kotlin.math.abs(gainR - 1f) > 1e-4f
            if (panActive) {
                phase += phaseInc
                if (phase > 2.0 * PI) phase -= 2.0 * PI
                val angle = (PI / 4.0) * (1.0 + depth * sin(phase))
                val targetGainL = (SQRT2 * cos(angle)).toFloat()
                val targetGainR = (SQRT2 * sin(angle)).toFloat()
                // по-сэмплово сглаживаем коэффициенты — без ступенчатых переключений
                gainL += (targetGainL - gainL) * GAIN_SMOOTH
                gainR += (targetGainR - gainR) * GAIN_SMOOTH
                val mid = (l + r) * 0.5f
                val side = (l - r) * 0.5f
                // лёгкая компенсация громкости 8D/16D (×1.12 при полной глубине), плавно по depth
                val comp = 1f + 0.12f * depth
                oL = (mid * gainL + side) * comp
                oR = (mid * gainR - side) * comp
            } else {
                gainL = 1f
                gainR = 1f
            }

            // ── реверб ──
            mixSmooth += (mixTarget - mixSmooth) * MIX_SMOOTH
            if (mixTarget <= 0f && mixSmooth < 1e-4f) {
                if (reverbDirty) clearReverb()
            } else {
                reverbDirty = true
                val inL = oL * REVERB_INPUT_GAIN
                val inR = oR * REVERB_INPUT_GAIN
                var wetL = 0f
                var wetR = 0f
                for (c in combsL) wetL += c.process(inL)
                for (c in combsR) wetR += c.process(inR)
                for (a in allpassL) wetL = a.process(wetL)
                for (a in allpassR) wetR = a.process(wetR)
                val wet = mixSmooth * 0.42f
                val dry = 1f - mixSmooth * 0.18f
                oL = oL * dry + wetL * wet
                oR = oR * dry + wetR * wet
            }

            if (isFloat) {
                out.putFloat(oL.coerceIn(-1f, 1f))
                out.putFloat(oR.coerceIn(-1f, 1f))
            } else {
                out.putShort((oL.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                out.putShort((oR.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        out.flip()
    }

    override fun onFlush() {
        gainL = 1f
        gainR = 1f
        clearReverb()
    }

    override fun onReset() {
        phase = 0.0
        depth = 0f
        gainL = 1f
        gainR = 1f
        clearReverb()
    }

    /** Comb-фильтр с демпфированием (low-pass в петле обратной связи). */
    private class CombFilter(size: Int) {
        private val buf = FloatArray(size)
        private var idx = 0
        private var store = 0f

        fun process(input: Float): Float {
            val output = buf[idx]
            store = output * (1f - COMB_DAMP) + store * COMB_DAMP
            buf[idx] = input + store * COMB_FEEDBACK
            if (++idx >= buf.size) idx = 0
            return output
        }

        fun clear() {
            buf.fill(0f)
            idx = 0
            store = 0f
        }
    }

    /** Allpass-фильтр Schroeder: размывает отражения, не меняя АЧХ. */
    private class AllpassFilter(size: Int) {
        private val buf = FloatArray(size)
        private var idx = 0

        fun process(input: Float): Float {
            val bufOut = buf[idx]
            val output = -input + bufOut
            buf[idx] = input + bufOut * ALLPASS_FEEDBACK
            if (++idx >= buf.size) idx = 0
            return output
        }

        fun clear() {
            buf.fill(0f)
            idx = 0
        }
    }

    private companion object {
        val SQRT2 = Math.sqrt(2.0)
        const val GAIN_SMOOTH = 0.002f
        const val MIX_SMOOTH = 0.0005f
        const val REVERB_INPUT_GAIN = 0.12f
        const val COMB_FEEDBACK = 0.84f
        const val COMB_DAMP = 0.2f
        const val ALLPASS_FEEDBACK = 0.5f
        const val STEREO_SPREAD = 23
        val COMB_TUNING = intArrayOf(1116, 1188, 1277, 1356)
        val ALLPASS_TUNING = intArrayOf(556, 441)
    }
}

/** DefaultRenderersFactory с подключённым StereoPanAudioProcessor в аудио-цепочку DefaultAudioSink. */
@androidx.annotation.OptIn(UnstableApi::class)
class JarvisRenderersFactory(
    context: Context,
    private val pan: StereoPanAudioProcessor
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink? = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf<AudioProcessor>(pan))
        .build()
}

/**
 * Движок эффектов встроенного плеера.
 *
 * Привязывается к живой аудиосессии ExoPlayer: одна подписка на Player.Listener.onAudioSessionIdChanged,
 * при каждой смене сессии (и при audioSessionId != C.AUDIO_SESSION_ID_UNSET) Equalizer, BassBoost, PresetReverb,
 * Virtualizer и LoudnessEnhancer пересоздаются на новой сессии и получают текущие настройки заново.
 * Каждый эффект создаётся и настраивается в своём try/catch: устройство без BassBoost или PresetReverb не ломает остальные.
 *
 * Что за что отвечает:
 *  - скорость и тон: PlaybackParameters(speed, pitch);
 *  - 8D/16D: StereoPanAudioProcessor в цепочке DefaultAudioSink (вращение L/R по синусоиде);
 *  - реверб: Freeverb в том же процессоре; системный PresetReverb включается только как запасной вариант,
 *    когда процессор не может обработать формат (например, многоканальный звук);
 *  - эквалайзер: 6 полос интерфейса раскладываются по реальным полосам устройства по частоте;
 *  - бас: BassBoost, а если его нет — подъём нижних полос эквалайзера.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class AudioFxEngine(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_audio_fx_v10", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadSavedState())
    val state: StateFlow<AudioFxState> = _state.asStateFlow()

    private var player: ExoPlayer? = null
    private var pan: StereoPanAudioProcessor? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var presetReverb: PresetReverb? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var boundSessionId = C.AUDIO_SESSION_ID_UNSET
    private var playerListener: Player.Listener? = null
    private var lastExternal: com.jarvis.app.ui.dotify.SoundSettings? = null

    /** Подключает процессор панорамы (он же стоит в DefaultRenderersFactory плеера). */
    fun bindPanProcessor(processor: StereoPanAudioProcessor) {
        pan = processor
        val s = _state.value
        processor.setMode(modeIndex(s.spaceMode))
        processor.setPlaybackSpeed(s.effectiveSpeed)
        processor.setReverbMix(s.reverbPercent)
        processor.setRotationHz(s.spinHz)
    }

    /**
     * Подписывается на аудиосессию плеера. Безопасно вызывать повторно: старая подписка снимается,
     * эффекты не дублируются.
     */
    fun attachToPlayer(exoPlayer: ExoPlayer) {
        detachListener()
        player = exoPlayer
        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (player === exoPlayer) bindSession(audioSessionId)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                applySpeed(_state.value, force = true)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) {
                    applySpeed(_state.value, force = true)
                    // к этому моменту аудиосинк уже настроен: становится известно, работает ли DSP-процессор
                    applyReverb(_state.value)
                }
            }
        }
        playerListener = listener
        exoPlayer.addListener(listener)
        // сессия ExoPlayer известна сразу после создания; если ещё нет, её принесёт onAudioSessionIdChanged
        bindSession(exoPlayer.audioSessionId)
        applyAll(_state.value)
    }

    private fun detachListener() {
        val p = player
        val l = playerListener
        if (p != null && l != null) runCatching { p.removeListener(l) }
        playerListener = null
    }

    /** Привязывает эффекты строго к живой аудиосессии. UNSET — сессии нет: эффекты освобождаются. */
    private fun bindSession(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) {
            releaseEffects()
            boundSessionId = C.AUDIO_SESSION_ID_UNSET
            return
        }
        if (sessionId == boundSessionId && equalizer != null) return
        releaseEffects()
        boundSessionId = sessionId
        // системные эффекты этой сессии ведёт только этот движок: внешний движок свою цепочку для неё пропускает
        com.jarvis.app.ui.dotify.AudioFxEngine.ignoredSessionId = sessionId
        equalizer = try { Equalizer(0, sessionId) } catch (_: Exception) { null }
        bassBoost = try { BassBoost(0, sessionId) } catch (_: Exception) { null }
        presetReverb = try { PresetReverb(0, sessionId) } catch (_: Exception) { null }
        virtualizer = try { Virtualizer(0, sessionId) } catch (_: Exception) { null }
        loudness = try { LoudnessEnhancer(sessionId) } catch (_: Exception) { null }
        applyEffects(_state.value)
        // пересобираем цепочки внешнего движка: сессия встроенного плеера из них исключается
        com.jarvis.app.ui.dotify.AudioFxEngine.apply(com.jarvis.app.ui.dotify.AudioFxEngine.settings())
    }

    // ── интеграция с шторкой звука Dotify (SoundSettings) ──

    /**
     * Применяет параметры из общей шторки звука (скорость, тон, 6-полосный EQ, бас, 8D/16D, скорость вращения, реверб)
     * к встроенному плееру. Вызывается из JarvisAudioPlayer при каждом изменении SoundSettings.
     */
    fun applyExternalSettings(s: com.jarvis.app.ui.dotify.SoundSettings) {
        if (lastExternal == s) return
        lastExternal = s
        val speedMode = when {
            kotlin.math.abs(s.speed - 1.0f) <= 0.001f -> SpeedMode.DEFAULT
            kotlin.math.abs(s.speed - SpeedMode.SLOWED.speed) <= 0.001f -> SpeedMode.SLOWED
            kotlin.math.abs(s.speed - SpeedMode.SPED_UP.speed) <= 0.001f -> SpeedMode.SPED_UP
            else -> SpeedMode.CUSTOM
        }
        val bands = s.eq.map { (it / 12f).coerceIn(-1f, 1f) }
        val space = when (s.space) {
            1 -> SpaceMode.MODE_8D
            2 -> SpaceMode.MODE_16D
            else -> SpaceMode.NORMAL
        }
        _state.update {
            it.copy(
                speedMode = speedMode,
                customSpeed = s.speed,
                eqPreset = if (bands.all { b -> b == 0f }) "Нейтральный" else "Свой",
                bands = bands,
                spaceMode = space,
                reverbPercent = (s.reverb / 100f).coerceIn(0f, 1f),
                bassPercent = (s.bass / 100f).coerceIn(0f, 1f),
                spinHz = s.spin,
                pitchOverride = s.pitch
            )
        }
        applyAll(_state.value)
    }

    private fun pushToShared() {
        val st = _state.value
        val ss = com.jarvis.app.ui.dotify.SoundSettings(
            speed = st.effectiveSpeed,
            pitch = st.effectivePitch,
            eq = st.bands.map { (it * 12f).roundToInt().coerceIn(-12, 12) },
            space = modeIndex(st.spaceMode),
            reverb = (st.reverbPercent * 100f).roundToInt().coerceIn(0, 100),
            bass = (st.bassPercent * 100f).roundToInt().coerceIn(0, 100),
            spin = st.spinHz
        )
        lastExternal = ss
        com.jarvis.app.ui.dotify.AudioFxEngine.apply(ss)
    }

    private fun modeIndex(m: SpaceMode) = when (m) {
        SpaceMode.NORMAL -> 0
        SpaceMode.MODE_8D -> 1
        SpaceMode.MODE_16D -> 2
    }

    // ── публичные сеттеры (используются UI) ──

    fun setSpeedMode(mode: SpeedMode, customValue: Float = _state.value.customSpeed) {
        _state.update { it.copy(speedMode = mode, customSpeed = customValue, pitchOverride = null) }
        applySpeed(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun setEqPreset(presetName: String) {
        val values = when (presetName) {
            "Басы" -> listOf(0.75f, 0.55f, 0.15f, -0.05f, 0.0f, 0.10f)
            "Высокие" -> listOf(-0.10f, 0.0f, 0.10f, 0.30f, 0.60f, 0.80f)
            else -> listOf(0f, 0f, 0f, 0f, 0f, 0f)
        }
        _state.update { it.copy(eqPreset = presetName, bands = values) }
        applyEqualizerBands(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun setBandLevel(index: Int, normalizedValue: Float) {
        val clamped = normalizedValue.coerceIn(-1f, 1f)
        val updated = _state.value.bands.toMutableList().apply {
            if (index in indices) this[index] = clamped
        }
        _state.update { it.copy(eqPreset = "Свой", bands = updated) }
        applyEqualizerBands(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun setBass(percent: Float) {
        _state.update { it.copy(bassPercent = percent.coerceIn(0f, 1f)) }
        applyBass(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun setSpaceMode(mode: SpaceMode) {
        _state.update { it.copy(spaceMode = mode) }
        applySpace(_state.value)
        applyReverb(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    /** Частота вращения 8D/16D в Гц; 0 — по режиму. */
    fun setSpinHz(hz: Float) {
        _state.update { it.copy(spinHz = if (hz <= 0f) 0f else hz.coerceIn(0.05f, 2f)) }
        pan?.setRotationHz(_state.value.spinHz)
        pushToShared()
        saveCurrentPreset()
    }

    fun setReverb(percent: Float) {
        val clamped = percent.coerceIn(0f, 1f)
        _state.update { it.copy(reverbPercent = clamped) }
        applyReverb(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun saveCurrentPreset() {
        val s = _state.value
        prefs.edit()
            .putString("speed_mode", s.speedMode.name)
            .putFloat("custom_speed", s.customSpeed)
            .putString("eq_preset", s.eqPreset)
            .putString("bands", s.bands.joinToString(","))
            .putString("space_mode", s.spaceMode.name)
            .putFloat("reverb", s.reverbPercent)
            .putFloat("bass", s.bassPercent)
            .putFloat("spin_hz", s.spinHz)
            .apply()
    }

    // ── применение к ExoPlayer и системным эффектам ──

    private fun applyAll(s: AudioFxState) {
        applySpeed(s)
        applyEffects(s)
    }

    private fun applyEffects(s: AudioFxState) {
        applyEqualizerBands(s)
        applyBass(s)
        applySpace(s)
        applyReverb(s)
    }

    /**
     * Реальное применение скорости и тона: PlaybackParameters(speed, pitch). EQ/8D/16D скорость не трогают.
     * force = true (смена трека, переход в READY/BUFFERING) — параметры выставляются без проверки на «уже такие же».
     */
    private fun applySpeed(s: AudioFxState, force: Boolean = false) {
        val speed = s.effectiveSpeed.coerceIn(0.5f, 2.0f)
        val pitch = s.effectivePitch.coerceIn(0.5f, 2.0f)
        pan?.setPlaybackSpeed(speed)
        val p = player ?: return
        val cur = p.playbackParameters
        if (force || kotlin.math.abs(cur.speed - speed) > 0.0005f || kotlin.math.abs(cur.pitch - pitch) > 0.0005f) {
            p.playbackParameters = PlaybackParameters(speed, pitch)
        }
    }

    /**
     * 6 полос интерфейса (60, 150, 400, 1k, 2.4k, 15k Гц) → реальные полосы устройства (обычно 5 штук) по центральной
     * частоте с интерполяцией в логарифмической шкале. Раньше полосы сопоставлялись по номеру, и «бас» попадал не туда.
     */
    private fun applyEqualizerBands(s: AudioFxState) {
        val eq = equalizer ?: return
        try {
            val numBands = eq.numberOfBands.toInt()
            val minMb = eq.bandLevelRange[0].toInt()
            val maxMb = eq.bandLevelRange[1].toInt()
            // без системного BassBoost бас делаем подъёмом нижних полос (до ~+6 дБ при 100%)
            val bassViaEq = bassBoost == null && s.bassPercent > 0f
            for (i in 0 until numBands) {
                val centerHz = eq.getCenterFreq(i.toShort()) / 1000.0
                var v = bandValueAt(s.bands, centerHz)
                if (bassViaEq) v += s.bassPercent * 0.5f * bassWeight(centerHz)
                v = v.coerceIn(-1f, 1f)
                val mb = if (v >= 0f) v * maxMb else -v * minMb
                eq.setBandLevel(i.toShort(), mb.roundToInt().coerceIn(minMb, maxMb).toShort())
            }
            eq.enabled = s.bands.any { kotlin.math.abs(it) > 0.001f } || bassViaEq
        } catch (_: Exception) {
        }
    }

    private fun bandValueAt(bands: List<Float>, hz: Double): Float {
        val f = UI_BAND_HZ
        if (bands.size < f.size) return 0f
        if (hz <= f.first()) return bands.first()
        if (hz >= f.last()) return bands[f.lastIndex]
        for (i in 0 until f.size - 1) {
            if (hz <= f[i + 1]) {
                val t = ((ln(hz) - ln(f[i])) / (ln(f[i + 1]) - ln(f[i]))).toFloat()
                return bands[i] + (bands[i + 1] - bands[i]) * t
            }
        }
        return 0f
    }

    /** Вес бас-подъёма по частоте: полный до 120 Гц, плавно до нуля к 500 Гц. */
    private fun bassWeight(hz: Double): Float = when {
        hz <= 120.0 -> 1f
        hz >= 500.0 -> 0f
        else -> (1.0 - (ln(hz) - ln(120.0)) / (ln(500.0) - ln(120.0))).toFloat()
    }

    private fun applyBass(s: AudioFxState) {
        val strength = (s.bassPercent.coerceIn(0f, 1f) * 1000f).roundToInt()
        try {
            bassBoost?.let { b ->
                if (strength > 0 && b.strengthSupported) b.setStrength(strength.toShort())
                b.enabled = strength > 0
            }
        } catch (_: Exception) {
        }
        // без BassBoost бас живёт в полосах эквалайзера
        if (bassBoost == null) applyEqualizerBands(s)
    }

    /**
     * 8D/16D: реальное стерео-панорамирование через StereoPanAudioProcessor (в аудио-цепочке ExoPlayer),
     * без изменения player.volume. Virtualizer и LoudnessEnhancer выставляются один раз и статично —
     * никаких фоновых корутин, периодически дёргающих системные эффекты (это давало щелчки).
     */
    private fun applySpace(s: AudioFxState) {
        val mode = s.spaceMode
        pan?.setMode(modeIndex(mode))
        pan?.setRotationHz(s.spinHz)
        player?.volume = 1f
        if (mode == SpaceMode.NORMAL) {
            try { virtualizer?.apply { if (strengthSupported) setStrength(0); enabled = false } } catch (_: Exception) {}
            try { loudness?.apply { setTargetGain(0); enabled = false } } catch (_: Exception) {}
            return
        }
        val is16 = mode == SpaceMode.MODE_16D
        try { virtualizer?.apply { if (strengthSupported) setStrength(if (is16) 700 else 450); enabled = true } } catch (_: Exception) {}
        // компенсация громкости: 8D ≈ +380 mB, 16D ≈ +520 mB
        try { loudness?.apply { setTargetGain(if (is16) 520 else 380); enabled = true } } catch (_: Exception) {}
    }

    /**
     * Реверб встроенного плеера — настоящий DSP внутри StereoPanAudioProcessor. Системный PresetReverb нужен только
     * когда процессор неактивен (формат, который он не умеет), иначе реверб получился бы двойным.
     */
    private fun applyReverb(s: AudioFxState) {
        pan?.setReverbMix(s.reverbPercent)
        val pr = presetReverb ?: return
        try {
            val percent = s.reverbPercent * 100f
            if (percent <= 0f || pan?.isProcessing() == true) {
                pr.enabled = false
            } else {
                pr.preset = when {
                    percent < 34f -> PresetReverb.PRESET_SMALLROOM
                    percent < 67f -> PresetReverb.PRESET_MEDIUMHALL
                    else -> PresetReverb.PRESET_LARGEHALL
                }
                pr.enabled = true
            }
        } catch (_: Exception) {
        }
    }

    private fun loadSavedState(): AudioFxState {
        val speedMode = runCatching {
            SpeedMode.valueOf(prefs.getString("speed_mode", SpeedMode.DEFAULT.name)!!)
        }.getOrDefault(SpeedMode.DEFAULT)
        val spaceMode = runCatching {
            SpaceMode.valueOf(prefs.getString("space_mode", SpaceMode.NORMAL.name)!!)
        }.getOrDefault(SpaceMode.NORMAL)
        val bands = prefs.getString("bands", null)
            ?.split(",")
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 6 }
            ?: listOf(0f, 0f, 0f, 0f, 0f, 0f)

        return AudioFxState(
            speedMode = speedMode,
            customSpeed = prefs.getFloat("custom_speed", 1.0f),
            eqPreset = prefs.getString("eq_preset", "Нейтральный") ?: "Нейтральный",
            bands = bands,
            spaceMode = spaceMode,
            reverbPercent = prefs.getFloat("reverb", 0.0f),
            bassPercent = prefs.getFloat("bass", 0.0f),
            spinHz = prefs.getFloat("spin_hz", 0.0f)
        )
    }

    fun releaseEffects() {
        try { equalizer?.release() } catch (_: Exception) {}
        try { bassBoost?.release() } catch (_: Exception) {}
        try { presetReverb?.release() } catch (_: Exception) {}
        try { virtualizer?.release() } catch (_: Exception) {}
        try { loudness?.release() } catch (_: Exception) {}
        equalizer = null
        bassBoost = null
        presetReverb = null
        virtualizer = null
        loudness = null
    }

    private companion object {
        val UI_BAND_HZ = doubleArrayOf(60.0, 150.0, 400.0, 1000.0, 2400.0, 15000.0)
    }
}

// ============================================================================
// 4. МОДЕЛИ ТРЕКОВ, ОЧЕРЕДИ И КАРАОКЕ
// ============================================================================

data class LyricLineUi(
    val timeMs: Long,
    val text: String
)

data class JarvisTrack(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val durationText: String,
    val streamUri: Uri? = null,
    val isExplicit: Boolean = false,
    val isDownloaded: Boolean = true,
    val lyrics: List<LyricLineUi> = emptyList()
)

/**
 * Фасад над единым [JarvisAudioPlayer]: сохраняет прежний API для экранов (мини-плеер, полноэкранный плеер,
 * шторка очереди), но сам плеером не владеет. ExoPlayer, очередь и эффекты живут в синглтоне и сервисе
 * [com.jarvis.app.player.JarvisPlaybackService], поэтому release() фасада их не останавливает:
 * закрытие экрана или Activity больше не обрывает музыку.
 */
class JarvisBuiltInPlayer(
    context: Context,
    private val cloudManager: JarvisCloudManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var released = false

    init {
        JarvisAudioPlayer.init(context.applicationContext)
        // XP за прослушивание: один раз на трек после 15 секунд
        JarvisAudioPlayer.setTrackCountedListener(this) { track ->
            scope.launch {
                cloudManager.recordTrackPlay(track.title, track.artist, (track.durationMs / 1000L).toInt())
            }
        }
    }

    val fxEngine: AudioFxEngine get() = JarvisAudioPlayer.fx
    val exoPlayer: ExoPlayer get() = JarvisAudioPlayer.exo

    val isPlaying: StateFlow<Boolean> = JarvisAudioPlayer.isPlaying

    /** true после первого запуска трека: нужен MainShell, чтобы понять, что встроенный плеер вообще запускали. */
    val hasStarted: StateFlow<Boolean> = JarvisAudioPlayer.hasStarted
    val queue: StateFlow<List<JarvisTrack>> = JarvisAudioPlayer.queue
    val playedHistory: StateFlow<List<JarvisTrack>> = JarvisAudioPlayer.playedHistory
    val currentTrack: StateFlow<JarvisTrack> = JarvisAudioPlayer.currentTrack
    val positionMs: StateFlow<Long> = JarvisAudioPlayer.positionMs
    val durationMs: StateFlow<Long> = JarvisAudioPlayer.durationMs

    /** Повтор текущего трека и случайный порядок (кнопки в полноэкранном плеере). */
    val repeatOn: StateFlow<Boolean> = JarvisAudioPlayer.repeatOn
    val shuffleOn: StateFlow<Boolean> = JarvisAudioPlayer.shuffleOn

    fun setRepeat(on: Boolean) = JarvisAudioPlayer.setRepeat(on)
    fun setShuffle(on: Boolean) = JarvisAudioPlayer.setShuffle(on)

    fun playTrack(track: JarvisTrack) = JarvisAudioPlayer.playTrack(track)

    /** Ищет трек в очереди встроенного плеера по исполнителю и названию (без учёта регистра). */
    fun findTrack(artist: String, title: String): JarvisTrack? = JarvisAudioPlayer.findTrack(artist, title)

    fun togglePlayPause() = JarvisAudioPlayer.togglePlayPause()

    fun seekTo(ms: Long) = JarvisAudioPlayer.seekTo(ms)

    fun nextTrack() = JarvisAudioPlayer.next()

    fun prevTrack() = JarvisAudioPlayer.previous()

    /** Отписывает этот фасад от счётчика XP. Сам плеер продолжает играть в фоне. */
    fun release() {
        if (released) return
        released = true
        JarvisAudioPlayer.clearTrackCountedListener(this)
        scope.cancel()
    }

    companion object {
        fun sampleTracks(): List<JarvisTrack> = listOf(
            JarvisTrack(
                id = "t1",
                title = "MIND GIVES BIRTH TO MONSTERS",
                artist = "zxc_plazma",
                durationMs = 180_000L,
                durationText = "3:00",
                isExplicit = true,
                lyrics = listOf(
                    LyricLineUi(0L, "Холодное сердце"),
                    LyricLineUi(12_000L, "Я лишен чувств, будто бы с детства"),
                    LyricLineUi(24_000L, "Нож в спину оказался не таким уж резким"),
                    LyricLineUi(36_000L, "Верни мою душу, оставь умирать"),
                    LyricLineUi(48_000L, "И что было вовеки страдать"),
                    LyricLineUi(60_000L, "И в раю, не найдется места для меня")
                )
            ),
            JarvisTrack(
                id = "t2",
                title = "Дух Русской эмо школы",
                artist = "Молодёжьвыбираеткосмос, Овсянкин, Sasha Skul",
                durationMs = 266_000L,
                durationText = "4:26",
                isExplicit = true,
                lyrics = listOf(
                    LyricLineUi(0L, "Дух русской эмо школы в каждом наушнике"),
                    LyricLineUi(18_000L, "Ночной город светится неоном и дождём")
                )
            ),
            JarvisTrack(
                id = "t3",
                title = "меня не будет завтра",
                artist = "ЛЕСОПОЛОСА",
                durationMs = 154_000L,
                durationText = "2:34",
                isExplicit = false
            )
        )
    }
}

// ============================================================================
// 5. ЭКРАН АВТОРИЗАЦИИ ПО EMAIL (JARVIS AUTH GATE)
// ============================================================================

@Composable
fun JarvisAuthGate(
    cloudManager: JarvisCloudManager,
    onAuthenticated: () -> Unit
) {
    var isRegisterMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("JARVIS v${JarvisAppMeta.VERSION_NAME}", color = Emerald, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (isRegisterMode) "Регистрация по Email" else "Вход в профиль",
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(20.dp))

        if (isRegisterMode) {
            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = { Text("Никнейм") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
        }

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Пароль (мин. 6 символов)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )

        errorText?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp)
        }

        Spacer(Modifier.height(18.dp))

        Button(
            onClick = {
                scope.launch {
                    loading = true
                    errorText = null
                    val res = if (isRegisterMode) {
                        cloudManager.signUpWithEmail(email, password, nickname)
                    } else {
                        cloudManager.signInWithEmail(email, password)
                    }
                    loading = false
                    res.onSuccess {
                        if (cloudManager.currentUserId() == null) {
                            errorText = "Аккаунт создан. Подтверди Email по письму и войди."
                        } else {
                            onAuthenticated()
                        }
                    }.onFailure { errorText = it.message ?: "Ошибка авторизации" }
                }
            },
            enabled = !loading && email.isNotBlank() && password.length >= 6,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldBright)
        ) {
            Text(
                text = if (loading) "Подожди..." else if (isRegisterMode) "Создать профиль" else "Войти",
                color = Color.Black,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }

        Spacer(Modifier.height(12.dp))
        TextButton(onClick = { isRegisterMode = !isRegisterMode }) {
            Text(
                text = if (isRegisterMode) "Уже есть аккаунт? Войти" else "Нет аккаунта? Регистрация по Email",
                color = Emerald
            )
        }
    }
}

// ============================================================================
// 6. ПОЛНОЭКРАННЫЙ ПЛЕЕР (С ЭКВАЛАЙЗЕРОМ, ОЧЕРЕДЬЮ И ПЛАВНЫМ ТЕКСТОМ)
// ============================================================================

@Composable
fun JarvisPlayerScreen(
    player: JarvisBuiltInPlayer,
    onCollapse: () -> Unit
) {
    val track by player.currentTrack.collectAsState()
    val isPlaying by player.isPlaying.collectAsState()
    val positionMs by player.positionMs.collectAsState()
    val queue by player.queue.collectAsState()
    val history by player.playedHistory.collectAsState()

    var showLyrics by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var isLiked by remember { mutableStateOf(false) }

    val infiniteTransition = rememberInfiniteTransition(label = "discSpin")
    val discAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "discRotation"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF142D22), BgDeep))
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCollapse) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Свернуть", tint = Color.White)
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(PillSurface)
                    .clickable { showQueueSheet = true }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Text("Плейлист", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Emerald)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) {
                    Text("${queue.size}", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            IconButton(onClick = { showQueueSheet = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Очередь", tint = Color.White)
            }
        }

        Spacer(Modifier.height(10.dp))

        if (showLyrics) {
            SmoothKaraokeLyrics(
                lines = track.lyrics.ifEmpty {
                    listOf(LyricLineUi(0L, "${track.artist} — ${track.title}"))
                },
                currentPositionMs = positionMs,
                onSeekToLine = { player.seekTo(it) },
                modifier = Modifier.weight(1f)
            )
        } else {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = track.title,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
                Spacer(Modifier.height(6.dp))
                Text(track.artist, color = Color.White.copy(alpha = 0.72f), fontSize = 14.sp)
                Spacer(Modifier.height(24.dp))

                Box(
                    modifier = Modifier
                        .size(230.dp)
                        .rotate(if (isPlaying) discAngle else 0f)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(listOf(Color(0xFF284D3C), Color(0xFF0E1713)))
                        )
                        .border(3.dp, Emerald.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(BgDeep)
                            .border(2.dp, Emerald, CircleShape)
                    )
                }
            }
        }

        val progress = (positionMs.toFloat() / track.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        Slider(
            value = progress,
            onValueChange = { player.seekTo((it * track.durationMs).toLong()) },
            colors = SliderDefaults.colors(thumbColor = Emerald, activeTrackColor = Emerald)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(formatMs(positionMs), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            val nextIdx = (queue.indexOfFirst { it.id == track.id } + 1) % queue.size.coerceAtLeast(1)
            val nextTrack = queue.getOrNull(nextIdx)
            if (nextTrack != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(PillSurface)
                        .clickable { showQueueSheet = true }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "Далее: ${nextTrack.artist} - ${nextTrack.title}",
                        color = Color.White,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 190.dp)
                    )
                }
            }
            Text(track.durationText, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(PillSurface),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { }) {
                Icon(Icons.Rounded.Repeat, contentDescription = "Повтор", tint = Color.White.copy(alpha = 0.75f))
            }
            IconButton(onClick = { player.prevTrack() }) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Назад", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = { player.togglePlayPause() }) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "Пауза/Старт",
                    tint = Color.White,
                    modifier = Modifier.size(38.dp)
                )
            }
            IconButton(onClick = { player.nextTrack() }) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Вперёд", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = { }) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Перемешать", tint = Color.White.copy(alpha = 0.75f))
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(PillSurface)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Лайк",
                    tint = if (isLiked) Emerald else Color.White,
                    modifier = Modifier.clickable { isLiked = !isLiked }
                )
                Icon(Icons.Rounded.DoneAll, contentDescription = "В библиотеке", tint = Color.White.copy(alpha = 0.8f))
            }

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(PillSurface)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "T",
                    color = if (showLyrics) Emerald else Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { showLyrics = !showLyrics }
                )
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Эквалайзер и эффекты",
                    tint = Emerald,
                    modifier = Modifier.clickable { showEqualizerSheet = true }
                )
            }
        }
    }

    if (showEqualizerSheet) {
        EqualizerBottomSheet(
            engine = player.fxEngine,
            onDismiss = { showEqualizerSheet = false }
        )
    }

    if (showQueueSheet) {
        QueueAndHistorySheet(
            currentTrackId = track.id,
            upcomingTracks = queue.map {
                QueueTrackUi(it.id, it.title, it.artist, it.durationText, it.isExplicit, it.isDownloaded)
            },
            historyTracks = history.map {
                QueueTrackUi(it.id, it.title, it.artist, it.durationText, it.isExplicit, it.isDownloaded)
            },
            onSelectTrack = { picked ->
                queue.find { it.id == picked.id }?.let { player.playTrack(it) }
                showQueueSheet = false
            },
            onDismiss = { showQueueSheet = false }
        )
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "$min:${sec.toString().padStart(2, '0')}"
}

// ============================================================================
// 7. ВЫЕЗЖАЮЩИЙ ЭКВАЛАЙЗЕР, ОЧЕРЕДЬ И ПЛАВНОЕ КАРАОКЕ
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerBottomSheet(
    engine: AudioFxEngine,
    onDismiss: () -> Unit
) {
    val state by engine.state.collectAsState()
    val freqLabels = listOf("60", "150", "400", "1k", "2.4k", "15k")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF13221B),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Скорость", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeedMode.entries.forEach { mode ->
                    val selected = state.speedMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(CircleShape)
                            .background(if (selected) Color.White else PillSurface)
                            .clickable { engine.setSpeedMode(mode) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (mode == SpeedMode.CUSTOM) "Своя 💎" else mode.label,
                            color = if (selected) Color.Black else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (state.speedMode == SpeedMode.CUSTOM) {
                Slider(
                    value = state.customSpeed,
                    onValueChange = { engine.setSpeedMode(SpeedMode.CUSTOM, it) },
                    valueRange = 0.65f..1.55f,
                    colors = SliderDefaults.colors(thumbColor = Emerald, activeTrackColor = Emerald)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Эквалайзер", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Сброс",
                    tint = Color.White,
                    modifier = Modifier.clickable { engine.setEqPreset("Нейтральный") }
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Нейтральный", "Басы", "Высокие").forEach { preset ->
                    val selected = state.eqPreset == preset
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(if (selected) Color.White else PillSurface)
                            .clickable { engine.setEqPreset(preset) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(preset, color = if (selected) Color.Black else Color.White, fontSize = 12.sp)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.bands.forEachIndexed { idx, value ->
                    val db = (value * 12f).roundToInt()
                    val dbText = if (db > 0) "+$db" else "$db"
                    val fillFraction = ((value + 1f) / 2f).coerceIn(0.08f, 1f)

                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(dbText, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(120.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(PillSurface)
                                .pointerInput(idx) {
                                    detectVerticalDragGestures { change, _ ->
                                        change.consume()
                                        val norm = 1f - (change.position.y / size.height).coerceIn(0f, 1f) * 2f
                                        engine.setBandLevel(idx, norm)
                                    }
                                },
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(fillFraction)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFFD5E1DA))
                            )
                        }
                        Text(freqLabels[idx], color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                    }
                }
            }

            Text("Пространство", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpaceMode.entries.forEach { mode ->
                    val selected = state.spaceMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(CircleShape)
                            .background(if (selected) Color.White else PillSurface)
                            .clickable { engine.setSpaceMode(mode) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(mode.label, color = if (selected) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(PillSurface)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(state.reverbPercent.coerceIn(0.02f, 1f))
                        .background(Color(0xFFD5E1DA))
                )
                Slider(
                    value = state.reverbPercent,
                    onValueChange = { engine.setReverb(it) },
                    modifier = Modifier.fillMaxSize(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.Transparent,
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent
                    )
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Реверб", color = if (state.reverbPercent > 0.25f) Color.Black else Color.White, fontWeight = FontWeight.SemiBold)
                    Text("${(state.reverbPercent * 100).roundToInt()}%", color = if (state.reverbPercent > 0.88f) Color.Black else Color.White, fontWeight = FontWeight.SemiBold)
                }
            }

            Button(
                onClick = {
                    engine.saveCurrentPreset()
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PillSurface)
            ) {
                Icon(Icons.Rounded.BookmarkBorder, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("Запомнить", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

data class QueueTrackUi(
    val id: String,
    val title: String,
    val artist: String,
    val durationText: String,
    val isExplicit: Boolean = false,
    val isDownloaded: Boolean = true
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueAndHistorySheet(
    currentTrackId: String,
    upcomingTracks: List<QueueTrackUi>,
    historyTracks: List<QueueTrackUi>,
    onSelectTrack: (QueueTrackUi) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val list = if (selectedTab == 0) upcomingTracks else historyTracks

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF13221B),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Далее (${upcomingTracks.size})", "Играло (${historyTracks.size})").forEachIndexed { idx, title ->
                    val active = selectedTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(if (active) Color.White else PillSurface)
                            .clickable { selectedTab = idx },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(title, color = if (active) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(list) { _, item ->
                    val isCurrent = item.id == currentTrackId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectTrack(item) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(PillSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = if (isCurrent) Emerald else Color.White)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                color = if (isCurrent) Emerald else Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.artist,
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(PillSurface)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(item.durationText, color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SmoothKaraokeLyrics(
    lines: List<LyricLineUi>,
    currentPositionMs: Long,
    onSeekToLine: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val activeIndex by remember(lines, currentPositionMs) {
        derivedStateOf { lines.indexOfLast { it.timeMs <= currentPositionMs }.coerceAtLeast(0) }
    }

    LaunchedEffect(activeIndex) {
        if (lines.isNotEmpty() && activeIndex in lines.indices) {
            val vh = listState.layoutInfo.viewportSize.height
            listState.animateScrollToItem(activeIndex, if (vh > 0) -(vh / 3) else 0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 64.dp, horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        itemsIndexed(lines, key = { idx, line -> "${idx}_${line.timeMs}" }) { index, line ->
            val isActive = index == activeIndex
            val scale by animateFloatAsState(
                targetValue = if (isActive) 1.07f else 0.96f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
                label = "lyricScale"
            )
            val color by animateColorAsState(
                targetValue = if (isActive) Emerald else Color.White.copy(alpha = 0.42f),
                animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                label = "lyricColor"
            )
            Text(
                text = line.text,
                color = color,
                fontSize = if (isActive) 21.sp else 17.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                lineHeight = 27.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clickable { onSeekToLine(line.timeMs) }
                    .padding(vertical = 4.dp)
            )
        }
    }
}

// ============================================================================
// 8. КАРТОЧКИ ИНВЕНТАРЯ С ПРЕДПРОСМОТРОМ И ПРОФИЛЬ (v10.1.0)
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryCardsGridWithPreview(
    userNickname: String,
    items: List<InventoryItemDto>,
    onEquipClick: (InventoryItemDto) -> Unit,
    onSellClick: (InventoryItemDto, Int) -> Unit
) {
    var selectedItem by remember { mutableStateOf<InventoryItemDto?>(null) }
    var sellPriceText by remember { mutableStateOf("100") }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(12.dp)
    ) {
        items(items, key = { it.id }) { item ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedItem = item }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF151C19))
                        .border(
                            width = 1.dp,
                            color = if (item.isEquipped) Emerald.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(18.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    BadgePreviewPill(text = item.title)
                }
                Spacer(Modifier.height(6.dp))
                Text(item.name.ifEmpty { item.title }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (item.isEquipped) {
                    Text("Надето", color = Emerald, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }

    selectedItem?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { selectedItem = null },
            containerColor = Color(0xFF13221B),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF182820)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BadgePreviewPill(text = item.title, large = true)
                        Spacer(Modifier.height(8.dp))
                        Text(userNickname, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(item.name.ifEmpty { item.title }, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = item.description.ifEmpty { "Уникальный предмет коллекции Jarvis" },
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = {
                        onEquipClick(item)
                        selectedItem = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldBright)
                ) {
                    Text("Надеть", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }

                if (!item.isListed) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = sellPriceText,
                            onValueChange = { sellPriceText = it.filter(Char::isDigit) },
                            label = { Text("Цена 💎") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val price = sellPriceText.toIntOrNull() ?: 100
                                onSellClick(item, price)
                                selectedItem = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = PillSurface)
                        ) {
                            Text("На аукцион", color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

/** Визуальный стиль эффекта/титула на нике: подбирается по названию предмета. */
private data class BadgeFx(val text: Color, val border: Color, val bg: List<Color>, val glitch: Boolean)

private fun badgeFxFor(raw: String): BadgeFx {
    val t = raw.lowercase()
    return when {
        "11:11" in t -> BadgeFx(
            Color(0xFFF1E6FF), Color(0xFFFF2BD6).copy(alpha = 0.6f),
            listOf(Color(0xFF0B0614), Color(0xFF1A0A2E), Color(0xFF0B0614)), glitch = true
        )
        "2016" in t || "onda" in t || "andar" in t -> BadgeFx(
            Color(0xFFFFE9B8), Color(0xFFFFB347).copy(alpha = 0.6f),
            listOf(Color(0xFF1C1208), Color(0xFF33200C), Color(0xFF1C1208)), glitch = false
        )
        else -> BadgeFx(
            CyanBadge, EmeraldBright.copy(alpha = 0.45f),
            listOf(Color(0xFF1F2B28), Color(0xFF243B34), Color(0xFF1F2B28)), glitch = false
        )
    }
}

@Composable
private fun BadgePreviewPill(text: String, large: Boolean = false) {
    val fx = badgeFxFor(text)
    val transition = rememberInfiniteTransition(label = "badgeFx")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "badgePulse"
    )
    val glitchDx by transition.animateFloat(
        initialValue = -1.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(260, easing = LinearEasing), RepeatMode.Reverse),
        label = "badgeGlitch"
    )
    val size = if (large) 20.sp else 14.sp
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(Brush.horizontalGradient(fx.bg))
            .border(1.dp, fx.border.copy(alpha = 0.35f + 0.65f * pulse), shape)
            .padding(horizontal = if (large) 16.dp else 12.dp, vertical = if (large) 8.dp else 6.dp)
    ) {
        if (fx.glitch) {
            Text(text, color = Color(0xFFFF2BD6).copy(alpha = 0.55f), fontSize = size, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.graphicsLayer { translationX = -glitchDx })
            Text(text, color = Color(0xFF00E5FF).copy(alpha = 0.55f), fontSize = size, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.graphicsLayer { translationX = glitchDx })
        }
        Text(
            text = text,
            color = fx.text.copy(alpha = 0.85f + 0.15f * pulse),
            fontSize = size,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
fun ProfileAndSettingsScreen(
    cloudManager: JarvisCloudManager,
    onOpenPlayer: () -> Unit
) {
    val profile by cloudManager.currentUser.collectAsState()
    val quest by cloudManager.activeQuest.collectAsState()
    val inventory by cloudManager.inventory.collectAsState()
    val scope = rememberCoroutineScope()

    var nickInput by remember(profile?.nickname) { mutableStateOf(profile?.nickname ?: "") }
    var bioInput by remember(profile?.bio) { mutableStateOf(profile?.bio ?: "") }
    var isPublic by remember(profile?.isPublic) { mutableStateOf(profile?.isPublic ?: true) }
    var allowOrbits by remember(profile?.allowOrbitRequests) { mutableStateOf(profile?.allowOrbitRequests ?: true) }
    var showNowPlaying by remember(profile?.showNowPlaying) { mutableStateOf(profile?.showNowPlaying ?: true) }
    var searchQuery by remember { mutableStateOf("") }
    var foundUsers by remember { mutableStateOf<List<UserProfileDto>>(emptyList()) }
    var promoInput by remember { mutableStateOf("") }
    var showInventoryDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("• онлайн · realtime", color = Emerald, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { scope.launch { cloudManager.refreshAll() } }) {
                    Text("↻ Обновить", color = Emerald)
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(CardGlass)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = profile?.publicId ?: "#BIRFORT",
                        color = CyanBadge,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = profile?.role ?: "USER",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp
                    )
                    profile?.equippedTitle?.let {
                        BadgePreviewPill(text = it)
                    }
                }

                OutlinedTextField(
                    value = nickInput,
                    onValueChange = { nickInput = it },
                    label = { Text("Никнейм") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = bioInput,
                    onValueChange = { bioInput = it },
                    label = { Text("О себе") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        scope.launch {
                            cloudManager.updateProfile(nickInput, bioInput, isPublic, allowOrbits, showNowPlaying)
                        }
                    },
                    enabled = nickInput.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldBright)
                ) {
                    Text("Сохранить", color = Color.Black, fontWeight = FontWeight.Bold)
                }

                Text(
                    text = "Подписка: ${profile?.subscriptionTier ?: "FREE"} · 💎 ${profile?.crystals ?: 0} · Серия ${profile?.streakDays ?: 1} дн. · Треков ${profile?.tracksPlayed ?: 0}",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp
                )
            }
        }

        item {
            val xp = profile?.fameXp ?: 0
            val level = profile?.fameLevel ?: 1
            val xpInLevel = xp % 500
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardGlass)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Фейм · Уровень $level", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("$xpInLevel / 500 XP", color = Emerald, fontWeight = FontWeight.SemiBold)
                }
                LinearProgressIndicator(
                    progress = { (xpInLevel / 500f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = Emerald
                )
                quest?.let { q ->
                    val left = (q.targetTracks - q.currentTracks).coerceAtLeast(0)
                    Text("Осталось $left треков · ${q.rewardTitle}", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardGlass)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Настройки профиля", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                SettingSwitchRow("Публичный профиль (виден другим)", isPublic) { isPublic = it }
                SettingSwitchRow("Показывать текущий трек друзьям", showNowPlaying) { showNowPlaying = it }
                SettingSwitchRow("Принимать заявки в Орбиты", allowOrbits) { allowOrbits = it }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardGlass)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Орбиты друзей и чужие профили", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Ник или #ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { scope.launch { foundUsers = cloudManager.searchPublicProfiles(searchQuery) } },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldBright)
                    ) {
                        Text("Найти", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
                foundUsers.forEach { other ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(PillSurface)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${other.nickname} (${other.publicId})", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = other.currentTrackTitle?.let { "Слушает: $it" } ?: "Ур. ${other.fameLevel} · ${other.subscriptionTier}",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                        }
                        if (other.id != cloudManager.currentUserId()) {
                            Button(
                                onClick = { scope.launch { cloudManager.sendOrbitRequest(other.id) } },
                                colors = ButtonDefaults.buttonColors(containerColor = Emerald)
                            ) {
                                Text("В орбиту", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardGlass)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showInventoryDialog = !showInventoryDialog },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = PillSurface)
                ) {
                    Text("Экипировка и карточки (${inventory.size})", color = Color.White)
                }
                if (showInventoryDialog) {
                    Box(modifier = Modifier.height(340.dp)) {
                        InventoryCardsGridWithPreview(
                            userNickname = profile?.nickname ?: "birfort",
                            items = inventory,
                            onEquipClick = { inv -> scope.launch { cloudManager.equipInventoryItem(inv.id) } },
                            onSellClick = { inv, price -> scope.launch { cloudManager.listItemOnMarket(inv.id, price) } }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = promoInput,
                        onValueChange = { promoInput = it },
                        label = { Text("Промокод (START100 / BIRFORT)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { scope.launch { cloudManager.redeemPromoCode(promoInput); promoInput = "" } },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldBright)
                    ) {
                        Text("ОК", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardGlass)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("О приложении", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("v${JarvisAppMeta.VERSION_NAME}", color = Emerald, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "Что нового в ${JarvisAppMeta.VERSION_NAME}:\n" +
                           "• Умная автосинхронизация текстов песен и перевод строк на русский (CORE+)\n" +
                           "• Встроенный плеер Media3: 6-полосный эквалайзер, Slowed/Sped Up, 8D/16D и реверб\n" +
                           "• Плавный синхронизированный текст песен и шторка очереди/истории («Далее» / «Играло»)\n" +
                           "• Карточки инвентаря с предпросмотром на нике и авто-начисление Фейм XP\n" +
                           "• Рабочий профиль, настройки приватности, аукцион и Орбиты друзей",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Button(
                    onClick = onOpenPlayer,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = PillSurface)
                ) {
                    Text("Открыть плеер", color = Emerald, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Emerald)
        )
    }
}

// ============================================================================
// 9. КОРНЕВОЙ КОНТЕЙНЕР ПРИЛОЖЕНИЯ (JARVIS ROOT)
// ============================================================================

@Composable
fun JarvisRootApp() {
    val context = LocalContext.current
    val cloudManager = remember { JarvisCloudManager() }
    val player = remember { JarvisBuiltInPlayer(context, cloudManager) }
    val user by cloudManager.currentUser.collectAsState()
    var showFullPlayer by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        cloudManager.refreshAll()
    }

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    if (user == null && cloudManager.currentUserId() == null) {
        JarvisAuthGate(
            cloudManager = cloudManager,
            onAuthenticated = { }
        )
    } else if (showFullPlayer) {
        JarvisPlayerScreen(
            player = player,
            onCollapse = { showFullPlayer = false }
        )
    } else {
        ProfileAndSettingsScreen(
            cloudManager = cloudManager,
            onOpenPlayer = { showFullPlayer = true }
        )
    }
}
