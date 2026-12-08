package com.jarvis.app.island

import android.graphics.Bitmap
import android.graphics.Color

/** Самый яркий преобладающий цвет обложки: лёгкий сэмплер пикселей, без библиотек. 0 — нет яркого цвета. */
object CoverColor {
    fun dominant(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height
        if (w < 4 || h < 4) return 0
        val weight = FloatArray(12)
        val sumR = FloatArray(12)
        val sumG = FloatArray(12)
        val sumB = FloatArray(12)
        val hsv = FloatArray(3)
        val step = 8
        var y = 2
        while (y < h) {
            var x = 2
            while (x < w) {
                val c = try { bmp.getPixel(x, y) } catch (_: Exception) { 0 }
                Color.colorToHSV(c, hsv)
                if (hsv[2] >= 0.25f && hsv[1] >= 0.22f) {
                    val bucket = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
                    val wt = hsv[1] * hsv[2]
                    weight[bucket] += wt
                    sumR[bucket] += Color.red(c) * wt
                    sumG[bucket] += Color.green(c) * wt
                    sumB[bucket] += Color.blue(c) * wt
                }
                x += step
            }
            y += step
        }
        var best = -1
        var bw = 0f
        for (i in 0 until 12) if (weight[i] > bw) {
            bw = weight[i]
            best = i
        }
        if (best < 0 || bw < 0.4f) return 0
        val r = (sumR[best] / bw).toInt()
        val g = (sumG[best] / bw).toInt()
        val b = (sumB[best] / bw).toInt()
        Color.RGBToHSV(r, g, b, hsv)
        hsv[1] = hsv[1].coerceAtLeast(0.55f)
        hsv[2] = hsv[2].coerceAtLeast(0.88f)
        return Color.HSVToColor(hsv)
    }

    /** До 3 разных оттенков из разных цветовых секторов; пусто, если обложка ч/б или блёклая. */
    fun palette(bmp: Bitmap): IntArray {
        val w = bmp.width
        val h = bmp.height
        if (w < 4 || h < 4) return IntArray(0)
        val weight = FloatArray(12)
        val sumR = FloatArray(12)
        val sumG = FloatArray(12)
        val sumB = FloatArray(12)
        val hsv = FloatArray(3)
        var y = 2
        while (y < h) {
            var x = 2
            while (x < w) {
                val c = try { bmp.getPixel(x, y) } catch (_: Exception) { 0 }
                Color.colorToHSV(c, hsv)
                if (hsv[2] >= 0.25f && hsv[1] >= 0.22f) {
                    val b = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
                    val wt = hsv[1] * hsv[2]
                    weight[b] += wt
                    sumR[b] += Color.red(c) * wt
                    sumG[b] += Color.green(c) * wt
                    sumB[b] += Color.blue(c) * wt
                }
                x += 8
            }
            y += 8
        }
        val order = (0 until 12).sortedByDescending { weight[it] }
        if (weight[order[0]] < 0.4f) return IntArray(0)
        val picked = ArrayList<Int>()
        val buckets = ArrayList<Int>()
        for (b in order) {
            if (weight[b] < 0.12f || picked.size >= 3) break
            val far = buckets.all { val d = Math.abs(it - b); minOf(d, 12 - d) >= 2 }
            if (!far) continue
            buckets += b
            val col = Color.rgb((sumR[b] / weight[b]).toInt(), (sumG[b] / weight[b]).toInt(), (sumB[b] / weight[b]).toInt())
            picked += vivid(col, 0f)
        }
        if (picked.isEmpty()) return IntArray(0)
        // однотонная обложка: достраиваем гармоничные оттенки сдвигом тона
        val base = picked[0]
        val shifts = floatArrayOf(35f, -40f)
        var k = 0
        while (picked.size < 3) {
            picked += vivid(base, shifts[k % 2])
            k++
        }
        return picked.take(3).toIntArray()
    }

    private fun vivid(color: Int, hueShift: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[0] = ((hsv[0] + hueShift) % 360f + 360f) % 360f
        hsv[1] = hsv[1].coerceAtLeast(0.55f)
        hsv[2] = hsv[2].coerceAtLeast(0.88f)
        return Color.HSVToColor(hsv)
    }

    /** Насыщенность из настроек (0..2). */
    fun saturate(color: Int, factor: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = (hsv[1] * factor).coerceIn(0f, 1f)
        return Color.HSVToColor(hsv)
    }
}
