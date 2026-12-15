package com.jarvis.app.island

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import com.jarvis.app.JarvisApp
import java.io.File
import java.io.FileOutputStream

/** Карточка-цитата 1080×1350: размытая обложка, неоновая рамка в цветах обложки, строчка по центру. */
object QuoteCard {
    private const val W = 1080
    private const val H = 1350

    fun share(app: JarvisApp, line: String) {
        val title = MediaIslandController.shownTitle
        val artist = MediaIslandController.shownArtist
        val cover = MediaIslandController.cover
        val pal = MediaIslandController.coverPalette
        IslandAi.launch {
            val bmp = try {
                render(line, title, artist, cover, pal)
            } catch (_: Exception) {
                null
            }
            if (bmp == null) {
                IslandAi.ui { IslandApi.note("Цитата", "Не удалось создать карточку.") }
                return@launch
            }
            val dir = File(app.cacheDir, "share").apply { mkdirs() }
            val file = File(dir, "quote_" + System.currentTimeMillis() + ".png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            val uri = FileProvider.getUriForFile(app, app.packageName + ".files", file)
            IslandAi.ui {
                try {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    app.startActivity(Intent.createChooser(send, "Поделиться цитатой").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    IslandApi.note("Цитата", "Не удалось открыть меню «Поделиться».")
                }
            }
        }
    }

    /** Тёмная стеклянная карточка: многослойный фон, адаптивная высота, шапка, цитата, колонтитул. */
    private fun render(line: String, title: String, artist: String, cover: Bitmap?, palette: IntArray): Bitmap {
        val neon = intArrayOf(0xFF10E0A0.toInt(), 0xFF8B5CF6.toInt(), 0xFFEC4899.toInt())
        val pal = if (palette.size >= 3) palette else neon
        val c1 = pal[0]
        val c2 = pal[1]
        val c3 = pal[2]
        val w = W.toFloat()
        val h = H.toFloat()
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // ---- фон: база, двухступенчато размытая обложка, два радиальных свечения, виньетка ----
        c.drawColor(0xFF07070B.toInt())
        if (cover != null && !cover.isRecycled) {
            val s1 = Bitmap.createScaledBitmap(cover, 72, 72, true)
            val s2 = Bitmap.createScaledBitmap(s1, 18, 18, true)
            p.alpha = 150
            c.drawBitmap(s2, null, RectF(0f, 0f, w, h), p)
            p.alpha = 255
            s1.recycle()
            s2.recycle()
        }
        p.shader = android.graphics.RadialGradient(w * 0.2f, h * 0.18f, 760f, (c1 and 0x00FFFFFF) or 0x73000000, c1 and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = android.graphics.RadialGradient(w * 0.86f, h * 0.84f, 820f, (c2 and 0x00FFFFFF) or 0x66000000, c2 and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0x73000000, 0x00000000, 0xB3000000.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // ---- измерение содержимого: высота карточки подстраивается под цитату ----
        val side = 76f
        val pad = 56f
        val cardL = side
        val cardR = w - side
        val innerW = cardR - cardL - 2 * pad
        val text = line.trim()
        val quote = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        var size = 68f
        var layout: StaticLayout
        while (true) {
            quote.textSize = size
            layout = StaticLayout.Builder.obtain(text, 0, text.length, quote, innerW.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.14f).build()
            if (layout.height <= 600 || size <= 48f) break
            size -= 2f
        }
        val coverSize = 144f
        val markH = 84f
        val footerH = 84f
        val cardH = pad + coverSize + 48f + markH + layout.height + 44f + footerH + 36f
        val cardT = ((h - cardH) / 2f).coerceAtLeast(60f)
        val card = RectF(cardL, cardT, cardR, cardT + cardH)

        // ---- стеклянная карточка: тень, подложка, градиентная обводка, блик ----
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setShadowLayer(64f, 0f, 26f, 0x99000000.toInt())
            shader = LinearGradient(0f, card.top, 0f, card.bottom, 0xD912131A.toInt(), 0xE60B0C10.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(card, 52f, 52f, body)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            shader = LinearGradient(card.left, card.top, card.right, card.bottom, intArrayOf(c1, c2, c3), null, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(card, 52f, 52f, edge)
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            color = 0x33FFFFFF
        }
        c.drawLine(card.left + 56f, card.top + 3f, card.right - 56f, card.top + 3f, gloss)

        // ---- шапка: обложка 144×144, название и исполнитель ----
        val cx = card.left + pad
        val cy = card.top + pad
        val coverBox = RectF(cx, cy, cx + coverSize, cy + coverSize)
        if (cover != null && !cover.isRecycled) {
            val shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val m = android.graphics.Matrix()
            m.setScale(coverSize / cover.width, coverSize / cover.height)
            m.postTranslate(cx, cy)
            shader.setLocalMatrix(m)
            p.shader = shader
            c.drawRoundRect(coverBox, 28f, 28f, p)
            p.shader = null
        } else {
            p.shader = LinearGradient(cx, cy, cx + coverSize, cy + coverSize, c1, c2, Shader.TileMode.CLAMP)
            c.drawRoundRect(coverBox, 28f, 28f, p)
            p.shader = null
        }
        val coverEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0x33FFFFFF
        }
        c.drawRoundRect(coverBox, 28f, 28f, coverEdge)
        val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 42f
            typeface = Typeface.DEFAULT_BOLD
        }
        val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99FFFFFF.toInt()
            textSize = 33f
        }
        val tx = coverBox.right + 32f
        val tw = card.right - pad - tx
        c.drawText(TextUtils.ellipsize(title.ifBlank { "Без названия" }, head, tw, TextUtils.TruncateAt.END).toString(), tx, cy + 62f, head)
        c.drawText(TextUtils.ellipsize(artist, sub, tw, TextUtils.TruncateAt.END).toString(), tx, cy + 112f, sub)

        // ---- тело: акцентная кавычка и сама цитата ----
        var y = cy + coverSize + 48f
        val mark = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c1
            textSize = 96f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        c.drawText("\u201C", cx, y + 72f, mark)
        y += markH
        c.save()
        c.translate(cx, y)
        layout.draw(c)
        c.restore()
        y += layout.height + 44f

        // ---- колонтитул внутри карточки ----
        val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f
            color = 0x1FFFFFFF
        }
        c.drawLine(cx, y, card.right - pad, y, divider)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c1 }
        c.drawCircle(cx + 9f, y + 46f, 9f, dot)
        val sign = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD9FFFFFF.toInt()
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.18f
        }
        c.drawText("birfort", cx + 32f, y + 57f, sign)
        return bmp
    }
}
