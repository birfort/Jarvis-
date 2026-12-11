package com.jarvis.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.GitHubPublisher
import com.jarvis.app.brain.SiteGen
import com.jarvis.app.brain.SiteSlug
import com.jarvis.app.ui.theme.J
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object SiteHub {
    var html by mutableStateOf<String?>(null)
    var openSites by mutableStateOf(false)
    var panelRequest by mutableStateOf("")
    @Volatile var last: String = ""
    @Volatile var slug: String = ""
    @Volatile var pendingSlug: String = ""
    @Volatile var editHandler: ((String) -> Unit)? = null
}

class SiteItem(val file: File, val slug: String, val title: String, val time: Long, val url: String, val photos: List<String>)

object SiteStore {
    private fun dir(ctx: Context): File = File(ctx.filesDir, "sites").apply { mkdirs() }
    fun htmlFile(ctx: Context, slug: String): File = File(dir(ctx), slug + ".html")
    private fun metaFile(ctx: Context, slug: String): File = File(dir(ctx), slug + ".json")
    fun photosDir(ctx: Context, slug: String): File = File(dir(ctx), slug + "_photos")

    private fun readMeta(ctx: Context, slug: String): JSONObject = try {
        val f = metaFile(ctx, slug)
        if (f.exists()) JSONObject(f.readText()) else JSONObject()
    } catch (_: Exception) {
        JSONObject()
    }

    fun url(ctx: Context, slug: String): String = if (slug.isBlank()) "" else readMeta(ctx, slug).optString("url")

    fun setUrl(ctx: Context, slug: String, url: String) {
        try {
            val o = readMeta(ctx, slug)
            o.put("url", url)
            metaFile(ctx, slug).writeText(o.toString())
        } catch (_: Exception) {
        }
    }

    fun photos(ctx: Context, slug: String): List<String> {
        if (slug.isBlank()) return emptyList()
        val files = photosDir(ctx, slug).listFiles() ?: return emptyList()
        return files.map { it.name }.sortedBy { it.substringBefore('.').toIntOrNull() ?: 9999 }
    }

    fun addPhoto(ctx: Context, slug: String, bytes: ByteArray): String {
        val d = photosDir(ctx, slug).apply { mkdirs() }
        val next = (photos(ctx, slug).mapNotNull { it.substringBefore('.').toIntOrNull() }.maxOrNull() ?: 0) + 1
        val name = next.toString() + ".jpg"
        File(d, name).writeBytes(bytes)
        return name
    }

    fun uniqueSlug(ctx: Context, base: String): String {
        val b = base.ifBlank { "site_" + System.currentTimeMillis() }
        var s = b
        var i = 2
        while (htmlFile(ctx, s).exists()) {
            s = b + "_" + i
            i++
        }
        return s
    }

    fun titleOf(html: String): String {
        val m = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
        return if (m != null && m.groupValues[1].isNotBlank()) m.groupValues[1].trim() else "Без названия"
    }

    fun list(ctx: Context): List<SiteItem> {
        val files = dir(ctx).listFiles { f -> f.name.endsWith(".html") && f.name != "last.html" } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.map { f ->
            var title = "Без названия"
            try {
                val buf = ByteArray(6000)
                val n = f.inputStream().use { it.read(buf) }
                title = titleOf(String(buf, 0, if (n > 0) n else 0, Charsets.UTF_8))
            } catch (_: Exception) {
            }
            val slug = f.name.removeSuffix(".html")
            SiteItem(f, slug, title, f.lastModified(), url(ctx, slug), photos(ctx, slug))
        }
    }

    fun open(ctx: Context, item: SiteItem) {
        try {
            val html = item.file.readText()
            SiteHub.last = html
            SiteHub.slug = item.slug
            File(dir(ctx), "last.html").writeText(html)
            File(dir(ctx), "last.slug").writeText(item.slug)
            SiteHub.html = html
        } catch (_: Exception) {
        }
    }

    fun delete(ctx: Context, item: SiteItem) {
        try {
            item.file.delete()
            metaFile(ctx, item.slug).delete()
            photosDir(ctx, item.slug).deleteRecursively()
        } catch (_: Exception) {
        }
    }

