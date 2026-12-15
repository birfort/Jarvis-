package com.jarvis.app.island

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import com.jarvis.app.JarvisApp

/** Умный буфер обмена: ссылки на медиа, код и ошибки с кнопкой «Пофиксить ИИ», быстрый пробив. */
object IslandClip {
    private var cm: ClipboardManager? = null
    private var listener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var lastText = ""
    private var lastAt = 0L
    private var ignoreUntil = 0L

    private val mediaLink = Regex(
        """^https?://(?:www\.|m\.|music\.|vm\.|vt\.|on\.)?(?:youtube\.com|youtu\.be|soundcloud\.com|tiktok\.com)/\S+$""",
        RegexOption.IGNORE_CASE
    )
    private val stack = Regex("""(?m)^\s+at\s+[\w.<>]+\(|Exception|Traceback \(most recent|^e: file:|FATAL EXCEPTION|panic:|error:""")

    fun start(ctx: Context) {
        if (listener != null) return
        val app = ctx.applicationContext
        val m = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val l = ClipboardManager.OnPrimaryClipChangedListener { onChanged(app) }
        try {
            m.addPrimaryClipChangedListener(l)
            cm = m
            listener = l
        } catch (_: Exception) {
        }
    }

    fun stop() {
        try {
            listener?.let { cm?.removePrimaryClipChangedListener(it) }
        } catch (_: Exception) {
        }
        listener = null
    }

    private fun enabled() = IslandPrefs.b("clipLinks") || IslandPrefs.b("clipFix") || IslandPrefs.b("lkAuto") || IslandPrefs.b("clipSmart")

    private fun onChanged(app: Context) {
        if (System.currentTimeMillis() < ignoreUntil || !enabled()) return
        val text = try {
            cm?.primaryClip?.getItemAt(0)?.coerceToText(app)?.toString()
        } catch (_: Exception) {
            null
        }
        if (text.isNullOrBlank()) {
            // Android 10+ не отдаёт буфер из фона: на миг берём фокус прозрачным окном
            if (Build.VERSION.SDK_INT >= 29) ClipProbeActivity.start(app)
            return
        }
        handle(app, text, false)
    }

    fun setClipboard(app: Context, text: String) {
        ignoreUntil = System.currentTimeMillis() + 2500
        try {
            (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("birfort", text))
        } catch (_: Exception) {
        }
    }

    // «Машина времени» буфера: последние элементы только в памяти, без записи на диск
    private val history = ArrayList<String>()
    private val pocket = ArrayList<String>()

    fun historyItems(): List<String> = history.toList()

    fun clearHistory() {
        history.clear()
    }

    private fun remember(text: String) {
        if (text.length > 2000) return
        history.remove(text)
        history.add(0, text)
        val cap = IslandPrefs.i("clipN").coerceIn(5, 20)
        while (history.size > cap) history.removeAt(history.size - 1)
    }

    fun showQr(app: JarvisApp, text: String) {
        val bmp = QrMaker.make(text)
        if (bmp == null) {
            IslandApi.note("QR", "Не удалось построить QR-код.")
            return
        }
        IslandBus.post(IslandItem("qr", Kind.QR).apply {
            title = "QR-код"
            subtitle = text.take(48)
            image = bmp
            ttlMs = 45_000L
            actions = listOf(IslandAction("Копировать текст", Tone.NEUTRAL, dismissAfter = false) { setClipboard(app, text) })
        })
    }

    private fun showPocket(app: JarvisApp) {
        IslandBus.post(IslandItem("pocket", Kind.CLIP).apply {
            title = "Карман: " + pocket.size + " из 5"
            subtitle = "Копируйте дальше — фрагменты копятся"
            body = pocket.mapIndexed { i, s -> "${i + 1}. " + s.replace('\n', ' ').take(40) }.joinToString("\n")
            ttlMs = 12_000L
            actions = listOf(
                IslandAction("Вставить следующий", Tone.ACCENT, dismissAfter = false) {
                    if (pocket.isEmpty()) {
                        IslandApi.note("Карман", "Пусто.")
                    } else {
                        setClipboard(app, pocket.removeAt(0))
                        if (pocket.isEmpty()) IslandApi.note("Карман", "Фрагмент в буфере. Больше ничего нет.") else showPocket(app)
                    }
                },
                IslandAction("Выключить", Tone.DANGER) {
                    IslandPrefs.set(app, "pocket", false, refresh = false)
                    pocket.clear()
                }
            )
        })
    }

