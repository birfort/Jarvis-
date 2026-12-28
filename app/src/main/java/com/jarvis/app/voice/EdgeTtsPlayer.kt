package com.jarvis.app.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.island.IslandBus
import com.jarvis.app.island.IslandItem
import com.jarvis.app.island.Kind
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class EdgeVoice(val id: String, val title: String, val lang: String, val male: Boolean)

/**
 * Нейроголос Microsoft Edge (бесплатный, без ключа) + воспроизведение с живой амплитудой для «Динамического острова».
 * Это неофициальный эндпоинт Edge: при сбое сети или отказе сервера вызывающий код уходит на системный TextToSpeech.
 */
class EdgeTtsPlayer(private val app: JarvisApp) {
    companion object {
        private const val TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        // сервер номер версии не проверяет, но держим обе строки согласованными
        private const val CHROMIUM = "143.0.3650.75"
        private val CHROMIUM_MAJOR = CHROMIUM.substringBefore('.')

        val VOICES = listOf(
            EdgeVoice("ru-RU-DmitryNeural", "Дмитрий (RU, мужской)", "ru", true),
            EdgeVoice("ru-RU-SvetlanaNeural", "Светлана (RU, женский)", "ru", false),
            EdgeVoice("en-US-GuyNeural", "Guy (EN-US, мужской)", "en", true),
            EdgeVoice("en-US-JennyNeural", "Jenny (EN-US, женский)", "en", false),
            EdgeVoice("en-GB-RyanNeural", "Ryan (EN-GB, мужской)", "en", true),
            EdgeVoice("en-GB-SoniaNeural", "Sonia (EN-GB, женский)", "en", false)
        )

        @Volatile
        private var skewSec = 0L

        /** Голос под язык текста: выбранный пол сохраняется, язык определяется автоматически. */
        fun pick(text: String, chosenId: String): EdgeVoice {
            val chosen = VOICES.firstOrNull { it.id == chosenId } ?: VOICES[0]
            val cyr = text.count { it in 'А'..'я' || it == 'ё' || it == 'Ё' }
            val lat = text.count { it in 'A'..'Z' || it in 'a'..'z' }
            val lang = if (cyr >= lat) "ru" else "en"
            if (chosen.lang == lang) return chosen
            val sameRegion = VOICES.firstOrNull { it.lang == lang && it.male == chosen.male && it.id.startsWith(chosen.id.substring(0, 5)) }
            return sameRegion ?: VOICES.first { it.lang == lang && it.male == chosen.male }
        }

        private fun gec(): String {
            var ticks = System.currentTimeMillis() / 1000 + skewSec + 11644473600L
            ticks -= ticks % 300
            val s = ticks * 10_000_000L
            val sha = MessageDigest.getInstance("SHA-256").digest(("$s$TOKEN").toByteArray(Charsets.US_ASCII))
            return sha.joinToString("") { "%02X".format(it) }
        }

        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")

        private fun signed(v: Int, unit: String) = (if (v >= 0) "+" else "") + v + unit
    }

    // конвейер: пока одна фраза играет, следующая уже синтезируется
    private val synthExecutor = Executors.newSingleThreadExecutor()
    private val playExecutor = Executors.newSingleThreadExecutor()
    private val generation = AtomicInteger(0)
    private val queued = AtomicInteger(0)
    private val lock = Any()
    @Volatile private var track: AudioTrack? = null
    @Volatile private var socket: WebSocket? = null
    /** До этого времени синтез не пробуем: фразы сразу уходят на системный голос. */
    @Volatile private var offlineUntil = 0L

    fun hasPending(): Boolean = queued.get() > 0

    /** Когда последняя фраза ушла на запасной голос (только поток воспроизведения). */
    private var fallbackAt = 0L

    /** Синтез без воспроизведения, для общей облачной очереди. Вызывать не из главного потока. */
    fun synth(text: String): AudioDecode.Pcm {
        val gen = generation.get()
        val cfg = app.v6
        val mp3 = synthesizeWithRetry(text.take(1200), pick(text, cfg.edgeVoice()), cfg.edgeRate(), cfg.edgePitch(), gen)
        val tmp = File(app.cacheDir, "edge-" + System.nanoTime() + ".mp3")
        return try {
            tmp.writeBytes(mp3)
            AudioDecode.decode(tmp.absolutePath)
        } finally {
            tmp.delete()
        }
    }

