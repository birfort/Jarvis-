package com.jarvis.app.island

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Маленькое окно быстрого ответа: текст или голос (системный диктовщик). */
object IslandInput {
    class Prompt(val title: String, val hint: String, val prefill: String, val onResult: (String) -> Unit)

    @Volatile var pending: Prompt? = null

    fun request(ctx: Context, title: String, hint: String, prefill: String = "", onResult: (String) -> Unit) {
        pending = Prompt(title, hint, prefill, onResult)
        IslandReplyActivity.start(ctx)
    }
}

class IslandReplyActivity : Activity() {
    private lateinit var input: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = IslandNotificationHub.pendingReply
        val prompt = IslandInput.pending
        if (target == null && prompt == null) {
            finish()
            return
        }
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply {
                setColor(0xFF09090B.toInt())
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), IslandHost.accent())
            }
        }
        root.addView(TextView(this).apply {
            text = prompt?.title ?: ("Ответ: " + (target?.label ?: ""))
            setTextColor(Color.WHITE)
            textSize = 16f
        })
        input = EditText(this).apply {
            hint = prompt?.hint ?: "Сообщение"
            if (prompt != null && prompt.prefill.isNotBlank()) setText(prompt.prefill)
            setHintTextColor(0x88FFFFFF.toInt())
            setTextColor(Color.WHITE)
            minLines = 2
            maxLines = 5
        }
        root.addView(input)
        // тон ответа: только для настоящего RemoteInput; текст подставляется, отправляешь сам
        if (prompt == null && IslandNotificationHub.pendingReply != null) {
            val tones = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(
                "Холодно" to listOf("Ок.", "Принял.", "Позже отвечу."),
                "Рофл" to listOf("АХАХ, это сильно 😂", "Так, я заинтригован, продолжай 😄", "Зафиксировал. Шедевр."),
                "Адекватно" to listOf("Понял, гляну и отпишу.", "Хорошо, спасибо! Отвечу чуть позже.", "Увидел, давай обсудим.")
            ).forEach { (name, variants) ->
                tones.addView(Button(this).apply {
                    text = name
                    setOnClickListener {
                        input.setText(variants.random())
                        input.setSelection(input.text.length)
                    }
                })
            }
            tones.addView(Button(this).apply {
                text = "ИИ-тон"
                setOnClickListener { button ->
                    val app = applicationContext as com.jarvis.app.JarvisApp
                    val fallback = "Увидел, отвечу чуть позже."
                    // контекст берём только из того чата, на который отвечаем
                    val message = IslandNotificationHub.pendingReply?.chatKey
                        ?.let { com.jarvis.app.v8.ConvBuffer.lines(it) }.orEmpty().joinToString("\n")
                    if (!IslandAi.hasKey(app) || message.isBlank()) {
                        input.setText(fallback)
                        input.setSelection(input.text.length)
                        return@setOnClickListener
                    }
                    button.isEnabled = false // защита от повторных тапов
                    IslandAi.launch {
                        val answer = runCatching {
                            IslandAi.ask(app, "Напиши один короткий адекватный ответ на сообщение. Только текст ответа.", message, 80)
                        }.getOrDefault("").ifBlank { fallback }
                        IslandAi.ui {
                            if (isFinishing || isDestroyed) return@ui
                            input.setText(answer)
                            input.setSelection(input.text.length)
                            button.isEnabled = true
                        }
                    }
                }
            })
            root.addView(android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(tones)
            })
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        row.addView(Button(this).apply {
            text = "Голос"
            setOnClickListener { dictate() }
        })
        row.addView(Button(this).apply {
            text = "Отмена"
            setOnClickListener { finish() }
        })
        row.addView(Button(this).apply {
            text = "Отправить"
            setOnClickListener { send() }
        })
        root.addView(row)
        setContentView(root)
        window.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        window.setGravity(Gravity.TOP)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    private fun dictate() {
        try {
            startActivityForResult(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU"),
                REQ_VOICE
            )
        } catch (_: Exception) {
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (text.isNotBlank()) input.setText(text)
        }
    }

    private fun send() {
        val p = IslandInput.pending
        if (p != null) {
            val t = input.text.toString().trim()
            if (t.isEmpty()) return
            IslandInput.pending = null
            p.onResult(t)
            finish()
            return
        }
        if (IslandNotificationHub.sendReply(this, input.text.toString())) finish()
    }

    companion object {
        private const val REQ_VOICE = 11

        fun start(ctx: Context) {
            try {
                ctx.startActivity(
                    Intent(ctx, IslandReplyActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                )
            } catch (_: Exception) {
            }
        }
    }
}
