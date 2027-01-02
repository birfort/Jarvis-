package com.jarvis.app.player

import androidx.media3.common.MediaMetadata
import androidx.media3.session.DefaultMediaNotificationProvider
import com.jarvis.app.listen.room.ListeningRoomManager
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.jarvis.app.MainActivity

/**
 * Фоновое воспроизведение и системное управление: уведомление-плеер в шторке, экран блокировки, гарнитура,
 * Bluetooth и Dynamic Island читают именно эту MediaSession.
 *
 * Сервис не владеет плеером: ExoPlayer один на процесс и живёт в [JarvisAudioPlayer]. Поэтому закрытие сервиса
 * (смахнули приложение при паузе) не рвёт состояние очереди, а UI и шторка всегда видят один и тот же плеер.
 * Уведомление и перевод сервиса в foreground делает сама Media3 по состоянию плеера.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class JarvisPlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = MainScope()

    override fun onCreate() {
        super.onCreate()
        JarvisAudioPlayer.init(applicationContext)
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // пометка «в комнате» в уведомлении плеера
        setMediaNotificationProvider(object : DefaultMediaNotificationProvider(this) {
            override fun getNotificationContentText(metadata: MediaMetadata): CharSequence? =
                if (ListeningRoomManager.ui.value.room == null) metadata.artist
                else listOfNotNull(metadata.artist?.toString()?.ifBlank { null }, "в комнате").joinToString(" · ")
        })
        session = MediaSession.Builder(this, JarvisAudioPlayer.exo)
            .setId("jarvis-player")
            .setSessionActivity(open)
            // обложки шторки, экрана блокировки и острова: общий кэш + браузерный User-Agent (см. ArtworkBitmapLoader)
            .setBitmapLoader(ArtworkBitmapLoader(applicationContext))
            .build()
        scope.launch {
            ListeningRoomManager.ui.map { it.room != null }.distinctUntilChanged().drop(1).collect {
                val s = session ?: return@collect
                if (s.player.mediaItemCount > 0) onUpdateNotification(s, s.player.isPlaying)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // музыка играет — продолжаем в фоне; на паузе или с пустым плейлистом сервис не держим
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        JarvisAudioPlayer.closeEffectSession()
        session?.release()
        session = null
        super.onDestroy()
    }
}