    /**
     * Ставит фразу в очередь. priority >= 2 перебивает текущую речь.
     * [busy] — пока true, запасной (системный) голос ещё говорит и следующую фразу начинать рано.
     */
    fun enqueue(
        text: String,
        priority: Int,
        onStart: () -> Unit,
        onEnd: () -> Unit,
        onFail: (String) -> Unit,
        busy: () -> Boolean = { false }
    ) {
        if (priority >= 2) stop()
        val gen: Int
        synchronized(lock) {
            gen = generation.get()
            queued.incrementAndGet()
        }
        synthExecutor.execute {
            if (gen != generation.get()) return@execute
            var pcm: AudioDecode.Pcm? = null
            var error = ""
            try {
                if (System.currentTimeMillis() < offlineUntil) throw IllegalStateException("Edge-голос временно недоступен.")
                val cfg = app.v6
                val voice = pick(text, cfg.edgeVoice())
                val mp3 = synthesizeWithRetry(text.take(1200), voice, cfg.edgeRate(), cfg.edgePitch(), gen)
                val tmp = File(app.cacheDir, "edge-" + System.nanoTime() + ".mp3")
                try {
                    tmp.writeBytes(mp3)
                    pcm = AudioDecode.decode(tmp.absolutePath)
                } finally {
                    tmp.delete()
                }
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                if (gen == generation.get() && System.currentTimeMillis() >= offlineUntil) {
                    offlineUntil = System.currentTimeMillis() + 8_000L
                }
            }
            // ошибки тоже идут через очередь воспроизведения, чтобы не нарушить порядок фраз
            playExecutor.execute { playQueued(pcm, error, gen, onStart, onEnd, onFail, busy) }
        }
    }

    private fun playQueued(
        pcm: AudioDecode.Pcm?,
        error: String,
        gen: Int,
        onStart: () -> Unit,
        onEnd: () -> Unit,
        onFail: (String) -> Unit,
        busy: () -> Boolean
    ) {
        if (gen != generation.get()) return
        var started = false
        var failure = error
        if (pcm != null) {
            // не накладываемся на системный голос, озвучивающий прошлую фразу; синтез в это время идёт дальше
            if (fallbackAt > 0L) {
                try {
                    Thread.sleep((fallbackAt + 400L - System.currentTimeMillis()).coerceIn(0L, 400L))
                    val deadline = System.currentTimeMillis() + 20_000L
                    while (gen == generation.get() && busy() && System.currentTimeMillis() < deadline) Thread.sleep(50)
                } catch (_: InterruptedException) {
                }
                fallbackAt = 0L
            }
            try {
                // под тем же замком, что и stop(): иначе после перебивания «говорю» зависнет
                synchronized(lock) {
                    if (gen != generation.get()) return
                    showSpeaking()
                    started = true
                    onStart()
                }
                play(pcm, gen)
            } catch (e: Exception) {
                failure = e.message ?: e.javaClass.simpleName
                started = false
            }
        }
        var last = false
        synchronized(lock) {
            if (gen != generation.get()) return
            last = queued.decrementAndGet() == 0
        }
        if (started) {
            if (last) hideSpeaking()
            onEnd()
        } else {
            hideSpeaking()
            onFail(failure)
            fallbackAt = System.currentTimeMillis()
        }
    }

    fun stop() {
        synchronized(lock) {
            generation.incrementAndGet()
            queued.set(0)
            offlineUntil = 0L
        }
        try {
            socket?.cancel()
        } catch (_: Exception) {
        }
        val t = track
        track = null
        if (t != null) {
            try {
                t.pause()
                t.flush()
                t.stop()
            } catch (_: Exception) {
            }
            try {
                t.release()
            } catch (_: Exception) {
            }
        }
        hideSpeaking()
    }

    // ------------------------------------------------------------ синтез

    private fun synthesizeWithRetry(text: String, voice: EdgeVoice, rate: Int, pitch: Int, gen: Int): ByteArray {
        return try {
            synthesize(text, voice, rate, pitch, gen)
        } catch (e: Exception) {
            if (gen != generation.get()) throw e
            // 403 при расхождении часов: skewSec уже поправлен по заголовку Date, пробуем ещё раз
            synthesize(text, voice, rate, pitch, gen)
        }
    }

