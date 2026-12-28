package com.jarvis.app.share

import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Ссылки и коды парных комнат. */
object RoomLink {
    private val link = Regex("birfort://room/(?:\\s|%20)*([0-9a-f]{8})(?![0-9a-z])", RegexOption.IGNORE_CASE)
    private val labeled = Regex("код комнаты\\s*:?\\s*([0-9a-f]{8})(?![0-9a-z])", RegexOption.IGNORE_CASE)
    private val bare = Regex("(?<![0-9A-Za-z])[0-9a-fA-F]{8}(?![0-9A-Za-z])")

    fun of(code: String) = "birfort://room/$code"

    fun invite(code: String) = "Слушаем вместе в Birfort 🎧\nКод комнаты: $code\n${of(code)}"

    /** Только явное приглашение или строка, целиком состоящая из кода (для Share Sheet). */
    fun strict(text: String): String? =
        (link.find(text) ?: labeled.find(text))?.groupValues?.get(1)?.uppercase()
            ?: text.trim().takeIf { bare.matches(it) }?.uppercase()

    /** Мягкий разбор для поля ввода и буфера обмена: код может стоять внутри строки. */
    fun find(text: String): String? = strict(text) ?: bare.find(text)?.value?.uppercase()
}

sealed interface Incoming {
    data class Room(val code: String) : Incoming
    data class Playlist(val url: String) : Incoming
    data object Unsupported : Incoming
}

object SharedInput {
    private const val MAX_TEXT = 4_000
    private val urls = Regex("https?://[^\\s<>\"]+")

    /** Необработанная ссылка; переживает экран входа и читается оболочкой приложения. */
    val pending = MutableStateFlow<Incoming?>(null)

    fun accept(text: String?) {
        if (!text.isNullOrBlank()) pending.value = parse(text)
    }

    fun parse(raw: String): Incoming {
        val text = raw.take(MAX_TEXT)
        RoomLink.strict(text)?.let { return Incoming.Room(it) }
        val playlist = urls.findAll(text)
            .map { it.value.trimEnd('.', ',', ')', '!', ';') }
            .firstOrNull { s -> s.toHttpUrlOrNull()?.let(::isPlaylist) == true }
        return if (playlist != null) Incoming.Playlist(playlist) else Incoming.Unsupported
    }

    /** Плейлист или альбом на площадке, которую понимает PlaylistImport (одиночные треки — нет). */
    private fun isPlaylist(u: HttpUrl): Boolean {
        fun on(d: String) = u.host == d || u.host.endsWith(".$d")
        val path = u.pathSegments
        return when {
            on("youtube.com") || on("youtu.be") -> u.queryParameter("list") != null || "browse" in path
            u.host == "on.soundcloud.com" || u.host == "spotify.link" || u.host == "deezer.page.link" -> true
            on("soundcloud.com") -> "sets" in path
            on("bandcamp.com") -> "album" in path
            on("spotify.com") -> "playlist" in path || "album" in path
            u.host == "music.apple.com" || u.host == "itunes.apple.com" ->
                ("playlist" in path || "album" in path) && u.queryParameter("i") == null
            u.host.startsWith("music.yandex.") -> "playlists" in path || ("album" in path && "track" !in path)
            on("deezer.com") -> "playlist" in path || "album" in path
            else -> false
        }
    }
}