    fun rename(ctx: Context, old: String, raw: String): String {
        val target = SiteSlug.clean(raw)
        if (target.isEmpty() || target == old) return old
        val ns = uniqueSlug(ctx, target)
        try {
            htmlFile(ctx, old).renameTo(htmlFile(ctx, ns))
            metaFile(ctx, old).renameTo(metaFile(ctx, ns))
            photosDir(ctx, old).renameTo(photosDir(ctx, ns))
            setUrl(ctx, ns, "")
            File(dir(ctx), "last.slug").writeText(ns)
        } catch (_: Exception) {
        }
        if (SiteHub.slug == old) SiteHub.slug = ns
        return ns
    }

    fun previewHtml(ctx: Context, slug: String, html: String): String {
        if (slug.isBlank()) return html
        var out = html
        for (name in photos(ctx, slug)) {
            if (!out.contains(name)) continue
            val bytes = try {
                File(photosDir(ctx, slug), name).readBytes()
            } catch (_: Exception) {
                continue
            }
            val uri = "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            for (q in listOf("\"", "'")) {
                out = out.replace(q + "./" + name + q, q + uri + q).replace(q + name + q, q + uri + q)
            }
            out = out.replace("(./" + name + ")", "(" + uri + ")").replace("(" + name + ")", "(" + uri + ")")
        }
        return out
    }

    fun zipForClient(ctx: Context, slug: String, html: String): File? {
        return try {
            val d = File(ctx.cacheDir, "share").apply { mkdirs() }
            val zip = File(d, slug.ifBlank { "site" } + ".zip")
            ZipOutputStream(zip.outputStream().buffered()).use { z ->
                z.putNextEntry(ZipEntry("index.html"))
                z.write(html.toByteArray(Charsets.UTF_8))
                z.closeEntry()
                for (name in photos(ctx, slug)) {
                    z.putNextEntry(ZipEntry(name))
                    z.write(File(photosDir(ctx, slug), name).readBytes())
                    z.closeEntry()
                }
            }
            zip
        } catch (_: Exception) {
            null
        }
    }
}

object SiteExport {
    fun saveToDownloads(ctx: Context, html: String): String {
        val name = "birfort_site_" + System.currentTimeMillis() + ".html"
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues()
                values.put(MediaStore.Downloads.DISPLAY_NAME, name)
                values.put(MediaStore.Downloads.MIME_TYPE, "text/html")
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return "Не удалось создать файл в «Загрузках»."
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                "Сохранено в «Загрузки»: " + name
            } else {
                val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
                dir.mkdirs()
                File(dir, name).writeText(html)
                "Сохранено: " + File(dir, name).absolutePath
            }
        } catch (e: Exception) {
            "Не удалось сохранить: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    fun share(ctx: Context, html: String) {
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_SUBJECT, "Сайт Birfort")
        i.putExtra(Intent.EXTRA_TEXT, html)
        val chooser = Intent.createChooser(i, "Отправить код сайта")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(chooser)
    }

    fun shareZip(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val i = Intent(Intent.ACTION_SEND)
        i.type = "application/zip"
        i.putExtra(Intent.EXTRA_STREAM, uri)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(i, "Отправить архив сайта")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(chooser)
    }
}

