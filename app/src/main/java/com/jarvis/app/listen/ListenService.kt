package com.jarvis.app.listen

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.jarvis.app.JarvisApp
import com.jarvis.app.data.AppForeground
import com.jarvis.app.notify.Notifier
import com.jarvis.app.voice.LocalParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import kotlin.math.sqrt

class ListenService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    @Volatile private var paused = false
    @Volatile private var stopLoop = false
    private var speech: SpeechRecognizer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        acquireAwake()
        when (intent?.action) {
            ACTION_PAUSE -> {
                paused = true
                ListenHub.paused = true
                ListenHub.status = "Пауза"
                // запасной режим: его распознаватель тоже должен отпустить микрофон
                runCatching { speech?.cancel() }
                refresh()
                return START_STICKY
            }
            ACTION_RESUME -> {
                paused = false
                ListenHub.paused = false
                ListenHub.status = "Микрофон слушает"
                if (speech != null) Handler(Looper.getMainLooper()).postDelayed({ listenOnce() }, 400)
                refresh()
                return START_STICKY
            }
            ACTION_STOP -> {
                shutdown()
                return START_NOT_STICKY
            }
        }
        val notification = com.jarvis.app.v8.ForegroundCenter.build(this)
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(com.jarvis.app.v8.ForegroundCenter.ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(com.jarvis.app.v8.ForegroundCenter.ID, notification)
            }
        } catch (e: Exception) {
            ListenHub.running = false
            ListenHub.status = "Служба не стартовала: ${e.message ?: "запрет системы"}"
            stopSelf()
            return START_NOT_STICKY
        }
        ListenHub.running = true
        ListenHub.paused = false
        com.jarvis.app.v8.ForegroundCenter.refresh(this)
        ListenHub.status = "Микрофон слушает"
        if (job?.isActive != true) {
            stopLoop = false
            job = scope.launch {
                val dir = ModelStore.modelDir(this@ListenService)
                if (dir != null) {
                    ListenHub.engine = "Vosk, офлайн"
                    ListenHub.modelReady = true
                    try {
                        voskLoop(dir.absolutePath)
                    } catch (e: Exception) {
                        ListenHub.engine = "SpeechRecognizer, запасной"
                        ListenHub.modelNote = "Vosk не запустился (${e.message ?: "ошибка"}). Запасной режим хуже по батарее и чаще требует интернет."
                        speechLoop()
                    }
                } else {
                    ListenHub.modelReady = false
                    ListenHub.engine = "SpeechRecognizer, запасной"
                    ListenHub.modelNote = ModelStore.note.value
                    speechLoop()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseAwake()
        stopLoop = true
        job?.cancel()
        ListenHub.running = false
        ListenHub.paused = false
        ListenHub.status = "Фон выключен"
        Handler(Looper.getMainLooper()).post {
            try {
                speech?.destroy()
            } catch (_: Exception) {
            }
            speech = null
        }
        super.onDestroy()
    }

    private var wakeLock: android.os.PowerManager.WakeLock? = null

    private fun acquireAwake() {
        try {
            if (!(application as JarvisApp).prefs.keepAwake()) return
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
            val lock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "birfort:listen")
            lock.setReferenceCounted(false)
            lock.acquire()
            wakeLock = lock
        } catch (_: Exception) {
        }
    }

    private fun releaseAwake() {
        try {
            val lock = wakeLock
            if (lock != null && lock.isHeld) lock.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun refresh() {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        try {
            manager?.notify(com.jarvis.app.v8.ForegroundCenter.ID, com.jarvis.app.v8.ForegroundCenter.build(this))
        } catch (_: Exception) {
        }
    }

    private fun shutdown() {
        releaseAwake()
        stopLoop = true
        job?.cancel()
        ListenHub.running = false
        ListenHub.status = "Фон выключен"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        // если Остров или Бип ещё работают, общее уведомление остаётся на месте
        com.jarvis.app.v8.ForegroundCenter.refresh(applicationContext)
    }

    private suspend fun voskLoop(path: String) {
        val model = Model(path)
        val recognizer = Recognizer(model, 16000f)
        val wakeRec: Recognizer? = try {
            Recognizer(model, 16000f, "[\"джарвис\", \"бирфорт\", \"стоп\", \"хватит\", \"[unk]\"]")
        } catch (_: Throwable) {
            null
        }
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            min.coerceAtLeast(3200) * 2
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            wakeRec?.close()
            recognizer.close()
            model.close()
            throw IllegalStateException("микрофон не открылся")
        }
        rec.startRecording()
        val buf = ByteArray(min.coerceAtLeast(3200))
        var lastFired = ""
        var lastWakeAt = 0L
        var badReads = 0
        val app = application as JarvisApp
        try {
            while (!stopLoop && scope.isActive) {
                if (paused || inCall()) {
                    ListenHub.status = if (paused) "Пауза" else "Идёт звонок"
                    recognizer.reset()
                    wakeRec?.reset()
                    // на паузе отдаём микрофон другим распознавателям
                    if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) runCatching { rec.stop() }
                    delay(300)
                    continue
                }
                ListenHub.status = "Микрофон слушает"
                if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) runCatching { rec.startRecording() }
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) {
                    badReads += 1
                    if (badReads == 25) {
                        try {
                            rec.stop()
                        } catch (_: Exception) {
                        }
                        try {
                            rec.startRecording()
                        } catch (_: Exception) {
                        }
                    }
                    if (badReads > 80) throw IllegalStateException("микрофон перестал отдавать звук")
                    delay(25)
                    continue
                }
                badReads = 0
                ListenHub.lastAudioAt = System.currentTimeMillis()
                app.center.setLevel(level(buf, n))
                val speaking = app.tts.speaking
                if (wakeRec != null) {
                    val wText = if (wakeRec.acceptWaveForm(buf, n)) {
                        JSONObject(wakeRec.result).optString("text")
                    } else {
                        JSONObject(wakeRec.partialResult).optString("partial")
                    }
                    val hit = wText.split(" ").firstOrNull { it == "джарвис" || it == "бирфорт" || it == "стоп" || it == "хватит" }
                    val now = System.currentTimeMillis()
                    if (hit != null && now - lastWakeAt > 2500L) {
                        lastWakeAt = now
                        ListenHub.heard = hit
                        if (speaking) app.tts.stop()
                        if (hit == "джарвис" || hit == "бирфорт") app.center.onHeard(hit)
                        wakeRec.reset()
                    }
                }
                if (speaking) {
                    recognizer.reset()
                    continue
                }
                val wakes = app.prefs.personalWakes()
                if (recognizer.acceptWaveForm(buf, n)) {
                    val text = JSONObject(recognizer.result).optString("text")
                    if (text.isNotBlank()) ListenHub.heard = text
                    val bare = text.trim() == "джарвис" || text.trim() == "бирфорт"
                    if (text.isNotBlank() && text != lastFired && !(bare && System.currentTimeMillis() - lastWakeAt < 4000L)) {
                        lastFired = ""
                        app.center.onHeard(text)
                    }
                } else {
                    val partial = JSONObject(recognizer.partialResult).optString("partial")
                    if (partial.isNotBlank()) {
                        ListenHub.heard = partial
                        com.jarvis.app.island.IslandBus.voicePartial(partial)
                    }
                    if (partial.isNotBlank() && partial != lastFired) {
                        val parsed = com.jarvis.app.voice.LocalParser.parse(partial, wakes)
                        if (parsed != null && parsed.isNotEmpty()) {
                            lastFired = partial
                            app.center.onHeard(partial)
                            recognizer.reset()
                        }
                    }
                }
            }
        } finally {
            try {
                rec.stop()
            } catch (_: Exception) {
            }
            rec.release()
            wakeRec?.close()
            recognizer.close()
            model.close()
            app.center.setLevel(0f)
        }
    }

    private suspend fun speechLoop() {
        val started = kotlinx.coroutines.CompletableDeferred<Boolean>()
        Handler(Looper.getMainLooper()).post {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                ListenHub.status = "На телефоне нет службы распознавания речи."
                started.complete(false)
                return@post
            }
            speech = SpeechRecognizer.createSpeechRecognizer(this)
            speech?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    (application as JarvisApp).center.setLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onError(error: Int) {
                    if (!stopLoop && !paused && !inCall()) {
                        Handler(Looper.getMainLooper()).postDelayed({ listenOnce() }, 400)
                    }
                }
                override fun onResults(results: android.os.Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) (application as JarvisApp).center.onHeard(text)
                    if (!stopLoop && !paused && !inCall()) listenOnce()
                }
                override fun onPartialResults(partialResults: android.os.Bundle?) {
                    val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) com.jarvis.app.island.IslandBus.voicePartial(text)
                    val wakes = (application as JarvisApp).prefs.personalWakes()
                    val parsed = LocalParser.parse(text, wakes)
                    if (text.isNotBlank() && parsed != null && parsed.isNotEmpty()) {
                        (application as JarvisApp).center.onHeard(text)
                    }
                }
                override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit
            })
            listenOnce()
            started.complete(true)
        }
        if (!started.await()) return
        while (!stopLoop && scope.isActive) {
            if (inCall()) {
                ListenHub.status = "Пауза: звонок"
                Handler(Looper.getMainLooper()).post {
                    try {
                        speech?.cancel()
                    } catch (_: Exception) {
                    }
                }
            } else if (!paused && ListenHub.status.startsWith("Пауза")) {
                ListenHub.status = "Микрофон слушает"
                Handler(Looper.getMainLooper()).post { listenOnce() }
            }
            delay(500)
        }
    }

    private fun listenOnce() {
        if (stopLoop || paused || inCall()) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            speech?.startListening(intent)
        } catch (_: Exception) {
        }
    }

    private fun inCall(): Boolean {
        val am = getSystemService(AudioManager::class.java) ?: return false
        return am.mode == AudioManager.MODE_IN_CALL ||
            am.mode == AudioManager.MODE_IN_COMMUNICATION ||
            am.mode == AudioManager.MODE_RINGTONE
    }

    private fun level(buf: ByteArray, n: Int): Float {
        var sum = 0.0
        var i = 0
        var count = 0
        while (i + 1 < n) {
            val sample = (buf[i].toInt() and 0xff) or (buf[i + 1].toInt() shl 8)
            val v = sample.toShort().toInt()
            sum += v * v
            count++
            i += 2
        }
        if (count == 0) return 0f
        return (sqrt(sum / count) / 8000.0).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        const val ACTION_PAUSE = "com.jarvis.app.LISTEN_PAUSE"
        const val ACTION_RESUME = "com.jarvis.app.LISTEN_RESUME"
        const val ACTION_STOP = "com.jarvis.app.LISTEN_STOP"

        fun start(context: Context): String? {
            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return "Нет разрешения на микрофон."
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return "Разрешите уведомления: без них нельзя честно показать, что микрофон слушает."
            }
            if (!AppForeground.isForeground && !ListenHub.running) {
                return "Фоновый микрофон включается только с открытого экрана Jarvis. Из фона и после перезагрузки сам не стартую."
            }
            return try {
                val intent = Intent(context, ListenService::class.java)
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
                null
            } catch (e: Exception) {
                "Система не дала включить службу: ${e.message ?: e.javaClass.simpleName}"
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ListenService::class.java).setAction(ACTION_STOP))
        }
    }
}
