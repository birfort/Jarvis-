package com.jarvis.app.media

import android.graphics.Bitmap
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Локальный видеолуп из ключевого кадра (медленный наезд и дрейф камеры), H.264 MP4.
 * Нужен как честный запасной путь, когда бесплатный image-to-video сервис недоступен.
 */
object ParallaxVideo {
    fun render(src: Bitmap, out: File, seconds: Int = 4, fps: Int = 24, w: Int = 1280, h: Int = 720) {
        val bw = (w * 1.25f).toInt()
        val bh = (h * 1.25f).toInt()
        val scale = maxOf(bw / src.width.toFloat(), bh / src.height.toFloat())
        val scaled = Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(bw), (src.height * scale).toInt().coerceAtLeast(bh), true)
        val bmp = Bitmap.createBitmap(scaled, (scaled.width - bw) / 2, (scaled.height - bh) / 2, bw, bh)

        val fmt = MediaFormat.createVideoFormat("video/avc", w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val enc = MediaCodec.createEncoderByType("video/avc")
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = enc.createInputSurface()
        enc.start()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var started = false
        val info = MediaCodec.BufferInfo()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        fun drain(end: Boolean) {
            if (end) enc.signalEndOfInputStream()
            val deadline = System.currentTimeMillis() + 15_000L
            while (true) {
                val i = enc.dequeueOutputBuffer(info, 10_000)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!end) return
                    if (System.currentTimeMillis() > deadline) return
                } else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(enc.outputFormat)
                    muxer.start()
                    started = true
                } else if (i >= 0) {
                    val b = enc.getOutputBuffer(i)!!
                    if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
                    if (info.size > 0 && started) {
                        b.position(info.offset)
                        b.limit(info.offset + info.size)
                        muxer.writeSampleData(track, b, info)
                    }
                    enc.releaseOutputBuffer(i, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
            }
        }

        try {
            val total = seconds * fps
            for (f in 0 until total) {
                val t = f / total.toFloat()
                val zoom = 1f + 0.10f * (0.5f - 0.5f * cos(2 * PI * t).toFloat())
                val px = sin(2 * PI * t).toFloat() * w * 0.03f
                val py = cos(2 * PI * t).toFloat() * h * 0.015f
                val c = surface.lockHardwareCanvas()
                try {
                    c.drawColor(0xFF000000.toInt())
                    c.save()
                    c.translate(w / 2f + px, h / 2f + py)
                    c.scale(zoom, zoom)
                    c.drawBitmap(bmp, -bw / 2f, -bh / 2f, paint)
                    c.restore()
                } finally {
                    surface.unlockCanvasAndPost(c)
                }
                drain(false)
                Thread.sleep(1000L / fps)
            }
            drain(true)
        } finally {
            try {
                enc.stop()
            } catch (_: Exception) {
            }
            enc.release()
            try {
                if (started) muxer.stop()
            } catch (_: Exception) {
            }
            muxer.release()
            surface.release()
        }
        if (!out.exists() || out.length() < 1000) throw IllegalStateException("Не удалось собрать видео.")
    }
}
