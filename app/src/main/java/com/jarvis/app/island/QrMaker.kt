package com.jarvis.app.island

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Контрастный QR-код (чёрный на белом) для любого текста, ссылки или Wi-Fi пароля. */
object QrMaker {
    fun make(text: String, size: Int = 480): Bitmap? = try {
        val hints = mapOf<EncodeHintType, Any>(EncodeHintType.MARGIN to 1)
        val m = QRCodeWriter().encode(text.take(1200), BarcodeFormat.QR_CODE, size, size, hints)
        val px = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    } catch (_: Exception) {
        null
    }
}
