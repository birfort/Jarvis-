package com.jarvis.app.agent

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.app.JarvisApp
import com.jarvis.app.notify.Notifier

object AgentOverlay {
    private var view: View? = null
    private var caption: TextView? = null

    fun show(context: Context, text: String) {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) {
            Notifier.agent(app, text.ifBlank { "Агент работает" }, stop = true)
            return
        }
        val wm = app.getSystemService(WindowManager::class.java) ?: return
        if (view == null) {
            val layout = LinearLayout(app).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(24, 16, 16, 16)
                setBackgroundColor(0xEE102233.toInt())
            }
            val label = TextView(app).apply {
                setTextColor(0xFF3EE0FF.toInt())
                textSize = 13f
                this.text = text
            }
            val stop = Button(app).apply {
                this.text = "СТОП"
                setOnClickListener {
                    (app as? JarvisApp)?.center?.stopAll()
                }
            }
            layout.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            layout.addView(stop)
            val type = if (Build.VERSION.SDK_INT >= 26) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            params.y = 80
            layout.setOnTouchListener(Drag(params, wm, layout))
            try {
                wm.addView(layout, params)
                view = layout
                caption = label
            } catch (_: Exception) {
                Notifier.agent(app, text.ifBlank { "Агент работает" }, stop = true)
            }
        }
        update(text)
        Notifier.agent(app, text.ifBlank { "Агент работает" }, stop = true)
    }

    fun update(text: String) {
        caption?.post { caption?.text = text.take(80).ifBlank { "Выполняю" } }
    }

    fun hide(context: Context) {
        val app = context.applicationContext
        val wm = app.getSystemService(WindowManager::class.java)
        val v = view
        if (wm != null && v != null) {
            try {
                wm.removeView(v)
            } catch (_: Exception) {
            }
        }
        view = null
        caption = null
        Notifier.cancelAgent(app)
    }

    private class Drag(
        private val params: WindowManager.LayoutParams,
        private val wm: WindowManager,
        private val view: View
    ) : View.OnTouchListener {
        private var sx = 0f
        private var sy = 0f
        private var ox = 0
        private var oy = 0
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX
                    sy = e.rawY
                    ox = params.x
                    oy = params.y
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = ox + (e.rawX - sx).toInt()
                    params.y = oy + (e.rawY - sy).toInt()
                    try {
                        wm.updateViewLayout(view, params)
                    } catch (_: Exception) {
                    }
                    return true
                }
            }
            return false
        }
    }
}
