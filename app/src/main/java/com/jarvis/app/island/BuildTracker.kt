package com.jarvis.app.island

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.jarvis.app.JarvisApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Следит за последним запуском GitHub Actions: прогресс сборки и баннер с установкой APK. */
object BuildTracker {
    private var job: Job? = null
    private var lastDoneId = -1L
    @Volatile var building = false
        private set
    private var seenFirst = false
    private var activeRepo = ""
    private val repoRe = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val main = Handler(Looper.getMainLooper())
    private var dlReceiver: BroadcastReceiver? = null
    private var dlId = -1L
    private var dlTimeout: Runnable? = null
    private val timeFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    }

    /** Отписывает ожидание загрузки APK. Только Main. */
    fun cleanup() {
        dlTimeout?.let { main.removeCallbacks(it) }
        dlTimeout = null
        val app = IslandHost.app()
        dlReceiver?.let {
            try {
                app?.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        dlReceiver = null
        dlId = -1L
    }

    fun sync() {
        val app = IslandHost.app() ?: return
        val want = IslandPrefs.b("ghOn") && IslandHost.active
        if (!want) {
            job?.cancel()
            job = null
            IslandBus.remove("build")
            building = false
            cleanup()
            return
        }
        val repo = IslandPrefs.s("ghRepo").trim()
        if (!repoRe.matches(repo)) {
            job?.cancel()
            job = null
            IslandBus.remove("build")
            building = false
            return
        }
        if (job?.isActive == true && repo == activeRepo) return
        job?.cancel()
        activeRepo = repo
        seenFirst = false
        job = IslandAi.launch { loop(app, repo) }
    }

    private suspend fun loop(app: JarvisApp, repo: String) {
        var denied = 0
        while (true) {
            var active = false
            var status = 0
            try {
                val run = fetchRun(app, repo) { status = it }
                if (run != null) active = handle(app, repo, run)
            } catch (_: Exception) {
            }
            building = active
            // нет доступа или репозитория: не долбим API каждые 90 с
            denied = if (status == 401 || status == 403 || status == 404) denied + 1 else 0
            delay(
                when {
                    denied == 1 -> 10 * 60_000L
                    denied > 1 -> 15 * 60_000L
                    active -> 12_000L
                    else -> 90_000L
                }
            )
        }
    }

    private fun request(app: JarvisApp, url: String, onStatus: (Int) -> Unit = {}): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "birfort/4.0")
            val token = app.secure.githubToken()
            if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $token")
            val code = c.responseCode
            onStatus(code)
            if (code in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } catch (_: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    private fun fetchRun(app: JarvisApp, repo: String, onStatus: (Int) -> Unit): JSONObject? {
        val raw = request(app, "https://api.github.com/repos/$repo/actions/runs?per_page=1", onStatus) ?: return null
        return JSONObject(raw).optJSONArray("workflow_runs")?.optJSONObject(0)
    }

    private fun parseTime(s: String): Long = try {
        timeFormat.get()?.parse(s)?.time ?: 0L
    } catch (_: Exception) {
        0L
    }

    /** Возвращает true, пока сборка идёт. */
    private fun handle(app: JarvisApp, repo: String, run: JSONObject): Boolean {
        val id = run.optLong("id")
        val status = run.optString("status")
        val name = run.optString("display_title").ifBlank { run.optString("name") }
        val page = run.optString("html_url")
        if (status == "queued" || status == "in_progress" || status == "waiting" || status == "pending") {
            seenFirst = true
            IslandAi.ui {
                IslandBus.post(IslandItem("build", Kind.BUILD).apply {
                    title = if (status == "in_progress") "Сборка идёт" else "Сборка в очереди"
                    indeterminate = true
                    whenMs = parseTime(run.optString("run_started_at")).takeIf { it > 0 } ?: System.currentTimeMillis()
                    val sec = ((System.currentTimeMillis() - whenMs) / 1000).coerceAtLeast(0)
                    subtitle = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')} · $name"
                    actions = listOf(IslandAction("Открыть", Tone.NEUTRAL, dismissAfter = false) { open(app, page) })
                })
            }
            return true
        }
        IslandAi.ui { IslandBus.remove("build") }
        if (!seenFirst) {
            seenFirst = true
            lastDoneId = id
            return false
        }
        if (id == lastDoneId) return false
        lastDoneId = id
        val ok = run.optString("conclusion") == "success"
        IslandAi.ui {
            ChargeSparks.play(app, if (ok) 1 else 2)
            IslandBus.post(IslandItem("build_done", Kind.SITE_READY).apply {
                title = if (ok) "Сборка готова" else "Сборка упала"
                subtitle = name
                body = if (ok) "APK можно скачать и установить." else "Откройте лог, чтобы увидеть ошибку."
                ttlMs = 60_000L
                actions = if (ok) listOf(
                    IslandAction("Скачать APK", Tone.POSITIVE) { downloadApk(app, repo, page) },
                    IslandAction("Открыть", Tone.NEUTRAL) { open(app, page) }
                ) else listOf(IslandAction("Открыть лог", Tone.DANGER) { open(app, page) })
            })
        }
        return false
    }

    private fun open(app: JarvisApp, url: String) {
        try {
            app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    private fun downloadApk(app: JarvisApp, repo: String, fallback: String) {
        IslandAi.launch {
            val raw = request(app, "https://api.github.com/repos/$repo/releases/latest")
            var url = ""
            var name = "birfort.apk"
            if (raw != null) {
                val assets = JSONObject(raw).optJSONArray("assets")
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        url = a.optString("browser_download_url")
                        name = a.optString("name")
                        break
                    }
                }
            }
            if (url.isBlank()) {
                IslandAi.ui {
                    IslandApi.note("Сборка", "APK в релизе не найден. Открываю страницу сборки.")
                    open(app, fallback)
                }
                return@launch
            }
            IslandAi.ui {
                try {
                    val dm = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val req = DownloadManager.Request(Uri.parse(url))
                        .setTitle(name)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, name)
                    cleanup() // прежний receiver не должен остаться висеть
                    val id = dm.enqueue(req)
                    IslandApi.note("Загрузка", "Скачиваю $name…", 4000L)
                    val r = object : BroadcastReceiver() {
                        override fun onReceive(c: Context, i: Intent) {
                            if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != id) return
                            cleanup()
                            val uri = dm.getUriForDownloadedFile(id) ?: return
                            try {
                                app.startActivity(
                                    Intent(Intent.ACTION_VIEW)
                                        .setDataAndType(uri, "application/vnd.android.package-archive")
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                )
                            } catch (_: Exception) {
                            }
                        }
                    }
                    ContextCompat.registerReceiver(app, r, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED)
                    dlReceiver = r
                    dlId = id
                    val timeout = Runnable { if (dlId == id) cleanup() }
                    dlTimeout = timeout
                    main.postDelayed(timeout, 15 * 60_000L)
                } catch (e: Exception) {
                    IslandApi.note("Сборка", "Не удалось скачать: " + (e.message ?: ""))
                    open(app, fallback)
                }
            }
        }
    }
}
