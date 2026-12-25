package com.jarvis.app.cloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Отдельный подкласс нужен, чтобы в манифесте не было двух компонентов с одним именем
 * (рядом уже есть androidx.core.content.FileProvider с authorities ${applicationId}.files).
 */
class UpdateFileProvider : FileProvider()

/** Данные релиза GitHub, нужные для окна обновления. */
data class UpdateInfo(
    val version: String, // без префикса "v"
    val notes: String, // поле body релиза
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val pageUrl: String
)

/**
 * phase: idle | checking | uptodate | available | downloading | ready | error
 * hidden — пользователь нажал «Позже»: окно скрыто до следующего запуска или ручной проверки.
 */
data class UpdateState(
    val phase: String = "idle",
    val info: UpdateInfo? = null,
    val progress: Int = 0,
    val message: String = "",
    val hidden: Boolean = false,
    val lastCheckedMs: Long = 0L,
    val repo: String = GithubUpdater.GITHUB_REPO
)

/**
 * OTA-обновление через GitHub Releases на базе OkHttp (новых зависимостей нет):
 * GET /repos/{repo}/releases/latest → сравнение tag_name с текущей версией →
 * скачивание APK в cacheDir/updates/jarvis_update.apk → системная установка через FileProvider.
 */
object GithubUpdater {
    const val GITHUB_REPO = "birfort/Jarvis-"
    const val APP_VERSION = "11.0.0"

    private const val PREFS = "jarvis_updater"
    private const val K_REPO = "repo"
    private const val AUTO_INTERVAL_MS = 10 * 60_000L
    private const val APK_MIME = "application/vnd.android.package-archive"
    private val REPO_RE = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val VERSION_RE = Regex("(\\d+(?:\\.\\d+)*)")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _s = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _s.asStateFlow()

    private val http: OkHttpClient = SharedHttp.base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private var job: Job? = null

    // ===================== Настройки и версия =====================

