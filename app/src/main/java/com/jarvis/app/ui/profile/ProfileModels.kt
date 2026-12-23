package com.jarvis.app.ui.profile

import android.graphics.Bitmap
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/** Вид шапки профиля. */
enum class HeaderStyle(val label: String) {
    /** Стандартный вид: аватар слева, инфо справа. */
    AVATAR("С аватаром"),
    /** Увеличенный аватар и крупный ник. */
    LARGE("Большой"),
    /** Аватар и текст поверх баннера карточки. */
    ON_BANNER("На баннере"),
    /** Аватар, ник и био по центру. */
    CENTERED("По центру")
}

/** Шрифт ника. */
enum class NickFont(val label: String) {
    DEFAULT("Обычный"),
    HANDWRITTEN("Рукописный"),
    GRAFFITI("Граффити"),
    PIXEL("Пиксельный")
}

/** Эффект ника. */
enum class NickEffect(val label: String) {
    NONE("Без эффекта"),
    FLOW("Перелив"),
    NEON("Неон"),
    GLITCH("Мультиколор")
}

/** Эффект неоновой рамки вокруг аватара. */
enum class FrameEffect(val label: String) {
    NONE("Без эффекта"),
    NEON("Неон"),
    PULSE("Пульс"),
    ROTATE("Вращение")
}

@Immutable
data class ProfileLink(val title: String, val url: String)

/** Количество слотов витрины. */
const val SHOWCASE_SLOTS = 3

/** Слот витрины профиля: закреплённый трек (обложка подтягивается по исполнителю и названию). Пустой слот — title пустой. */
@Immutable
data class ShowcaseSlot(
    val index: Int,
    val title: String = "",
    val artist: String = ""
) {
    val isEmpty: Boolean get() = title.isBlank()
}

/**
 * Полное состояние экрана профиля.
 * Изображения (avatarUri / bannerUri / backgroundUri) — content://, file://, абсолютный путь или http(s)-ссылка.
 */
@Immutable
data class ProfileState(
    val name: String = "Локальный профиль",
    /** Без «@». */
    val username: String = "",
    /** Без «#». */
    val publicId: String = "",
    val registeredAt: String = "",
    val bio: String = "",
    /** Короткий статус («Что нового?»). */
    val status: String = "",
    /** Бейдж/тег рядом с ником, например «11:11». Пустая строка — бейдж скрыт. */
    val badge: String = "11:11",
    val avatarUri: String? = null,
    val bannerUri: String? = null,
    val backgroundUri: String? = null,
    /** Цвет акцента в формате ARGB (по умолчанию неоново-розовый из логотипа). */
    val accentArgb: Long = 0xFFFF4FA3L,
    val headerStyle: HeaderStyle = HeaderStyle.AVATAR,
    val nickFont: NickFont = NickFont.DEFAULT,
    val nickEffect: NickEffect = NickEffect.NEON,
    val links: List<ProfileLink> = emptyList(),
    val showcase: List<ShowcaseSlot> = List(SHOWCASE_SLOTS) { ShowcaseSlot(it) },
    val frameEffect: FrameEffect = FrameEffect.NEON,
    /** Приватность: профиль виден другим. */
    val isPublic: Boolean = true,
    /** Приватность: друзьям виден текущий трек. */
    val showNowPlaying: Boolean = true,
    /** Приватность: принимать заявки в Орбиты. */
    val allowOrbitRequests: Boolean = true,
    val level: Int = 1,
    val xp: Int = 0,
    val xpToNext: Int = 500,
    val tracksCount: Int = 0,
    val crystals: Int = 0,
    val streakDays: Int = 0
) {
    val accent: Color get() = Color(accentArgb.toInt())
    val progress: Float
        get() = if (xpToNext > 0) (xp.toFloat() / xpToNext.toFloat()).coerceIn(0f, 1f) else 0f
}

/** Быстрые разделы профиля (перенесены со вкладки «Темы · ОТА»). */
enum class ProfileSection(val id: String, val title: String, val subtitle: String, val icon: ImageVector) {
    EQUIP("equip", "Экипировка", "скин · рамка · титул · эмблема", Icons.Rounded.Checkroom),
    LIBRARY("library", "Библиотека и история", "лайки · история прослушиваний", Icons.Rounded.LibraryMusic),
    ORBITS("orbits", "Орбиты друзей", "поиск по #ID · комнаты", Icons.Rounded.Hub),
    TASTE("taste", "Вкус", "оттенки · вес рекомендаций", Icons.Rounded.AutoAwesome)
}

/** Данные карточки аккаунта (email, статусы подписки). Собираются в ProfileHost. */
@Immutable
data class AccountUi(
    val email: String? = null,
    val isRoot: Boolean = false,
    /** FREE / CORE / APEX. */
    val tier: String = "FREE",
    /** «бессрочно», «осталось 12д …», «локальный доступ» или пусто. */
    val tierNote: String = "",
    val isBanned: Boolean = false
)

/** Состояние мини-плеера для UI. Собирается из общего DotifyMediaState (см. rememberPlayerUiState). */
@Immutable
data class PlayerUiState(
    val title: String = "",
    val artist: String = "",
    val art: Bitmap? = null,
    val isPlaying: Boolean = false,
    val isLiked: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    val hasTrack: Boolean get() = title.isNotBlank()
    val progress: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

class LevelProgress(val level: Int, val xpInLevel: Int)

/** Единая кривая: переход с уровня N на N+1 стоит N * 500 XP (1620 XP = уровень 3, 120 / 1500). */
fun levelFromXp(totalXp: Long): LevelProgress {
    var level = 1
    var left = totalXp.coerceAtLeast(0L)
    while (left >= level * 500L) {
        left -= level * 500L
        level++
    }
    return LevelProgress(level, left.toInt())
}
