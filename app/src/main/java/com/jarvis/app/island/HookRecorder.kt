package com.jarvis.app.island

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import com.jarvis.app.JarvisApp
import com.jarvis.app.listen.ListenHub
import com.jarvis.app.ui.MusicHub
import java.io.File

/** Карманный диктофон идей: запись в cacheDir/hooks/, живая волна в капсуле, потом рифмы ИИ и MusicGen. */
object HookRecorder {
    private var rec: MediaRecorder? = null
    private var out: File? = null
    private var startedAt = 0L
    private var prevPaused = false
    @Volatile var recording: Boolean = false
        private set

    fun level(): Float = try {
        ((rec?.maxAmplitude ?: 0) / 20000f).coerceIn(0f, 1f)
    } catch (_: Exception) {
        0f
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(app: JarvisApp): MediaRecorder =
        if (Build.VERSION.SDK_INT >= 31) MediaRecorder(app) else MediaRecorder()

    fun start(app: JarvisApp) {
        if (recording) return
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            IslandApi.note("Диктофон", "Нужно разрешение на микрофон: карточка острова на главном экране.")
            return
        }
        try {
            prevPaused = ListenHub.paused
            ListenHub.paused = true
            val dir = File(app.cacheDir, "hooks").apply { mkdirs() }
            val f = File(dir, "hook_" + System.currentTimeMillis() + ".m4a")
            val r = newRecorder(app)
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            rec = r
            out = f
            startedAt = SystemClock.elapsedRealtime()
            recording = true
            IslandBus.post(IslandItem("hook", Kind.HOOK).apply {
                title = "Запись хука"
                subtitle = "Говорите или напевайте"
                whenMs = System.currentTimeMillis()
                actions = listOf(IslandAction("Стоп", Tone.DANGER, dismissAfter = false) { stop(app) })
            })
        } catch (e: Exception) {
            cleanup()
            IslandApi.note("Диктофон", "Микрофон занят или недоступен. " + (e.message ?: ""))
        }
    }

    private fun cleanup() {
        try {
            rec?.release()
        } catch (_: Exception) {
        }
        rec = null
        recording = false
        ListenHub.paused = prevPaused
    }

    fun stop(app: JarvisApp) {
        if (!recording) return
        val f = out
        val seconds = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
        try {
            rec?.stop()
        } catch (_: Exception) {
        }
        cleanup()
        IslandBus.remove("hook")
        if (f == null || !f.exists() || seconds < 1) {
            IslandApi.note("Диктофон", "Запись слишком короткая.")
            return
        }
        IslandBus.post(IslandItem("hook_done", Kind.ANSWER).apply {
            title = "Хук записан"
            subtitle = "%d:%02d".format(seconds / 60, seconds % 60)
            body = "Файл сохранён: " + f.name + "\nЧто делаем дальше?"
            ttlMs = 40_000L
            actions = listOf(
                IslandAction("Рифмы / текст ИИ", Tone.ACCENT, dismissAfter = false) { rhymes(app) },
                IslandAction("В MusicGen", Tone.NEUTRAL, dismissAfter = false) { toMusic(app) }
            )
        })
    }

    private fun rhymes(app: JarvisApp) {
        if (!IslandAi.hasKey(app)) {
            IslandApi.note("ИИ", "Вставьте API-ключ в настройках приложения.")
            return
        }
        IslandInput.request(app, "Идея хука", "Тема, настроение или первая строка") { idea ->
            IslandApi.note("ИИ", "Пишу рифмы…", 3000L)
            IslandAi.launch {
                val text = IslandAi.ask(
                    app,
                    "Ты автор песен. По идее хука дай: 1) припев 8 строк, 2) 10 удачных рифм к ключевым словам, 3) 3 варианта названия. Коротко, на языке идеи.",
                    idea, 700
                )
                IslandAi.ui { IslandApi.answer(app, text, "Рифмы и текст", "ИИ") }
            }
        }
    }

    private fun toMusic(app: JarvisApp) {
        IslandInput.request(app, "Описание трека", "Жанр, настроение, тема") { idea ->
            MusicHub.generate(app, idea, "Хук", app.prefs.musicModel())
            IslandApi.note("MusicGen", "Генерация запущена. Результат появится в разделе «Музыка».", 6000L)
        }
    }
}