    private fun showText(app: JarvisApp, text: String) {
        IslandBus.post(IslandItem("clip", Kind.CLIP).apply {
            title = "Текст скопирован"
            subtitle = "${text.length} симв."
            body = text.take(110)
            ttlMs = 7000L
            actions = listOf(
                IslandAction("В QR", Tone.ACCENT, dismissAfter = false) { showQr(app, text) },
                IslandAction("В карман", Tone.NEUTRAL) {
                    IslandPrefs.set(app, "pocket", true, refresh = false)
                    pocket.clear()
                    pocket += text
                    showPocket(app)
                }
            )
        })
    }

    fun handle(ctx: Context, raw: String, force: Boolean, mode: String = "") {
        val app = ctx.applicationContext as? JarvisApp ?: return
        val text = raw.trim()
        if (mode == "qr") {
            if (text.isEmpty()) IslandApi.note("QR", "Буфер обмена пуст.") else showQr(app, text)
            return
        }
        if (text.isEmpty()) {
            if (force) promptLookup(app)
            return
        }
        if (!force) {
            // v8.0: номер карты не сохраняем в историю буфера
            if (!com.jarvis.app.v8.ClipSmart.isCard(text)) remember(text)
            if (IslandPrefs.b("pocket")) {
                if (pocket.size >= 5) pocket.removeAt(0)
                pocket += text
                showPocket(app)
                return
            }
        }
        val now = System.currentTimeMillis()
        if (!force && text == lastText && now - lastAt < 4000) return
        lastText = text
        lastAt = now
        if (!force && IslandPrefs.b("clipLinks") && mediaLink.matches(text)) {
            showLink(app, text)
            return
        }
        // v8.0: умный анализатор — код подтверждения, трек-номер, номер карты, обычная ссылка
        if (!force && IslandPrefs.b("clipSmart")) {
            val hit = com.jarvis.app.v8.ClipSmart.classify(text)
            if (hit != null) {
                com.jarvis.app.v8.ClipSmart.show(app, hit)
                return
            }
        }
        if (!force && IslandPrefs.b("clipFix") && looksLikeCode(text)) {
            showFix(app, text)
            return
        }
        val d = Lookup.detect(text)
        if (d != null && (force || (IslandPrefs.b("lkAuto") && Lookup.typeEnabled(d.first)))) {
            Lookup.start(app, d.first, d.second)
            return
        }
        if (!force && IslandPrefs.b("clipTranslate") && looksForeign(text)) {
            translateCopied(app, text)
            return
        }
        if (!force && IslandPrefs.b("clipAny")) {
            showText(app, text)
            return
        }
        if (force) promptLookup(app)
    }

    /** Иностранный текст: есть буквы не кириллицей (3+), без ссылок и кода. */
    private fun looksForeign(text: String): Boolean {
        if (text.length !in 2..300 || text.startsWith("http", true) || looksLikeCode(text)) return false
        var letters = 0
        var cyr = 0
        for (ch in text) if (ch.isLetter()) {
            letters++
            if (ch in 'а'..'я' || ch in 'А'..'Я' || ch == 'ё' || ch == 'Ё') cyr++
        }
        return letters >= 3 && cyr * 5 < letters
    }

    /** Перевод скопированного слова или фразы: остров раскрывается на 5 секунд с кнопкой озвучки. */
    private fun translateCopied(app: JarvisApp, text: String) {
        IslandAi.launch {
            val ru = try {
                VideoSubTranslator.translateBlocking(text)
            } catch (_: Exception) {
                null
            }
            if (ru.isNullOrBlank() || ru.equals(text, true)) return@launch
            IslandAi.ui {
                IslandBus.post(IslandItem("tr", Kind.ANSWER).apply {
                    title = "Перевод"
                    subtitle = text.take(40)
                    body = ru
                    ttlMs = 5000L
                    actions = listOf(
                        IslandAction("Озвучить", Tone.ACCENT, dismissAfter = false) {
                            app.tts.speak(ru)
                            IslandBus.get("tr")?.shownAt = android.os.SystemClock.elapsedRealtime()
                            IslandBus.touch()
                        },
                        IslandAction("Копировать", Tone.NEUTRAL, dismissAfter = false) { setClipboard(app, ru) }
                    )
                })
            }
        }
    }

