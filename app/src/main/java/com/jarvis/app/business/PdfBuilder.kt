package com.jarvis.app.business

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream

/** Аккуратный A4 PDF для КП и сметы через android.graphics.pdf.PdfDocument, с переносом строк и несколькими страницами. */
object PdfBuilder {
    private const val W = 595
    private const val H = 842
    private const val M = 40f

    fun build(out: File, quote: BusinessAssistant.Quote, intro: String): File {
        val doc = PdfDocument()
        val accent = Color.parseColor("#7C3AED")
        val ink = Color.parseColor("#14121C")
        val muted = Color.parseColor("#6B6880")
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 22f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val h2 = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 12f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 11f }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 9f }
        val line = Paint().apply { color = Color.parseColor("#DAD6E8"); strokeWidth = 0.8f }
        val bar = Paint().apply { color = accent }

        var pageNo = 0
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f

        fun newPage() {
            page?.let { footer(c!!, small, it.info.pageNumber) ; doc.finishPage(it) }
            pageNo++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            page = p
            c = p.canvas
            y = M
        }

        fun text(t: String, paint: TextPaint, x: Float, width: Float, after: Float = 4f) {
            val layout = StaticLayout.Builder.obtain(t, 0, t.length, paint, width.toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
            if (y + layout.height > H - 60f) newPage()
            c!!.save()
            c!!.translate(x, y)
            layout.draw(c!!)
            c!!.restore()
            y += layout.height + after
        }

        newPage()
        c!!.drawRect(0f, 0f, W.toFloat(), 8f, bar)
        y = M + 6f
        text(if (quote.kind == "estimate") "Смета" else "Коммерческое предложение", title, M, W - 2 * M, 6f)
        text(quote.service.ifBlank { "Услуга" }, h2, M, W - 2 * M, 2f)
        val meta = buildString {
            append("Дата: ").append(java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale("ru")).format(java.util.Date()))
            if (quote.client.isNotBlank()) append("   Клиент: ").append(quote.client)
        }
        text(meta, small, M, W - 2 * M, 10f)
        if (intro.isNotBlank()) text(intro, body, M, W - 2 * M, 12f)

        // таблица
        val colName = M
        val colQty = 330f
        val colUnit = 400f
        val colSum = 480f
        fun header() {
            c!!.drawLine(M, y, W - M, y, line)
            y += 4f
            c!!.drawText("Позиция", colName, y + 10f, h2)
            c!!.drawText("Кол-во", colQty, y + 10f, h2)
            c!!.drawText("Цена", colUnit, y + 10f, h2)
            c!!.drawText("Сумма", colSum, y + 10f, h2)
            y += 18f
            c!!.drawLine(M, y, W - M, y, line)
            y += 6f
        }
        header()
        for ((i, l) in quote.lines.withIndex()) {
            val name = "${i + 1}. ${l.name}"
            val layout = StaticLayout.Builder.obtain(name, 0, name.length, body, (colQty - colName - 10f).toInt()).setIncludePad(false).build()
            if (y + layout.height > H - 110f) {
                newPage()
                header()
            }
            c!!.save()
            c!!.translate(colName, y)
            layout.draw(c!!)
            c!!.restore()
            c!!.drawText(qtyText(l.qty), colQty, y + 10f, body)
            c!!.drawText(fmt(l.unit), colUnit, y + 10f, body)
            c!!.drawText(fmt(l.total), colSum, y + 10f, body)
            y += maxOf(layout.height.toFloat(), 14f) + 6f
        }
        c!!.drawLine(M, y, W - M, y, line)
        y += 10f
        if (y > H - 130f) newPage()
        c!!.drawText("Итого по позициям:", colUnit - 60f, y + 10f, body)
        c!!.drawText(quote.currency.let { fmt(quote.subtotal) + " " + it }, colSum - 10f, y + 10f, h2)
        y += 18f
        if (quote.marginPct > 0.0) {
            c!!.drawText("Наценка ${trim(quote.marginPct)}%:", colUnit - 60f, y + 10f, body)
            c!!.drawText(fmt(quote.total - quote.subtotal) + " " + quote.currency, colSum - 10f, y + 10f, body)
            y += 18f
        }
        c!!.drawRect(colUnit - 70f, y, W - M, y + 26f, bar)
        val white = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        c!!.drawText("К оплате: ${fmt(quote.total)} ${quote.currency}", colUnit - 60f, y + 18f, white)
        y += 40f
        if (quote.notes.isNotBlank()) {
            text("Условия", h2, M, W - 2 * M, 2f)
            text(quote.notes, body, M, W - 2 * M, 8f)
        }
        page?.let { footer(c!!, small, it.info.pageNumber); doc.finishPage(it) }
        FileOutputStream(out).use { doc.writeTo(it) }
        doc.close()
        return out
    }

    private fun footer(c: Canvas, p: TextPaint, n: Int) {
        c.drawText("Сформировано Джарвисом · стр. $n", M, H - 28f, p)
    }

    private fun fmt(v: Double): String = String.format(java.util.Locale("ru"), "%,.0f", v).replace('\u00A0', ' ').replace('\u202F', ' ')
    private fun qtyText(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)
    private fun trim(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)
}