    private fun synthesize(text: String, voice: EdgeVoice, rate: Int, pitch: Int, gen: Int): ByteArray {
        val id = UUID.randomUUID().toString().replace("-", "")
        val url = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
            "?TrustedClientToken=$TOKEN&ConnectionId=$id&Sec-MS-GEC=${gec()}&Sec-MS-GEC-Version=1-$CHROMIUM"
        val req = Request.Builder().url(url)
            .header("Pragma", "no-cache")
            .header("Cache-Control", "no-cache")
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR.0.0.0 Safari/537.36 Edg/$CHROMIUM_MAJOR.0.0.0")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        val audio = ByteArrayOutputStream()
        val latch = CountDownLatch(1)
        var error: String? = null
        var finished = false
        val stamp = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date()) + " GMT+0000 (Coordinated Universal Time)"
        val config = "X-Timestamp:$stamp\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
            "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}"
        val xmlLang = if (voice.lang == "ru") "ru-RU" else voice.id.substring(0, 5)
        val ssml = "X-RequestId:$id\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:${stamp}Z\r\nPath:ssml\r\n\r\n" +
            "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$xmlLang'>" +
            "<voice name='${voice.id}'><prosody pitch='${signed(pitch, "Hz")}' rate='${signed(rate, "%")}' volume='+0%'>${esc(text)}</prosody></voice></speak>"

        val ws = JarvisBrain.httpClient(30).newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(config)
                webSocket.send(ssml)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.contains("Path:turn.end")) {
                    finished = true
                    webSocket.close(1000, null)
                    latch.countDown()
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (bytes.size < 2) return
                val headerLen = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                if (bytes.size < 2 + headerLen) return
                val headers = bytes.substring(2, 2 + headerLen).utf8()
                if (headers.contains("Path:audio")) {
                    val body = bytes.substring(2 + headerLen)
                    audio.write(body.toByteArray())
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                error = if (response?.code == 403) "Edge-голос: отказ сервера (403)" else "Edge-голос: ${t.message ?: t.javaClass.simpleName}"
                if (response?.code == 403) {
                    val date = response.header("Date")
                    if (date != null) {
                        try {
                            val server = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(date)
                            if (server != null) skewSec = server.time / 1000 - System.currentTimeMillis() / 1000
                        } catch (_: Exception) {
                        }
                    }
                }
                latch.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                latch.countDown()
            }
        })
        socket = ws
        // stop() мог случиться между созданием сокета и его регистрацией
        if (gen != generation.get()) ws.cancel()
        if (!latch.await(25, TimeUnit.SECONDS)) {
            ws.cancel()
            throw IllegalStateException("Edge-голос: таймаут.")
        }
        socket = null
        val bytes = audio.toByteArray()
        if (!finished && bytes.isEmpty()) throw IllegalStateException(error ?: "Edge-голос не вернул аудио.")
        if (bytes.isEmpty()) throw IllegalStateException("Edge-голос вернул пустое аудио.")
        return bytes
    }

    // ------------------------------------------------------------ воспроизведение + амплитуда

    private fun play(pcm: AudioDecode.Pcm, gen: Int) {
        if (pcm.data.isEmpty()) throw IllegalStateException("Пустое аудио.")
        val mask = if (pcm.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val frameBytes = pcm.channels * 2
        val chunkFrames = pcm.sampleRate / 50
        val chunkBytes = chunkFrames * frameBytes
        val minBuf = AudioTrack.getMinBufferSize(pcm.sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(pcm.sampleRate)
                    .setChannelMask(mask)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, chunkBytes * 6))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        val env = AudioDecode.envelope(pcm, 20)
        val totalFrames = pcm.data.size / frameBytes
        var smooth = 0f
        try {
            t.play()
            var off = 0
            fun pushLevel() {
                val head = t.playbackHeadPosition
                val k = (head / chunkFrames).coerceIn(0, maxOf(0, env.size - 1))
                val v = if (env.isEmpty()) 0f else env[k]
                smooth += (v - smooth) * 0.5f
                IslandBus.voiceLevel(smooth)
            }
            while (off < pcm.data.size && gen == generation.get() && track === t) {
                val n = minOf(chunkBytes, pcm.data.size - off)
                t.write(pcm.data, off, n)
                off += n
                pushLevel()
            }
            val deadline = System.currentTimeMillis() + 2500L
            while (gen == generation.get() && track === t && t.playbackHeadPosition < totalFrames && System.currentTimeMillis() < deadline + totalFrames * 1000L / pcm.sampleRate) {
                pushLevel()
                Thread.sleep(20)
            }
        } finally {
            IslandBus.voiceLevel(0f)
            if (track === t) {
                track = null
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
    }

    private fun showSpeaking() {
        IslandBus.post(IslandItem(IslandBus.VOICE_ID, Kind.VOICE).apply { title = "Говорю" })
    }

    private fun hideSpeaking() {
        IslandBus.voiceStop()
    }
}