    private fun promptLookup(app: JarvisApp) {
        IslandInput.request(app, "Быстрый пробив", "Номер, IP, домен или @ник") { v -> Lookup.auto(app, v) }
    }

    private fun looksLikeCode(text: String): Boolean {
        if (text.length < 20) return false
        val lines = text.lines()
        val codeish = lines.size >= 3 && lines.count {
            it.contains("{") || it.contains(";") || it.trimStart().startsWith("def ") ||
                it.contains("fun ") || it.contains("=>") || it.contains("import ")
        } >= 2
        return stack.containsMatchIn(text) || codeish
    }

    private fun cleanLink(url: String): String {
        val u = Uri.parse(url)
        val q = u.queryParameterNames.filter { it !in setOf("si", "feature", "pp", "utm_source", "utm_medium", "utm_campaign", "is_from_webapp", "sender_device", "sender_web_id") && !it.startsWith("utm_") }
        val b = u.buildUpon().clearQuery()
        for (k in q) for (v in u.getQueryParameters(k)) b.appendQueryParameter(k, v)
        return b.build().toString()
    }

    private fun showLink(app: JarvisApp, url: String) {
        val host = when {
            url.contains("youtu", true) -> "YouTube"
            url.contains("soundcloud", true) -> "SoundCloud"
            else -> "TikTok"
        }
        IslandBus.post(IslandItem("clip", Kind.CLIP).apply {
            title = "Ссылка скопирована"
            subtitle = host
            body = url.take(110)
            ttlMs = 8000L
            actions = listOf(
                IslandAction("Открыть", Tone.ACCENT) {
                    try {
                        app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                    }
                },
                IslandAction("Очистить ссылку", Tone.NEUTRAL) { setClipboard(app, cleanLink(url)) },
                IslandAction("В QR", Tone.NEUTRAL, dismissAfter = false) { showQr(app, url) }
            )
        })
    }

    private fun showFix(app: JarvisApp, code: String) {
        IslandBus.post(IslandItem("clip", Kind.CLIP).apply {
            title = "Скопирован код или ошибка"
            subtitle = "ИИ может исправить"
            body = code.lines().firstOrNull { it.isNotBlank() }.orEmpty().take(110)
            ttlMs = 9000L
            actions = listOf(
                IslandAction("Пофиксить ИИ", Tone.ACCENT) { fix(app, code) },
                IslandAction("В QR", Tone.NEUTRAL, dismissAfter = false) { showQr(app, code) }
            )
        })
    }

    private fun fix(app: JarvisApp, code: String) {
        if (!IslandAi.hasKey(app)) {
            IslandApi.note("ИИ", "Нужен API-ключ в настройках приложения.")
            return
        }
        IslandBus.post(IslandItem("answer", Kind.ANSWER).apply {
            title = "Пофиксить ИИ"
            subtitle = "Думаю…"
            indeterminate = true
        })
        IslandAi.launch {
            val out = try {
                IslandAi.ask(
                    app,
                    "Ты старший разработчик. Исправь код или ошибку. Сначала верни исправленный код целиком в одном блоке, затем 1–2 строки пояснения. Без вступлений.",
                    code, 1100
                )
            } catch (e: Exception) {
                IslandAi.ui { IslandApi.note("ИИ", e.message ?: "Ошибка модели.") }
                return@launch
            }
            IslandAi.ui {
                setClipboard(app, out)
                IslandApi.answer(app, out, "Пофиксить ИИ", "Результат уже в буфере")
            }
        }
    }
}

/** Прозрачное окно на долю секунды: даёт фокус, чтобы прочитать буфер обмена в Android 10+. */
class ClipProbeActivity : Activity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        done = true
        val text = try {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        } catch (_: Exception) {
            ""
        }
        IslandClip.handle(applicationContext, text, intent.getBooleanExtra("force", false), intent.getStringExtra("mode").orEmpty())
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        fun start(ctx: Context, force: Boolean = false, mode: String = "") {
            try {
                ctx.startActivity(
                    Intent(ctx, ClipProbeActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                        .putExtra("force", force)
                        .putExtra("mode", mode)
                )
            } catch (_: Exception) {
            }
        }
    }
}
