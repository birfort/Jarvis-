package com.jarvis.app.island

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import com.jarvis.app.JarvisApp
import com.jarvis.app.listen.ListenHub
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** «Что играет?»: короткая запись с микрофона и распознавание через AudD, запасной вариант — данные плеера. */
object TrackId {
    private const val ID = "trackid"

    @Suppress("DEPRECATION")
    private fun newRecorder(app: JarvisApp): MediaRecorder =
        if (Build.VERSION.SDK_INT >= 31) MediaRecorder(app) else MediaRecorder()

    fun identify(app: JarvisApp) {
        if (HookRecorder.recording) {
            IslandApi.note("Что играет?", "Сначала остановите запись хука.")
            return
        }
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            IslandApi.note("Что играет?", "Нужно разрешение на микрофон: карточка острова на главном экране.")
            return
        }
        IslandBus.post(IslandItem(ID, Kind.TRACKID).apply {
            title = "Что играет?"
            subtitle = "Слушаю…"
            indeterminate = true
        })
        IslandAi.launch {
            val sec = IslandPrefs.i("idSec").coerceIn(3, 8)
            val file = record(app, sec)
            var title = ""
            var artist = ""
            var album = ""
            var link = ""
            var via = "AudD"
            if (file != null) {
                try {
                    val res = audd(file, IslandPrefs.s("auddKey").trim())
                    title = res.optString("title")
                    artist = res.optString("artist")
                    album = res.optString("album")
                    link = res.optString("song_link")
                } catch (_: Exception) {
                }
                file.delete()
            }
            if (title.isBlank() && MediaIslandController.title.isNotBlank()) {
                title = MediaIslandController.title
                artist = MediaIslandController.artist
                via = "данные плеера"
            }
            if (title.isBlank()) {
                IslandAi.ui {
                    IslandBus.post(IslandItem(ID, Kind.TRACKID).apply {
                        this.title = "Не распознал"
                        subtitle = "Попробуйте ближе к источнику звука"
                        body = "Для распознавания нужен ключ AudD (Настройки → Динамический остров → Что играет)."
                        ttlMs = 9000L
                        actions = listOf(IslandAction("Повторить", Tone.ACCENT) { identify(app) })
                    })
                }
                return@launch
            }
            val t = title
            val a = artist
            if (IslandPrefs.b("idSave")) TrackHistory.add(app, t, a, link)
            IslandAi.ui {
                IslandBus.post(IslandItem(ID, Kind.TRACKID).apply {
                    this.title = t
                    subtitle = a
                    body = (if (album.isNotBlank()) "Альбом: $album\n" else "") + "Источник: $via"
                    ttlMs = 25_000L
                    actions = listOf(
                        IslandAction("Открыть", Tone.ACCENT) {
                            val url = link.ifBlank {
                                "https://www.google.com/search?q=" + URLEncoder.encode("$a $t", "UTF-8")
                            }
                            try {
                                app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Exception) {
                            }
                        },
                        IslandAction("Текст", Tone.NEUTRAL, dismissAfter = false) { lyrics(app, a, t) }
                    )
                })
            }
            if (IslandPrefs.b("idLyrics")) lyrics(app, a, t)
        }
    }

    private fun lyrics(app: JarvisApp, artist: String, title: String) {
        IslandAi.launch {
            val ly = try {
                LyricsRepository.fetch(artist, title)
            } catch (_: Exception) {
                null
            }
            val text = ly?.lines?.map { it.text }?.filter { it.isNotBlank() }?.take(40)?.joinToString("\n")
            IslandAi.ui {
                if (text.isNullOrBlank()) IslandApi.note("Текст", "Синхронный текст не найден.")
                else IslandApi.answer(app, text, title, artist)
            }
        }
    }

    private suspend fun record(app: JarvisApp, sec: Int): File? {
        val prev = ListenHub.paused
        ListenHub.paused = true
        var r: MediaRecorder? = null
        return try {
            val f = File(File(app.cacheDir, "hooks").apply { mkdirs() }, "id_" + System.currentTimeMillis() + ".m4a")
            r = newRecorder(app)
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            delay(sec * 1000L)
            r.stop()
            f
        } catch (_: Exception) {
            null
        } finally {
            try {
                r?.release()
            } catch (_: Exception) {
            }
            ListenHub.paused = prev
        }
    }

    private fun audd(file: File, token: String): JSONObject {
        val boundary = "----birfort" + System.currentTimeMillis()
        val conn = URL("https://api.audd.io/").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 10_000
        conn.readTimeout = 25_000
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        DataOutputStream(conn.outputStream).use { o ->
            fun field(name: String, value: String) {
                o.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
            }
            if (token.isNotBlank()) field("api_token", token)
            field("return", "apple_music,spotify")
            o.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"clip.m4a\"\r\nContent-Type: audio/mp4\r\n\r\n")
            o.write(file.readBytes())
            o.writeBytes("\r\n--$boundary--\r\n")
        }
        val code = conn.responseCode
        val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        val json = JSONObject(raw)
        return json.optJSONObject("result") ?: throw IllegalStateException("no result")
    }
}
