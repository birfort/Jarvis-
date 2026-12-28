package com.jarvis.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.LlmException
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

private const val QUEUE_PREFIX = "jq-"

class JarvisTts(context: Context) : TextToSpeech.OnInitListener {
    private val app = context.applicationContext as JarvisApp
    private val tts = TextToSpeech(context.applicationContext, this)
    private val pending = ArrayDeque<Speech>()
    @Volatile private var ready = false
    @Volatile private var initFailed = false
    @Volatile private var russian = false
    @Volatile var onStart: (() -> Unit)? = null
    @Volatile var onDone: (() -> Unit)? = null
    /** Один раз, когда доиграла последняя фраза из [enqueueSentence]. После [stop] не вызывается. */
    @Volatile var onQueueEmpty: (() -> Unit)? = null
    private val queueLock = Any()
    private val queueCount = AtomicInteger(0)
    private val queueEpoch = AtomicInteger(0)
    private var player: MediaPlayer? = null
    @Volatile private var pcmTrack: android.media.AudioTrack? = null
    @Volatile private var gemFailUntil = 0L
    @Volatile private var edgeFailUntil = 0L
    @Volatile private var elevenFailUntil = 0L
    // облачная очередь живого диалога: синтез следующей фразы идёт, пока играет текущая
    private val cloudSynth = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val cloudPlay = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val cloudPending = AtomicInteger(0)
    @Volatile private var mp3Latch: java.util.concurrent.CountDownLatch? = null
    private val edge by lazy { EdgeTtsPlayer(app) }
    @Volatile var lastCloudError: String = ""
    @Volatile var speaking: Boolean = false
    @Volatile var lastEngine: String = "system"
    private val pcmCache = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > 16
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            initFailed = true
            // колбэк может прийти прямо из конструктора, когда поля ниже ещё не созданы
            android.os.Handler(android.os.Looper.getMainLooper()).post { dropPendingQueue() }
            return
        }
        val code = tts.setLanguage(Locale.forLanguageTag("ru-RU"))
        russian = code != TextToSpeech.LANG_MISSING_DATA && code != TextToSpeech.LANG_NOT_SUPPORTED
        if (!russian) tts.language = Locale.getDefault()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                speaking = true
                onStart?.invoke()
            }

            override fun onDone(utteranceId: String?) {
                utteranceEnded(utteranceId)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (utteranceId?.startsWith(QUEUE_PREFIX) == true) utteranceEnded(utteranceId)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceEnded(utteranceId)
            }
        })
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        ready = true
        applyStyle()
        val copy = synchronized(pending) { pending.toList().also { pending.clear() } }
        copy.forEach { speakNow(it) }
    }

    fun speak(text: String, priority: Int = 1) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        // перебивающая фраза выбрасывает очередь, её счётчик больше не актуален
        if (priority >= 2) {
            resetQueue()
            if (edge.hasPending()) edge.stop()
            if (cloudPending.get() > 0) {
                stopPcm()
                stopPlayer()
            }
        }
        val item = Speech(clean, priority)
        if (!ready) {
            synchronized(pending) {
                if (pending.size >= 4) pending.removeFirst()
                pending.addLast(item)
            }
            return
        }
        val key = app.secure.elevenKey()
        val voiceId = app.prefs.elevenVoice()
        if (key.isNotBlank() && voiceId.isNotBlank()) {
            Thread {
                try {
                    val bytes = ElevenLabs.synthesize(key, voiceId, clean.take(800))
                    lastCloudError = ""
                    playMp3(bytes, priority)
                } catch (e: Exception) {
                    lastCloudError = e.message ?: "ElevenLabs: ошибка голоса"
                    speakNow(item)
                }
            }.start()
            return
        }
        if (app.v6.edgeEnabled() && System.currentTimeMillis() >= edgeFailUntil) {
            if (priority >= 2) {
                try {
                    tts.stop()
                } catch (_: Exception) {
                }
            }
            edge.enqueue(
                clean, priority,
                onStart = {
                    speaking = true
                    lastEngine = "edge"
                    lastCloudError = ""
                    this.onStart?.invoke()
                },
                onEnd = {
                    speaking = false
                    this.onDone?.invoke()
                },
                onFail = { msg ->
                    lastCloudError = msg
                    banEdge(msg)
                    speakNow(item)
                }
            )
            return
        }
        val engine = app.prefs.voiceEngine()
        val gKey = geminiKey()
        if (engine != "system" && gKey.isNotBlank() && System.currentTimeMillis() >= gemFailUntil) {
            val model = app.prefs.gemModel()
            val voice = app.prefs.gemVoice()
            val style = app.prefs.gemStyle()
            Thread {
                try {
                    val cacheKey = model + "|" + voice + "|" + style + "|" + clean
                    val cached = synchronized(pcmCache) { pcmCache[cacheKey] }
                    val pcm = cached ?: GeminiTts.synthesize(gKey, model, voice, style, clean.take(700))
                    if (cached == null && clean.length <= 80) synchronized(pcmCache) { pcmCache[cacheKey] = pcm }
                    lastCloudError = ""
                    playPcm(pcm, priority)
                } catch (e: Exception) {
                    lastCloudError = e.message ?: "ошибка голоса"
                    banGemini(e)
                    lastEngine = "system"
                    speakNow(item)
                }
            }.start()
            return
        }
        speakNow(item)
    }

    /**
     * Фраза в конец очереди живого диалога: не перебивает то, что уже звучит.
     * Приоритет: ElevenLabs → Gemini → Edge → системный голос.
     */
    fun enqueueSentence(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val epoch: Int
        synchronized(queueLock) {
            epoch = queueEpoch.get()
            queueCount.incrementAndGet()
        }
        val item = Speech(clean, 1, epoch)
        // пока в каком-то конвейере есть фразы, новые идут туда же, иначе голоса наложатся
        if (!edge.hasPending() && (cloudPending.get() > 0 || elevenReady() || geminiReady())) {
            enqueueCloud(item, epoch)
            return
        }
        if (app.v6.edgeEnabled() && (System.currentTimeMillis() >= edgeFailUntil || edge.hasPending())) {
            edge.enqueue(
                clean, 1,
                onStart = {
                    lastEngine = "edge"
                    lastCloudError = ""
                    markStarted()
                },
                onEnd = { finishSentence(epoch) },
                onFail = { msg ->
                    banEdge(msg)
                    if (epoch == queueEpoch.get()) speakSystem(item)
                },
                busy = { tts.isSpeaking }
            )
            return
        }
        speakSystem(item)
    }

    private fun speakSystem(item: Speech) {
        if (!ready && !initFailed) {
            synchronized(pending) { pending.addLast(item) }
        } else {
            speakNow(item)
        }
    }

    private fun markStarted() {
        val first = !speaking
        speaking = true
        if (first) onStart?.invoke()
    }

    private fun banEdge(message: String) {
        lastCloudError = message
        lastEngine = "system"
        // 403 — это отказ сервера, а не сбой сети: не тратим секунды на каждую фразу
        val pause = if (message.contains("403")) 10 * 60_000L else 15_000L
        edgeFailUntil = maxOf(edgeFailUntil, System.currentTimeMillis() + pause)
    }

    private fun elevenReady(): Boolean =
        app.secure.elevenKey().isNotBlank() && app.prefs.elevenVoice().isNotBlank() &&
            System.currentTimeMillis() >= elevenFailUntil

    private fun geminiReady(): Boolean =
        app.prefs.voiceEngine() != "system" && geminiKey().isNotBlank() && System.currentTimeMillis() >= gemFailUntil

    private fun banGemini(e: Exception) {
        lastCloudError = e.message ?: "Gemini: ошибка голоса"
        val quota = lastCloudError.contains("429") || lastCloudError.contains("квот")
        gemFailUntil = System.currentTimeMillis() + (if (quota) 60 * 60_000L else 5 * 60_000L)
    }

    private class Clip(val engine: String, val mp3: ByteArray? = null, val pcm: ByteArray? = null, val edge: AudioDecode.Pcm? = null)

    private fun synthCloud(text: String): Clip? {
        if (elevenReady()) {
            try {
                return Clip("eleven", mp3 = ElevenLabs.synthesize(app.secure.elevenKey(), app.prefs.elevenVoice(), text.take(800)))
            } catch (e: Exception) {
                lastCloudError = e.message ?: "ElevenLabs: ошибка голоса"
                elevenFailUntil = System.currentTimeMillis() + 60_000L
            }
        }
        if (geminiReady()) {
            try {
                val pcm = GeminiTts.synthesize(geminiKey(), app.prefs.gemModel(), app.prefs.gemVoice(), app.prefs.gemStyle(), text.take(700))
                return Clip("gemini", pcm = pcm)
            } catch (e: Exception) {
                banGemini(e)
            }
        }
        if (app.v6.edgeEnabled() && System.currentTimeMillis() >= edgeFailUntil) {
            try {
                return Clip("edge", edge = edge.synth(text))
            } catch (e: Exception) {
                banEdge(e.message ?: "Edge-голос: ошибка")
            }
        }
        return null
    }

    private fun enqueueCloud(item: Speech, epoch: Int) {
        cloudPending.incrementAndGet()
        cloudSynth.execute {
            val clip = if (epoch == queueEpoch.get()) {
                try {
                    synthCloud(item.text)
                } catch (e: Exception) {
                    lastCloudError = e.message ?: "ошибка голоса"
                    null
                }
            } else {
                null
            }
            cloudPlay.execute { playClip(clip, item, epoch) }
        }
    }

    private fun playClip(clip: Clip?, item: Speech, epoch: Int) {
        var handedToSystem = false
        try {
            if (epoch != queueEpoch.get()) return
            // хвост системного голоса от прошлой фразы
            waitSystemSilence(epoch)
            if (clip == null) {
                handedToSystem = true
                speakSystem(item)
                Thread.sleep(400)
                waitSystemSilence(epoch)
                return
            }
            // Edge после сбоя ElevenLabs или Gemini: причину сбоя оставляем видимой
            val keepError = lastCloudError.isNotBlank() && clip.engine == "edge"
            lastEngine = clip.engine
            if (!keepError) lastCloudError = ""
            when {
                clip.mp3 != null -> playMp3(clip.mp3, 1, epoch)
                clip.pcm != null -> playPcm(clip.pcm, 1, epoch)
                clip.edge != null -> playPcm(clip.edge.data, 1, epoch, clip.edge.sampleRate, clip.edge.channels)
            }
        } catch (e: Exception) {
            lastCloudError = e.message ?: "ошибка воспроизведения"
            if (epoch == queueEpoch.get()) {
                handedToSystem = true
                speakSystem(item)
            }
        } finally {
            cloudPending.decrementAndGet()
            // системный голос сам закроет фразу через колбэк utterance
            if (!handedToSystem) finishSentence(epoch)
        }
    }

    private fun waitSystemSilence(epoch: Int) {
        val deadline = System.currentTimeMillis() + 20_000L
        while (epoch == queueEpoch.get() && ready && tts.isSpeaking && System.currentTimeMillis() < deadline) Thread.sleep(50)
    }

    private fun dropPendingQueue() {
        val copy = synchronized(pending) { pending.toList().also { pending.clear() } }
        copy.forEach { item -> item.epoch?.let { finishSentence(it) } }
    }

    fun isSpeakingOrQueued(): Boolean =
        speaking || queueCount.get() > 0 || synchronized(pending) { !pending.isEmpty() }

    private fun utteranceEnded(utteranceId: String?) {
        if (utteranceId?.startsWith(QUEUE_PREFIX) == true) {
            utteranceId.split('-').getOrNull(1)?.toIntOrNull()?.let { finishSentence(it) }
        } else {
            speaking = false
            onDone?.invoke()
        }
    }

    private fun finishSentence(epoch: Int) {
        synchronized(queueLock) {
            if (epoch != queueEpoch.get() || queueCount.get() <= 0) return
            if (queueCount.decrementAndGet() > 0) return
            speaking = false
        }
        onDone?.invoke()
        onQueueEmpty?.invoke()
    }

    private fun resetQueue() {
        synchronized(queueLock) {
            queueEpoch.incrementAndGet()
            queueCount.set(0)
        }
    }

    fun stop() {
        resetQueue()
        speaking = false
        edge.stop()
        stopPcm()
        try {
            tts.stop()
        } catch (_: Exception) {
        }
        stopPlayer()
        synchronized(pending) { pending.clear() }
        speaking = false
        onDone?.invoke()
    }

    private fun stopPlayer() {
        val p = player
        player = null
        if (p != null) {
            try {
                p.stop()
            } catch (_: Exception) {
            }
            try {
                p.release()
            } catch (_: Exception) {
            }
        }
        mp3Latch?.countDown()
    }

    fun preview() {
        speak("Системы готовы. Это проверка голоса, микрофон сейчас не записывается.")
    }

    fun applyStyle() {
        if (!ready) return
        val preset = presetOf(app.prefs.voicePreset())
        val rate = app.prefs.speechRate().takeIf { it > 0f } ?: preset.first
        val pitch = app.prefs.pitch().takeIf { it > 0f } ?: preset.second
        try {
            tts.setSpeechRate(rate)
            tts.setPitch(pitch)
            val wanted = app.prefs.voiceName()
            if (wanted.isNotBlank()) {
                tts.voices?.firstOrNull { it.name == wanted }?.let { tts.voice = it }
            }
        } catch (_: Exception) {
        }
    }

    fun russianVoices(): List<String> {
        if (!ready) return emptyList()
        val voices: Set<Voice> = try {
            tts.voices ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
        return voices
            .filter { it.locale?.language == "ru" }
            .sortedBy { it.name }
            .map { voice ->
                val net = if (voice.isNetworkConnectionRequired) " · сеть" else ""
                voice.name + net
            }
    }

    fun calmCandidate(): String? {
        if (!ready) return null
        val voices = try {
            tts.voices
        } catch (_: Exception) {
            null
        } ?: return null
        fun score(v: android.speech.tts.Voice): Int {
            val lang = v.locale?.language ?: return 80
            val n = v.name.lowercase()
            var s = 40
            if (lang == "ru") s -= 18 else if (lang == "en") s -= 6 else return 80
            if (n.contains("female") || n.contains("ruf") || n.contains("-f")) s += 14
            if (n.contains("male") || n.contains("rdm") || n.contains("en-gb") || n.contains("en_gb")) s -= 12
            if (v.isNetworkConnectionRequired) s -= 2
            return s
        }
        return voices.filter { score(it) < 36 }.minByOrNull { score(it) }?.name
    }

    fun status(): String {
        if (!ready) return "Голос ещё инициализируется."
        val engine = try {
            tts.defaultEngine ?: "системный"
        } catch (_: Exception) {
            "системный"
        }
        val count = russianVoices().size
        val base = if (russian) "Русский голос есть. Движок: $engine. Русских голосов в списке: $count."
        else "Русский голос в системе не установлен — озвучка пойдёт языком по умолчанию. Движок: $engine."
        val cloud = if (app.secure.hasEleven() && app.prefs.elevenVoice().isNotBlank()) {
            " Выбран облачный голос ElevenLabs: при ошибке сети вернусь на системный."
        } else {
            " Набор реальных голосов зависит от движка (Google, Samsung и другие). Это не отдельный голос из фильма."
        }
        return base + cloud
    }

    fun shutdown() {
        stop()
        try {
            tts.shutdown()
        } catch (_: Exception) {
        }
    }

    private fun speakNow(item: Speech) {
        try {
            applyStyle()
            val mode = if (item.priority >= 2) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val params = Bundle()
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f)
            val epoch = item.epoch
            val id = if (epoch == null) "jarvis-${System.nanoTime()}" else "$QUEUE_PREFIX$epoch-${System.nanoTime()}"
            lastEngine = "system"
            val result = tts.speak(item.text, mode, params, id)
            if (epoch != null && result != TextToSpeech.SUCCESS) finishSentence(epoch)
        } catch (_: Exception) {
            item.epoch?.let { finishSentence(it) }
        }
    }

    /** [epoch] задан у фраз живой очереди: тогда вызов блокирующий, а фразу закрывает вызывающий код. */
    private fun playMp3(bytes: ByteArray, priority: Int, epoch: Int? = null) {
        lastEngine = "eleven"
        val file = File(app.cacheDir, "eleven-" + System.nanoTime() + ".mp3")
        file.writeBytes(bytes)
        if (priority >= 2) {
            try {
                tts.stop()
            } catch (_: Exception) {
            }
        }
        val latch = java.util.concurrent.CountDownLatch(1)
        val mp = MediaPlayer()
        fun done() {
            file.delete()
            if (player === mp) {
                player = null
                try {
                    mp.release()
                } catch (_: Exception) {
                }
            }
            if (epoch == null) {
                speaking = false
                onDone?.invoke()
            }
            latch.countDown()
        }
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { done() }
            mp.setOnErrorListener { _, _, _ ->
                lastCloudError = "ElevenLabs: не удалось проиграть аудио"
                done()
                true
            }
            mp.prepare()
            synchronized(queueLock) {
                if (epoch != null && epoch != queueEpoch.get()) {
                    mp.release()
                    file.delete()
                    return
                }
                player = mp
                mp3Latch = latch
                if (epoch == null) {
                    speaking = true
                    onStart?.invoke()
                } else {
                    markStarted()
                }
                mp.start()
            }
        } catch (e: Exception) {
            if (player === mp) player = null
            mp.release()
            file.delete()
            throw e
        }
        if (epoch != null) {
            // looper для колбэков есть не у всех потоков: ждём с запасом и следим за отменой
            val deadline = System.currentTimeMillis() + 60_000L
            while (epoch == queueEpoch.get() && player === mp && System.currentTimeMillis() < deadline) {
                if (latch.await(100, java.util.concurrent.TimeUnit.MILLISECONDS)) break
            }
            if (player === mp) stopPlayer()
            file.delete()
        }
    }

    private fun geminiKey(): String {
        return try {
            if (app.secure.provider() == com.jarvis.app.model.LlmProvider.GEMINI) {
                app.secure.apiKey()
            } else if (app.prefs.imageProvider() == "gemini") {
                app.secure.imageKey()
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun stopPcm() {
        val t = pcmTrack
        pcmTrack = null
        if (t != null) {
            try {
                t.stop()
            } catch (_: Exception) {
            }
            try {
                t.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun playPcm(
        pcm: ByteArray,
        priority: Int,
        epoch: Int? = null,
        sampleRate: Int = GeminiTts.SAMPLE_RATE,
        channels: Int = 1
    ) {
        if (pcm.isEmpty()) throw LlmException("Голос вернул пустое аудио.")
        if (epoch == null) lastEngine = "gemini"
        if (priority >= 2) {
            try {
                tts.stop()
            } catch (_: Exception) {
            }
        }
        stopPcm()
        val frames = pcm.size / (2 * channels)
        val track = android.media.AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                android.media.AudioFormat.Builder()
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(if (channels == 1) android.media.AudioFormat.CHANNEL_OUT_MONO else android.media.AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size)
            .setTransferMode(android.media.AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        synchronized(queueLock) {
            if (epoch != null && epoch != queueEpoch.get()) {
                track.release()
                return
            }
            pcmTrack = track
            if (epoch == null) {
                speaking = true
                onStart?.invoke()
            } else {
                markStarted()
            }
            track.play()
        }
        val deadline = System.currentTimeMillis() + frames * 1000L / sampleRate + 1500L
        try {
            while (pcmTrack === track && System.currentTimeMillis() < deadline && track.playbackHeadPosition < frames) {
                Thread.sleep(40)
            }
        } catch (_: Exception) {
        }
        if (pcmTrack === track) {
            pcmTrack = null
            try {
                track.stop()
            } catch (_: Exception) {
            }
            try {
                track.release()
            } catch (_: Exception) {
            }
            if (epoch == null) {
                speaking = false
                onDone?.invoke()
            }
        }
    }

    /** [epoch] задан только у фраз живой очереди. */
    private data class Speech(val text: String, val priority: Int, val epoch: Int? = null)
}

fun presetOf(name: String): Pair<Float, Float> = when (name) {
    "birfort" -> 1.05f to 1.0f
    "classic" -> 0.92f to 0.94f
    "friendly" -> 1.02f to 1.04f
    "robot" -> 0.86f to 0.72f
    else -> 0.98f to 1.0f
}

object ElevenLabs {
    fun voices(key: String): List<Pair<String, String>> {
        val result = call("https://api.elevenlabs.io/v1/voices", key, null)
        if (result.first == 401 || result.first == 403) throw LlmException("Ключ ElevenLabs отклонён.")
        if (result.first !in 200..299) throw LlmException("ElevenLabs не отдал список голосов (${result.first}).")
        val arr = JSONObject(result.second).optJSONArray("voices") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("voice_id")
                val name = o.optString("name")
                if (id.isNotBlank()) add(id to name.ifBlank { id })
            }
        }
    }

    fun synthesize(key: String, voiceId: String, text: String): ByteArray {
        val body = JSONObject().put("text", text).put("model_id", "eleven_multilingual_v2").toString()
        val url = URL("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("xi-api-key", key)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "audio/mpeg")
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw LlmException("ElevenLabs не озвучил (${code}). Перехожу на системный голос.")
            }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun call(url: String, key: String, body: String?): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = if (body == null) "GET" else "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("xi-api-key", key)
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }
}

fun speechErrorText(code: Int): String {
    return when (code) {
        android.speech.SpeechRecognizer.ERROR_AUDIO -> "Ошибка записи с микрофона."
        android.speech.SpeechRecognizer.ERROR_CLIENT -> "Распознавание прервано."
        android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения на микрофон."
        android.speech.SpeechRecognizer.ERROR_NETWORK -> "Службе распознавания речи нужен интернет."
        android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Таймаут службы распознавания."
        android.speech.SpeechRecognizer.ERROR_NO_MATCH -> "Речь не распознана. Повторите."
        android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Распознаватель занят. Повторите через секунду."
        android.speech.SpeechRecognizer.ERROR_SERVER -> "Ошибка сервера распознавания."
        android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Не услышал речь."
        12 -> "Русский язык распознавания недоступен на устройстве."
        13 -> "Сервис распознавания сейчас недоступен."
        else -> "Ошибка распознавания ($code)."
    }
}

object GeminiTts {
    const val SAMPLE_RATE = 24000

    private fun styleRu(style: String, text: String): String = when (style) {
        "calm" -> "Скажи спокойным, уверенным, интеллигентным мужским голосом, неторопливо и чётко: " + text
        "warm" -> "Скажи тепло и дружелюбно, с лёгкой улыбкой: " + text
        "crisp" -> "Скажи чётко, коротко и по-деловому: " + text
        else -> text
    }

    private fun styleEn(style: String): String = when (style) {
        "calm" -> "calm, confident, refined and unhurried"
        "warm" -> "warm and friendly"
        "crisp" -> "crisp, brief and businesslike"
        else -> "natural"
    }

    fun synthesize(key: String, model: String, voice: String, style: String, text: String): ByteArray {
        val newFormat = model.contains("3.8")
        val part = org.json.JSONObject()
        if (newFormat) {
            part.put("text", text)
            part.put("speech_metadata", org.json.JSONObject().put("style", styleEn(style)))
        } else {
            part.put("text", styleRu(style, text))
        }
        val contents = org.json.JSONArray().put(
            org.json.JSONObject().put("role", "user").put("parts", org.json.JSONArray().put(part))
        )
        val voiceCfg = if (newFormat) {
            org.json.JSONObject().put("voice", voice)
        } else {
            org.json.JSONObject().put("prebuiltVoiceConfig", org.json.JSONObject().put("voiceName", voice))
        }
        val gen = org.json.JSONObject()
            .put("responseModalities", org.json.JSONArray().put("AUDIO"))
            .put("speechConfig", org.json.JSONObject().put("voiceConfig", voiceCfg))
        val body = org.json.JSONObject().put("contents", contents).put("generationConfig", gen)
        val conn = java.net.URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
            .openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 45000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", key)
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) {
            val hint = when (code) {
                429 -> " Нет квоты на голос (на бесплатном ключе он может быть недоступен)."
                400 -> " Модель или формат не подошли, попробуйте другую модель голоса."
                401, 403 -> " Ключ не подходит для голоса."
                404 -> " Такой модели голоса нет."
                else -> ""
            }
            throw LlmException("Gemini-голос: ошибка " + code + "." + hint)
        }
        val parts = org.json.JSONObject(raw).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
        for (i in 0 until parts.length()) {
            val p = parts.getJSONObject(i)
            val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
            if (inline != null) {
                return android.util.Base64.decode(inline.getString("data"), android.util.Base64.DEFAULT)
            }
        }
        throw LlmException("Gemini-голос не вернул аудио.")
    }
}
