package com.jarvis.app.island

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.app.JarvisApp
import kotlin.math.min

/**
 * Режим «Шёпот»: компактная полупрозрачная строка ввода поверх экрана с автоматической клавиатурой.
 * Запрос уходит Джарвису как обычная команда, ответ приходит телетайпом в остров.
 */
object WhisperBar {
    private var view: LinearLayout? = null
    private var wm: WindowManager? = null

    fun show(app: JarvisApp) {
        if (view != null || !Settings.canDrawOverlays(app)) return
        val d = app.resources.displayMetrics.density
        val manager = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = manager

        val root = object : LinearLayout(app) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    hide()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.action == MotionEvent.ACTION_OUTSIDE) {
                    hide()
                    return true
                }
                return super.onTouchEvent(event)
            }
        }
        root.orientation = LinearLayout.HORIZONTAL
        root.gravity = Gravity.CENTER_VERTICAL
        root.setPadding((16 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        root.background = GradientDrawable().apply {
            setColor(0xE609090B.toInt())
            cornerRadius = 26 * d
            setStroke((1 * d).toInt().coerceAtLeast(1), IslandHost.accent())
        }

        val input = EditText(app).apply {
            hint = "Шёпот: напишите команду Джарвису"
            setHintTextColor(0x88FFFFFF.toInt())
            setTextColor(Color.WHITE)
            textSize = 15f
            background = null
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
        }
        val send = TextView(app).apply {
            text = "\u27A4"
            textSize = 22f
            setTextColor(IslandHost.accent())
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            setOnClickListener { submit(app, input) }
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submit(app, input)
                true
            } else false
        }
        root.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(send)

        val screenW = app.resources.displayMetrics.widthPixels
        val lp = WindowManager.LayoutParams(
            min(screenW - (32 * d).toInt(), (380 * d).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = IslandHost.capsuleBottomPx()
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        try {
            manager.addView(root, lp)
            view = root
            input.postDelayed({
                input.requestFocus()
                (app.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }, 120L)
        } catch (_: Exception) {
            view = null
        }
    }

    fun hide() {
        val v = view ?: return
        try {
            val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(v.windowToken, 0)
            wm?.removeViewImmediate(v)
        } catch (_: Exception) {
        }
        view = null
    }

    private fun submit(app: JarvisApp, input: EditText) {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        hide()
        app.center.submit(t)
    }
}
