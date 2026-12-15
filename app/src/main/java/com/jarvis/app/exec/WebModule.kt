package com.jarvis.app.exec

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.jarvis.app.model.ModuleResult
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.Locale

object WebModule {
    private val allowedTermuxFiles = setOf("morning.sh", "night.sh", "silence.sh")

    fun searchGoogle(context: Context, query: String): ModuleResult {
        val q = query.trim()
        if (q.isEmpty()) return ModuleResult.fail("Пустой поисковый запрос.")
        val url = "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8")
        return openUrl(context, url, "Открыл поиск Google: $q")
    }

    fun openUrl(context: Context, url: String, success: String): ModuleResult {
        return try {
            val uri = Uri.parse(url)
            val custom = CustomTabsIntent.Builder().build()
            custom.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            custom.launchUrl(context, uri)
            ModuleResult.success(success)
        } catch (_: Exception) {
            try {
                val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(view)
                ModuleResult.success(success)
            } catch (e: Exception) {
                ModuleResult.fail("Не удалось открыть браузер: ${e.message ?: "нет приложения для ссылок"}")
            }
        }
    }

    fun fetchUrl(rawUrl: String): ModuleResult {
        val blocked = validatePublicUrl(rawUrl.trim())
        if (blocked != null) return ModuleResult.fail(blocked)
        var current = rawUrl.trim()
        var hops = 0
        while (hops < 4) {
            val hopError = validatePublicUrl(current)
            if (hopError != null) return ModuleResult.fail(hopError)
            val conn = try {
                (URL(current).openConnection() as HttpURLConnection)
            } catch (e: Exception) {
                return ModuleResult.fail("Не удалось открыть адрес: ${e.message ?: "ошибка"}")
            }
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 8_000
                conn.readTimeout = 8_000
                conn.setRequestProperty("User-Agent", "Jarvis/1.0 (Android)")
                conn.setRequestProperty("Accept", "text/html,application/json,text/plain;q=0.9,*/*;q=0.5")
                val code = try {
                    conn.responseCode
                } catch (e: java.net.SocketTimeoutException) {
                    return ModuleResult.fail("Таймаут загрузки страницы (8 секунд).")
                } catch (e: Exception) {
                    return ModuleResult.fail("Страница не открылась: ${e.message ?: "ошибка сети"}")
                }
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    if (loc.isNullOrBlank()) return ModuleResult.fail("Сайт вернул редирект без адреса.")
                    current = URL(URL(current), loc).toString()
                    hops++
                    continue
                }
                if (code !in 200..299) return ModuleResult.fail("Сайт ответил кодом $code.")
                val type = conn.contentType.orEmpty().lowercase(Locale.ROOT)
                if (type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/") || type.contains("octet-stream")) {
                    return ModuleResult.fail("Это не текстовая страница ($type).")
                }
                val charset = charsetFrom(type)
                val html = readLimited(conn.inputStream, charset, 200_000)
                val text = htmlToText(html)
                if (text.isBlank()) return ModuleResult.fail("На странице не нашлось читаемого текста.")
                return ModuleResult.success("Текст страницы:\n$text")
            } finally {
                conn.disconnect()
            }
        }
        return ModuleResult.fail("Слишком много редиректов.")
    }

    fun termuxScript(context: Context, scriptName: String): ModuleResult {
        val name = scriptName.trim()
        if (!name.endsWith(".sh")) {
            return ModuleResult.fail("Для Termux нужно имя файла из белого списка: morning.sh, night.sh, silence.sh. Сценарии «утро», «ночь» и «тишина» выполняются локально, без Termux.")
        }
        if (name !in allowedTermuxFiles || !name.matches(Regex("[a-z0-9_-]+\\.sh"))) {
            return ModuleResult.fail("Скрипт «$name» не в белом списке. Произвольные команды запрещены.")
        }
        val pm = context.packageManager
        val installed = try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo("com.termux", PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo("com.termux", 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        if (!installed) {
            return ModuleResult.fail("Termux не установлен. Скрипт не запускался.")
        }
        val perm = context.checkSelfPermission("com.termux.permission.RUN_COMMAND")
        if (perm != PackageManager.PERMISSION_GRANTED) {
            return ModuleResult.fail("Нет разрешения Termux RUN_COMMAND. В приложении Termux откройте настройки и разрешите внешним приложениям запуск команд. Скрипт не запускался.")
        }
        val path = "/data/data/com.termux/files/home/.jarvis/$name"
        val intent = Intent().apply {
            setClassName("com.termux", "com.termux.app.RunCommandService")
            action = "com.termux.RUN_COMMAND"
            putExtra("com.termux.RUN_COMMAND_PATH", path)
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf<String>())
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
        }
        return try {
            context.startService(intent)
            ModuleResult.success("Команда передана в Termux: $path. Если файла нет в каталоге ~/.jarvis/, Termux завершит его с ошибкой — Jarvis не видит чужие файлы и не проверяет это.")
        } catch (e: SecurityException) {
            ModuleResult.fail("Termux отклонил запуск: нет разрешения RUN_COMMAND.")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось запустить Termux: ${e.message ?: "ошибка"}")
        }
    }

    fun validatePublicUrl(raw: String): String? {
        if (raw.isBlank()) return "Пустой адрес."
        val uri = try {
            URI(raw)
        } catch (_: Exception) {
            return "Адрес не разобран."
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return "Разрешены только http и https."
        if (uri.userInfo != null) return "Адреса с логином запрещены."
        val host = uri.host?.trim()?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return "В адресе нет имени хоста."
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
            return "Локальные адреса запрещены."
        }
        if (host.matches(Regex("\\d+"))) return "Числовой адрес без точек запрещён."
        if (host.matches(Regex("""\d+(\.\d+){1,2}"""))) return "Сокращённый IP-адрес запрещён."
        if (host.matches(Regex("""\d+\.\d+\.\d+\.\d+"""))) {
            if (host.split('.').any { it.length > 1 && it.startsWith('0') }) return "IP с ведущими нулями запрещён."
        }
        val addresses = try {
            InetAddress.getAllByName(host)
        } catch (e: Exception) {
            return "Имя не разрешилось: ${e.message ?: "ошибка DNS"}."
        }
        if (addresses.isEmpty()) return "Адрес не найден."
        for (addr in addresses) {
            if (isBlocked(addr)) return "Частные, локальные и служебные адреса запрещены (${addr.hostAddress})."
        }
        return null
    }

    private fun isBlocked(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) return true
        val bytes = addr.address
        if (addr is Inet4Address && bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xff
            val b1 = bytes[1].toInt() and 0xff
            if (b0 == 0 || b0 == 10 || b0 == 127) return true
            if (b0 == 169 && b1 == 254) return true
            if (b0 == 172 && b1 in 16..31) return true
            if (b0 == 192 && b1 == 168) return true
            if (b0 == 100 && b1 in 64..127) return true
            if (b0 >= 224) return true
        }
        if (bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xff
            if ((b0 and 0xfe) == 0xfc) return true
            if (b0 == 0xfe && (bytes[1].toInt() and 0xc0) == 0x80) return true
        }
        return false
    }

    private fun charsetFrom(contentType: String): Charset {
        val match = Regex("charset=([a-z0-9_\\-]+)", RegexOption.IGNORE_CASE).find(contentType)
        val name = match?.groupValues?.getOrNull(1)
        return if (name.isNullOrBlank()) Charsets.UTF_8 else try {
            Charset.forName(name)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
    }

    private fun readLimited(stream: InputStream, charset: Charset, limit: Int): String {
        return stream.use { input ->
            val bytes = ByteArray(limit)
            var read = 0
            while (read < limit) {
                val n = input.read(bytes, read, limit - read)
                if (n < 0) break
                read += n
            }
            String(bytes, 0, read, charset)
        }
    }

    private fun htmlToText(html: String): String {
        var s = html
        s = s.replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
        s = s.replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
        s = s.replace(Regex("(?is)<noscript[^>]*>.*?</noscript>"), " ")
        s = s.replace(Regex("(?is)<[^>]+>"), " ")
        s = decodeEntities(s)
        s = s.replace(Regex("[\\t\\x0B\\f\\r ]+"), " ")
        s = s.replace(Regex("\\n{2,}"), "\n")
        return s.trim().take(3000)
    }

    private fun decodeEntities(raw: String): String {
        val amp = "\u0026"
        var s = raw
            .replace(amp + "nbsp;", " ")
            .replace(amp + "lt;", "<")
            .replace(amp + "gt;", ">")
            .replace(amp + "quot;", "\"")
            .replace(amp + "#39;", "'")
            .replace(amp + "amp;", amp)
        s = Regex(amp + "#(\\d+);").replace(s) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else m.value
        }
        s = Regex(amp + "#[xX]([0-9a-fA-F]+);").replace(s) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else m.value
        }
        return s
    }
}
