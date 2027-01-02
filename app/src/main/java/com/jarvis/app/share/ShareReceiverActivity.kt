package com.jarvis.app.share

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.jarvis.app.MainActivity

/**
 * Невидимый приёмник «Поделиться» и birfort://room/… — передаёт текст в уже открытую MainActivity
 * (а не создаёт вторую копию в задаче чужого приложения).
 */
class ShareReceiverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fromHistory = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (savedInstanceState == null && !fromHistory && !text.isNullOrBlank()) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_SHARED, text.take(4_000))
            )
        }
        finish()
    }
}
