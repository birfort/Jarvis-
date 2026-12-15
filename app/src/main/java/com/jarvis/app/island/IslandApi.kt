package com.jarvis.app.island

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.jarvis.app.JarvisApp
import com.jarvis.app.MainActivity
import com.jarvis.app.ui.SiteHub

/** Тонкий слой, через который остальное приложение показывает карточки в острове. */
object IslandApi {
    private const val ANSWER_ID = "answer"
    private const val SITE_ID = "site"

    fun enabled(ctx: Context): Boolean = IslandPrefs.enabled(ctx) && Settings.canDrawOverlays(ctx)

    fun openMain(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        } catch (_: Exception) {
        }
    }

    // ---- ответ ИИ ----

    /** Короткое сообщение без кнопок. */
    fun note(title: String, body: String, ttl: Long = 5000L) {
        IslandBus.post(IslandItem("note", Kind.TEST).apply {
            this.title = title
            this.body = body
            ttlMs = ttl
        })
    }

    fun answer(app: JarvisApp, text: String, cardTitle: String = "Birfort", cardSub: String = "Ответ") {
        if (!enabled(app)) return
        val clean = text.trim()
        if (clean.isEmpty()) return
        var speaking = false
        val item = IslandItem(ANSWER_ID, Kind.ANSWER).apply {
            title = cardTitle
            subtitle = cardSub
            body = clean
            ttlMs = 30_000L
            actions = listOf(
                IslandAction("Озвучить", Tone.ACCENT, dismissAfter = false) {
                    if (speaking) {
                        app.tts.stop()
                        speaking = false
                    } else {
                        speaking = true
                        app.tts.speak(clean)
                    }
                    IslandBus.get(ANSWER_ID)?.let { cur ->
                        cur.actions = listOf(
                            cur.actions[0].let { a ->
                                IslandAction(if (speaking) "Стоп" else "Озвучить", a.tone, false, a.run)
                            },
                            cur.actions[1]
                        )
                        cur.shownAt = android.os.SystemClock.elapsedRealtime()
                        IslandBus.touch()
                    }
                },
                IslandAction("Копировать", Tone.NEUTRAL, dismissAfter = false) {
                    val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("birfort", clean))
                }
            )
        }
        IslandBus.post(item)
    }

    // ---- генерация сайта ----

    fun siteProgress(text: String = "Генерация сайта...") {
        IslandBus.post(IslandItem(SITE_ID, Kind.SITE_PROGRESS).apply {
            title = text
            indeterminate = true
        })
    }

    fun siteFailed() {
        IslandBus.remove(SITE_ID)
    }

    fun siteReady(app: JarvisApp, html: String, slug: String, pageTitle: String) {
        if (!enabled(app)) return
        IslandBus.post(IslandItem(SITE_ID, Kind.SITE_READY).apply {
            title = "Сайт готов"
            subtitle = pageTitle.ifBlank { slug }
            body = "Откройте предпросмотр или выложите сайт в интернет."
            ttlMs = 30_000L
            actions = listOf(
                IslandAction("Открыть", Tone.ACCENT) {
                    openMain(app)
                    SiteHub.html = html
                },
                IslandAction("В интернет", Tone.POSITIVE) {
                    publishSite(app, html, slug)
                }
            )
        })
    }

    private fun publishSite(app: JarvisApp, html: String, slug: String) {
        val token = app.secure.githubToken()
        if (token.isBlank()) {
            // токена нет — открываем окно сайта, там можно выбрать способ публикации
            openMain(app)
            SiteHub.html = html
            return
        }
        IslandBus.post(IslandItem(SITE_ID, Kind.SITE_PROGRESS).apply {
            title = "Публикую сайт..."
            indeterminate = true
        })
        Thread {
            try {
                val link = com.jarvis.app.brain.GitHubPublisher.publish(app.prefs.ghOwner(), app.prefs.ghRepo(), token, slug, html)
                com.jarvis.app.ui.SiteStore.setUrl(app, slug, link)
                com.jarvis.app.brain.SiteGen.lastGeneratedSiteUrl = link
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    IslandBus.post(IslandItem(SITE_ID, Kind.SITE_READY).apply {
                        title = "Сайт опубликован"
                        subtitle = link
                        body = "Ссылка заработает через 1–2 минуты."
                        ttlMs = 12_000L
                        actions = listOf(
                            IslandAction("Открыть", Tone.ACCENT) {
                                try {
                                    app.startActivity(
                                        Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (_: Exception) {
                                }
                            },
                            IslandAction("Копировать", Tone.NEUTRAL) {
                                val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("birfort", link))
                            }
                        )
                    })
                }
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    IslandBus.post(IslandItem(SITE_ID, Kind.SITE_READY).apply {
                        title = "Не удалось опубликовать"
                        subtitle = ""
                        body = e.message ?: e.javaClass.simpleName
                        ttlMs = 8000L
                    })
                }
            }
        }.start()
    }

    // ---- тест из панели ----

    fun test(app: JarvisApp) {
        OverlayIslandService.start(app)
        IslandHost.ensure(app)
        IslandBus.post(IslandItem("test", Kind.TEST).apply {
            title = "Динамический остров"
            subtitle = "Тест"
            body = "Остров работает. Свайп вверх — скрыть, долгое нажатие — открыть Birfort."
            ttlMs = 4000L
        })
    }
}
