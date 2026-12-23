package com.jarvis.app.v8

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.jarvis.app.island.IslandHost
import com.jarvis.app.island.ScreenGlow

/**
 * v8.0: нулевой расход при выключенном экране. По ACTION_SCREEN_OFF циклы перерисовки Острова и рамки
 * останавливаются (0 FPS), по ACTION_SCREEN_ON возобновляются сразу. Бип сам усыпляет свой цикл по тому же событию.
 */
object PowerGate {
    @Volatile var screenOn: Boolean = true
        private set
    private var registered = false
    private val main = Handler(Looper.getMainLooper())

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    main.post { try { IslandHost.sleep() } catch (_: Exception) {} }
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    main.post {
                        try {
                            IslandHost.wake()
                            ScreenGlow.wake()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }

    fun init(ctx: Context) {
        if (registered) return
        val app = ctx.applicationContext
        screenOn = (app.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
        try {
            app.registerReceiver(receiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            })
            registered = true
        } catch (_: Exception) {
        }
    }
}
