package com.jarvis.app.exec

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import com.jarvis.app.model.ModuleResult
import com.jarvis.app.voice.MediaOp

object Music {
    fun openLiked(context: Context, app: String): ModuleResult {
        val attempts = when (app) {
            "spotify" -> listOf(
                link("spotify:collection:tracks", "com.spotify.music"),
                link("https://open.spotify.com/collection/tracks", "com.spotify.music")
            )
            "ytmusic" -> listOf(
                link("https://music.youtube.com/playlist?list=LM", "com.google.android.apps.youtube.music")
            )
            "vk" -> listOf(
                link("https://vk.com/audio?section=all", "com.uma.musicvk")
            )
            "yandex" -> listOf(
                link("https://music.yandex.ru/users/me/likes/tracks", "ru.yandex.music"),
                link("yandexmusic://users/me/likes/tracks", "ru.yandex.music")
            )
            else -> emptyList()
        }
        if (attempts.isEmpty()) return ModuleResult.fail("Не знаю, как открыть «Мне нравится» в $app.")
        var last = "Приложение не открылось."
        for (intent in attempts) {
            try {
                context.startActivity(intent)
                val name = when (app) {
                    "spotify" -> "Spotify"
                    "ytmusic" -> "YouTube Music"
                    "vk" -> "VK Музыку"
                    else -> "Яндекс Музыку"
                }
                return ModuleResult.success(
                    "Открыл «Мне нравится» в $name по ссылке. Если трек сам не пошёл, нужен Play: включите службу доступности, и я нажму его. Пауза и треки работают медиа-кнопками без неё."
                )
            } catch (e: Exception) {
                last = e.message ?: "нет обработчика"
            }
        }
        return ModuleResult.fail("Ссылка на плейлист не открылась ($last). Если приложение установлено, попробую агента экрана.")
    }

    fun media(context: Context, op: MediaOp): ModuleResult {
        val code = when (op) {
            MediaOp.PAUSE, MediaOp.RESUME -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            MediaOp.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaOp.PREV -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        return try {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
            val playing = if (android.os.Build.VERSION.SDK_INT >= 26) {
                am.activePlaybackConfigurations.isNotEmpty()
            } else true
            val word = when (op) {
                MediaOp.PAUSE -> "пауза"
                MediaOp.RESUME -> "продолжить"
                MediaOp.NEXT -> "следующий трек"
                MediaOp.PREV -> "предыдущий трек"
            }
            if (playing) ModuleResult.success("Отправил медиа-кнопку: $word.")
            else ModuleResult.warn("Кнопка «$word» отправлена, но активного плеера не вижу. Если музыка не реагирует, плеер её не принял.")
        } catch (e: Exception) {
            ModuleResult.fail("Медиа-кнопка не ушла: ${e.message ?: "ошибка"}")
        }
    }

    private fun link(uri: String, pkg: String): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
            setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