@Composable
fun SitePreview(html: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as JarvisApp
    val j = J()
    val slug = SiteHub.slug
    var note by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf(SiteHub.panelRequest) }
    var editText by remember { mutableStateOf("") }
    var owner by remember { mutableStateOf(app.prefs.ghOwner()) }
    var repo by remember { mutableStateOf(app.prefs.ghRepo()) }
    var token by remember { mutableStateOf("") }
    var hasToken by remember { mutableStateOf(app.secure.githubToken().isNotBlank()) }
    var publishing by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(SiteStore.url(ctx, slug)) }
    var photos by remember { mutableStateOf(SiteStore.photos(ctx, slug)) }
    var offer by remember { mutableStateOf("") }
    var offerBusy by remember { mutableStateOf(false) }
    val shown = remember(html, slug, photos) { SiteStore.previewHtml(ctx, slug, html) }
    LaunchedEffect(Unit) { SiteHub.panelRequest = "" }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val s = SiteHub.slug
        if (s.isBlank()) {
            note = "Сначала создайте сайт."
        } else {
            Thread {
                var added = 0
                for (u in uris.take(12)) {
                    val a = AttachHelper.load(ctx, u) ?: continue
                    val name = SiteStore.addPhoto(ctx, s, a.bytes)
                    photos = SiteStore.photos(ctx, s)
                    added++
                    val tk = app.secure.githubToken()
                    if (tk.isNotBlank()) {
                        try {
                            GitHubPublisher.uploadFile(app.prefs.ghOwner(), app.prefs.ghRepo(), tk, s + "/" + name, a.bytes)
                        } catch (e: Exception) {
                            note = "Фото " + name + " сохранено на телефоне, на GitHub не загрузилось: " + (e.message ?: "")
                        }
                    }
                }
                if (added > 0) note = "Добавлено фото: " + added + ". Файлы: " + SiteStore.photos(ctx, s).joinToString(", ")
            }.start()
        }
    }

    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Color(0xFF080A0D)).statusBarsPadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF101318).copy(alpha = 0.88f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                .horizontalScroll(rememberScrollState())
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            JOutlinedButton(onClick = onClose) { Text("Закрыть") }
            JButton(onClick = { panel = if (panel == "edit") "" else "edit" }) { Text("Изменить") }
            JButton(onClick = { panel = if (panel == "photos") "" else "photos" }) { Text("Фото на сайт") }
            JButton(onClick = { panel = if (panel == "publish") "" else "publish" }) { Text("В интернет") }
            JOutlinedButton(onClick = {
                val z = SiteStore.zipForClient(ctx, SiteHub.slug, html)
                if (z != null) SiteExport.shareZip(ctx, z) else note = "Не удалось собрать архив."
            }) { Text("ZIP клиенту") }
            JOutlinedButton(onClick = { note = SiteExport.saveToDownloads(ctx, html) }) { Text("В Загрузки") }
            JOutlinedButton(onClick = { SiteExport.share(ctx, html) }) { Text("Отправить код") }
        }
        if (note.isNotBlank()) Text(note, color = j.ok, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
        if (panel == "edit") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF11151B).copy(alpha = 0.92f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Что изменить? Правки точечные: дизайн и код сохраняются.", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Например: поменяй цены на латте и капучино, добавь номер телефона") },
                    colors = fieldColors(),
                    maxLines = 4
                )
                JButton(onClick = {
                    val t = editText.trim()
                    if (t.isNotEmpty()) {
                        panel = ""
                        editText = ""
                        SiteHub.editHandler?.invoke(t)
                    }
                }) { Text("Применить") }
            }
        }
        if (panel == "photos") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF11151B).copy(alpha = 0.92f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "Фото клиента сохраняются как 1.jpg, 2.jpg … рядом с сайтом (и загружаются на GitHub, если настроена публикация).",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp
                )
                Text(if (photos.isEmpty()) "Фото пока нет." else "Файлы: " + photos.joinToString(", "), color = Color.White, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JButton(onClick = { pick.launch("image/*") }) { Text("Добавить фото") }
                    JOutlinedButton(onClick = {
                        if (photos.isNotEmpty()) {
                            panel = ""
                            SiteHub.editHandler?.invoke(
                                "Вставь фотографии клиента: файлы " + photos.joinToString(", ") +
                                    ". Используй относительные пути (src=\"1.jpg\" и так далее) в карточках, витрине и галерее «Наші роботи», распредели их осмысленно. Остальное не меняй."
                            )
                        }
                    }) { Text("Вставить фото в сайт") }
                }
            }
        }
        if (panel == "publish") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF11151B).copy(alpha = 0.92f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "Публикация через GitHub Pages: ваш_ник.github.io/репозиторий/" + (if (slug.isBlank()) "название_сайта" else slug) + "/",
                    color = Color.White,
                    fontSize = 12.sp
                )
                if (!hasToken) {
                    Text(
                        "Один раз: 1) создайте публичный репозиторий на GitHub. 2) Создайте Fine-grained token с правами Contents и Pages: Read and write. 3) Впишите данные ниже.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                    OutlinedTextField(value = owner, onValueChange = { owner = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Ник на GitHub") }, colors = fieldColors(), singleLine = true)
                    OutlinedTextField(value = repo, onValueChange = { repo = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Репозиторий") }, colors = fieldColors(), singleLine = true)
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Токен") },
                        colors = fieldColors(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    JButton(onClick = {
                        if (owner.isNotBlank() && repo.isNotBlank() && token.isNotBlank()) {
                            app.prefs.setGhOwner(owner)
                            app.prefs.setGhRepo(repo)
                            app.secure.setGithubToken(token)
                            token = ""
                            hasToken = true
                            note = "Доступ сохранён (токен хранится зашифрованным)."
                        } else {
                            note = "Заполните ник, репозиторий и токен."
                        }
                    }) { Text("Сохранить доступ") }
                } else {
                    Text("Репозиторий: " + app.prefs.ghOwner() + "/" + app.prefs.ghRepo(), color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                    JButton(onClick = {
                        if (!publishing) {
                            publishing = true
                            note = "Публикую…"
                            Thread {
                                try {
                                    val s = if (SiteHub.slug.isBlank()) {
                                        SiteSlug.fromHtml(html, "").ifBlank { "site_" + System.currentTimeMillis() }
                                    } else {
                                        SiteHub.slug
                                    }
                                    SiteHub.slug = s
                                    val o = app.prefs.ghOwner()
                                    val r = app.prefs.ghRepo()
                                    val tk = app.secure.githubToken()
                                    val link = GitHubPublisher.publish(o, r, tk, s, html)
                                    for (name in SiteStore.photos(ctx, s)) {
                                        GitHubPublisher.uploadFile(o, r, tk, s + "/" + name, File(SiteStore.photosDir(ctx, s), name).readBytes())
                                    }
                                    SiteStore.setUrl(ctx, s, link)
                                    SiteGen.lastGeneratedSiteUrl = link
                                    url = link
                                    note = "Опубликовано. Ссылка заработает через 1–2 минуты."
                                } catch (e: Exception) {
                                    note = "Не удалось опубликовать: " + (e.message ?: e.javaClass.simpleName)
                                }
                                publishing = false
                            }.start()
                        }
                    }) { Text(if (publishing) "Публикую…" else "Опубликовать") }
                    JOutlinedButton(onClick = {
                        app.secure.setGithubToken("")
                        hasToken = false
                    }) { Text("Сменить токен") }
                }
                if (url.isNotBlank()) {
                    Text(url, color = j.accent, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        JOutlinedButton(onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("site", url))
                            note = "Ссылка скопирована."
                        }) { Text("Копировать") }
                        JOutlinedButton(onClick = {
                            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ctx.startActivity(i)
                        }) { Text("Открыть") }
                        JButton(onClick = {
                            if (!offerBusy) {
                                offerBusy = true
                                note = "Пишу текст клиенту…"
                                Thread {
                                    try {
                                        val msg = SiteGen.offer(app.secure.config(), SiteStore.titleOf(html), url)
                                        offer = msg
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("offer", msg))
                                        note = "Текст клиенту готов и скопирован."
                                    } catch (e: Exception) {
                                        note = "Не получилось написать текст: " + (e.message ?: e.javaClass.simpleName)
                                    }
                                    offerBusy = false
                                }.start()
                            }
                        }) { Text(if (offerBusy) "Пишу…" else "Текст клиенту") }
                    }
                }
                if (offer.isNotBlank()) {
                    Text(offer, color = Color.White, fontSize = 13.sp)
                    JOutlinedButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("offer", offer))
                        note = "Текст скопирован."
                    }) { Text("Копировать текст") }
                }
            }
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    tag = shown.hashCode()
                    loadDataWithBaseURL(null, shown, "text/html", "utf-8", null)
                }
            },
            update = { w ->
                if (w.tag != shown.hashCode()) {
                    w.tag = shown.hashCode()
                    w.loadDataWithBaseURL(null, shown, "text/html", "utf-8", null)
                }
            }
        )
    }
}
