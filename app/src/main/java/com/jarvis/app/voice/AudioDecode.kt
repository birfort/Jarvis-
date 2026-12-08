package com.jarvis.app.voice

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs

/** Декодирование любого аудио (mp3, flac, wav…) в PCM16, запись WAV и пики для волны. */
object AudioDecode {
    class Pcm(val data: ByteArray, val sampleRate: Int, val channels: Int)

    fun decode(path: String): Pcm {
        val ex = MediaExtractor()
        ex.setDataSource(path)
        var idx = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                idx = i
                fmt = f
                break
            }
        }
        if (idx < 0 || fmt == null) {
            ex.release()
            throw IllegalStateException("В файле нет аудиодорожки.")
        }
        ex.selectTrack(idx)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()
        val out = ByteArrayOutputStream()
        var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        val deadline = System.currentTimeMillis() + 90_000L
        try {
            while (!outputDone) {
                if (System.currentTimeMillis() > deadline) throw IllegalStateException("Декодер завис.")
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o >= 0) {
                    val b = codec.getOutputBuffer(o)!!
                    if (info.size > 0) {
                        b.position(info.offset)
                        b.limit(info.offset + info.size)
                        val chunk = ByteArray(info.size)
                        b.get(chunk)
                        out.write(chunk)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = codec.outputFormat
                    sr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()
            ex.release()
        }
        return Pcm(out.toByteArray(), sr, ch)
    }

    fun writeWav(file: File, pcm: Pcm) {
        val dataLen = pcm.data.size
        val byteRate = pcm.sampleRate * pcm.channels * 2
        RandomAccessFile(file, "rw").use { f ->
            f.setLength(0)
            fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
            fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
            f.write("RIFF".toByteArray())
            f.write(le32(36 + dataLen))
            f.write("WAVEfmt ".toByteArray())
            f.write(le32(16))
            f.write(le16(1))
            f.write(le16(pcm.channels))
            f.write(le32(pcm.sampleRate))
            f.write(le32(byteRate))
            f.write(le16(pcm.channels * 2))
            f.write(le16(16))
            f.write("data".toByteArray())
            f.write(le32(dataLen))
            f.write(pcm.data)
        }
    }

    /** Огибающая громкости: одно значение 0..1 на [chunkMs] миллисекунд. */
    fun envelope(pcm: Pcm, chunkMs: Int = 20): FloatArray {
        val frame = pcm.channels * 2
        val chunkBytes = (pcm.sampleRate * chunkMs / 1000) * frame
        if (chunkBytes <= 0) return FloatArray(0)
        val n = (pcm.data.size + chunkBytes - 1) / chunkBytes
        val out = FloatArray(n)
        for (k in 0 until n) {
            val from = k * chunkBytes
            val to = minOf(pcm.data.size, from + chunkBytes)
            var sum = 0.0
            var cnt = 0
            var i = from
            while (i + 1 < to) {
                val s = ((pcm.data[i + 1].toInt() shl 8) or (pcm.data[i].toInt() and 0xFF)).toShort().toInt()
                sum += s.toDouble() * s
                cnt++
                i += 2
            }
            val rms = if (cnt == 0) 0.0 else Math.sqrt(sum / cnt) / 32768.0
            out[k] = (rms * 5.0).coerceIn(0.0, 1.0).toFloat()
        }
        return out
    }

    /** Пики для рисования волны в плеере чата (WAV, который записал [writeWav]). */
    fun wavPeaks(file: File, bars: Int): FloatArray {
        if (!file.exists() || file.length() < 100) return FloatArray(0)
        val bytes = file.readBytes()
        val start = 44
        val total = (bytes.size - start) / 2
        if (total <= 0 || bars <= 0) return FloatArray(0)
        val per = maxOf(1, total / bars)
        val out = FloatArray(bars)
        var peakMax = 0.0001f
        for (b in 0 until bars) {
            var peak = 0
            val from = b * per
            val to = minOf(total, from + per)
            var i = from
            while (i < to) {
                val o = start + i * 2
                val s = ((bytes[o + 1].toInt() shl 8) or (bytes[o].toInt() and 0xFF)).toShort().toInt()
                if (abs(s) > peak) peak = abs(s)
                i += maxOf(1, per / 40)
            }
            out[b] = peak / 32768f
            if (out[b] > peakMax) peakMax = out[b]
        }
        for (b in 0 until bars) out[b] = (out[b] / peakMax).coerceIn(0.08f, 1f)
        return out
    }
}