    fun repo(ctx: Context): String {
        val saved = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_REPO, null)
        return if (saved != null && REPO_RE.matches(saved)) saved else GITHUB_REPO
    }

    /** Принимает «владелец/имя» или ссылку на репозиторий. false — формат не подошёл. */
    fun setRepo(ctx: Context, raw: String): Boolean {
        var s = raw.trim()
        s = s.removePrefix("https://github.com/").removePrefix("http://github.com/").removePrefix("github.com/")
        s = s.removeSuffix(".git").trim('/')
        if (!REPO_RE.matches(s)) return false
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_REPO, s).apply()
        _s.update { UpdateState(repo = s, lastCheckedMs = 0L) }
        return true
    }

    fun currentVersion(ctx: Context): String = try {
        val v = ctx.applicationContext.packageManager.getPackageInfo(ctx.applicationContext.packageName, 0).versionName
        if (v.isNullOrBlank()) APP_VERSION else v
    } catch (_: Exception) {
        APP_VERSION
    }

    /** "v10.1.0-beta" → [10, 1, 0]; нет цифр → null. */
    private fun parseVersion(raw: String): List<Int>? {
        val m = VERSION_RE.find(raw.trim().removePrefix("v").removePrefix("V")) ?: return null
        val parts = m.value.split('.').map { it.toIntOrNull() ?: 0 }
        return if (parts.isEmpty()) null else parts
    }

    private fun cleanVersion(raw: String): String {
        val p = parseVersion(raw) ?: return raw.trim().removePrefix("v").removePrefix("V")
        return p.joinToString(".")
    }

    private fun isNewer(remote: List<Int>, local: List<Int>): Boolean {
        val n = maxOf(remote.size, local.size)
        for (i in 0 until n) {
            val r = remote.getOrElse(i) { 0 }
            val l = local.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    // ===================== Проверка =====================

    private class Release(val tag: String, val notes: String, val apkUrl: String, val apkName: String, val apkSize: Long, val page: String)

    private class UpdaterException(message: String) : Exception(message)

    /** manual = true: ошибки и «уже последняя версия» видны пользователю; false: тихая проверка при запуске. */
    fun check(ctx: Context, manual: Boolean) {
        val app = ctx.applicationContext
        val cur = _s.value
        if (cur.phase == "checking" || cur.phase == "downloading") return
        if (!manual) {
            if (cur.phase == "available" || cur.phase == "ready") return
            if (System.currentTimeMillis() - cur.lastCheckedMs < AUTO_INTERVAL_MS) return
        }
        val repo = repo(app)
        _s.update { it.copy(phase = "checking", message = "", repo = repo) }
        job = scope.launch {
            try {
                val rel = fetchLatest(repo)
                val remote = parseVersion(rel.tag)
                val local = parseVersion(currentVersion(app)) ?: parseVersion(APP_VERSION) ?: listOf(0)
                val now = System.currentTimeMillis()
                when {
                    remote == null -> finishCheck(now, manual, "error", "У релиза нет номера версии (tag_name = «${rel.tag}»)")
                    !isNewer(remote, local) -> {
                        cleanCache(app)
                        finishCheck(now, manual, "uptodate", "Установлена последняя версия (v${currentVersion(app)})")
                    }
                    rel.apkUrl.isBlank() -> finishCheck(now, manual, "error", "Вышла v${cleanVersion(rel.tag)}, но APK в релизе не найден")
                    else -> {
                        val info = UpdateInfo(cleanVersion(rel.tag), rel.notes, rel.apkUrl, rel.apkName, rel.apkSize, rel.page)
                        _s.update { it.copy(phase = "available", info = info, progress = 0, message = "", hidden = false, lastCheckedMs = now) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finishCheck(System.currentTimeMillis(), manual, "error", e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun finishCheck(now: Long, manual: Boolean, phase: String, message: String) {
        if (manual) _s.update { it.copy(phase = phase, message = message, lastCheckedMs = now) }
        else _s.update { it.copy(phase = "idle", message = "", lastCheckedMs = now) }
    }

    private fun fetchLatest(repo: String): Release {
        val rq = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "birfort-updater/$APP_VERSION")
            .build()
        return try {
            http.newCall(rq).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    throw UpdaterException(
                        when (r.code) {
                            404 -> "В репозитории $repo нет опубликованных релизов"
                            403, 429 -> "Лимит запросов GitHub, попробуй позже"
                            else -> "GitHub ответил HTTP ${r.code}"
                        }
                    )
                }
                val o = JSONObject(text)
                var url = ""
                var name = ""
                var size = 0L
                val assets = o.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val n = a.optString("name")
                        if (n.endsWith(".apk", ignoreCase = true)) {
                            url = a.optString("browser_download_url")
                            name = n
                            size = a.optLong("size", 0L)
                            break
                        }
                    }
                }
                Release(o.optString("tag_name"), o.optString("body").trim(), url, name, size, o.optString("html_url"))
            }
        } catch (e: UpdaterException) {
            throw e
        } catch (e: IOException) {
            throw UpdaterException("Нет связи с GitHub")
        } catch (e: org.json.JSONException) {
            throw UpdaterException("GitHub вернул непонятный ответ")
        }
    }

    // ===================== Скачивание и установка =====================

    private fun updatesDir(ctx: Context): File = File(ctx.cacheDir, "updates")

    private fun apkFile(ctx: Context): File = File(updatesDir(ctx), "jarvis_update.apk")

    private fun cleanCache(ctx: Context) {
        try {
            updatesDir(ctx).listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    fun dismiss() {
        if (_s.value.phase != "downloading") _s.update { it.copy(hidden = true) }
    }

    /** «Обновить»: скачать (с прогрессом 0–100) и открыть системный установщик. Если файл уже скачан — только установка. */
    fun startUpdate(ctx: Context) {
        val app = ctx.applicationContext
        val cur = _s.value
        val info = cur.info ?: return
        if (cur.phase == "downloading" || cur.phase == "checking") return
        if (cur.phase == "ready" && apkFile(app).exists() && (info.apkSize <= 0L || apkFile(app).length() == info.apkSize)) {
            install(app)
            return
        }
        job = scope.launch {
            _s.update { it.copy(phase = "downloading", progress = 0, message = "", hidden = false) }
            try {
                download(app, info)
                _s.update { it.copy(phase = "ready", progress = 100, message = "") }
                withContext(Dispatchers.Main) { install(app) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _s.update { it.copy(phase = "error", message = "Не удалось скачать: " + (e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    private suspend fun download(ctx: Context, info: UpdateInfo) {
        val dir = updatesDir(ctx)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("нет доступа к кэшу приложения")
        cleanCache(ctx)
        val target = apkFile(ctx)
        val part = File(dir, "jarvis_update.apk.part")
        val rq = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", "birfort-updater/$APP_VERSION")
            .header("Accept", "application/octet-stream")
            .build()
        http.newCall(rq).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("пустой ответ сервера")
            val len = body.contentLength()
            val total: Long = if (len > 0L) len else info.apkSize
            var done = 0L
            var lastPct = -1
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0L) {
                            val pct = ((done * 100L) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                _s.update { it.copy(progress = pct) }
                            }
                        }
                    }
                }
            }
            if (total > 0L && done != total) throw IOException("файл скачан не полностью")
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) throw IOException("не удалось сохранить файл")
    }

    /** Системная установка. Если нет разрешения «Установка неизвестных приложений», открывает нужный экран настроек. */
    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val f = apkFile(app)
        if (!f.exists() || f.length() == 0L) {
            _s.update { it.copy(phase = "error", message = "Файл обновления не найден, скачай заново") }
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(i)
                _s.update { it.copy(phase = "ready", message = "Разреши установку из этого приложения и нажми «Установить» ещё раз", hidden = false) }
                return
            }
            val uri = FileProvider.getUriForFile(app, app.packageName + ".updateprovider", f)
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            app.startActivity(i)
            _s.update { it.copy(phase = "ready", message = "") }
        } catch (e: Exception) {
            _s.update { it.copy(phase = "error", message = "Не удалось открыть установщик: " + (e.message ?: e.javaClass.simpleName)) }
        }
    }
}
