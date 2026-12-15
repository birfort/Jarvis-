package com.jarvis.app.island

import android.content.Intent
import android.net.Uri
import com.jarvis.app.JarvisApp
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlin.math.roundToInt

/**
 * Карманный пробив по публичным данным: формат номера и страна, геолокация IP и пинг,
 * доступность ника на площадках. Личные данные людей не ищет.
 */
object Lookup {
    private class Cc(val name: String, val tz: String, val len: IntRange)

    private val codes: Map<String, Cc> = mapOf(
        "1" to Cc("США / Канада", "UTC−5…−8", 10..10), "7" to Cc("Россия / Казахстан", "UTC+2…+12", 10..10),
        "20" to Cc("Египет", "UTC+2", 9..10), "27" to Cc("ЮАР", "UTC+2", 9..9), "30" to Cc("Греция", "UTC+2", 10..10),
        "31" to Cc("Нидерланды", "UTC+1", 9..9), "32" to Cc("Бельгия", "UTC+1", 8..9), "33" to Cc("Франция", "UTC+1", 9..9),
        "34" to Cc("Испания", "UTC+1", 9..9), "36" to Cc("Венгрия", "UTC+1", 8..9), "39" to Cc("Италия", "UTC+1", 9..11),
        "40" to Cc("Румыния", "UTC+2", 9..9), "41" to Cc("Швейцария", "UTC+1", 9..9), "43" to Cc("Австрия", "UTC+1", 10..13),
        "44" to Cc("Великобритания", "UTC+0", 10..10), "45" to Cc("Дания", "UTC+1", 8..8), "46" to Cc("Швеция", "UTC+1", 7..9),
        "47" to Cc("Норвегия", "UTC+1", 8..8), "48" to Cc("Польша", "UTC+1", 9..9), "49" to Cc("Германия", "UTC+1", 10..11),
        "52" to Cc("Мексика", "UTC−6", 10..10), "54" to Cc("Аргентина", "UTC−3", 10..10), "55" to Cc("Бразилия", "UTC−3", 10..11),
        "60" to Cc("Малайзия", "UTC+8", 9..10), "61" to Cc("Австралия", "UTC+8…+11", 9..9), "62" to Cc("Индонезия", "UTC+7…+9", 9..11),
        "63" to Cc("Филиппины", "UTC+8", 10..10), "64" to Cc("Новая Зеландия", "UTC+12", 8..10), "65" to Cc("Сингапур", "UTC+8", 8..8),
        "66" to Cc("Таиланд", "UTC+7", 9..9), "81" to Cc("Япония", "UTC+9", 10..10), "82" to Cc("Южная Корея", "UTC+9", 9..10),
        "84" to Cc("Вьетнам", "UTC+7", 9..10), "86" to Cc("Китай", "UTC+8", 11..11), "90" to Cc("Турция", "UTC+3", 10..10),
        "91" to Cc("Индия", "UTC+5:30", 10..10), "92" to Cc("Пакистан", "UTC+5", 10..10), "98" to Cc("Иран", "UTC+3:30", 10..10),
        "212" to Cc("Марокко", "UTC+1", 9..9), "234" to Cc("Нигерия", "UTC+1", 10..10), "254" to Cc("Кения", "UTC+3", 9..9),
        "351" to Cc("Португалия", "UTC+0", 9..9), "353" to Cc("Ирландия", "UTC+0", 9..9), "358" to Cc("Финляндия", "UTC+2", 9..10),
        "359" to Cc("Болгария", "UTC+2", 8..9), "370" to Cc("Литва", "UTC+2", 8..8), "371" to Cc("Латвия", "UTC+2", 8..8),
        "372" to Cc("Эстония", "UTC+2", 7..8), "373" to Cc("Молдова", "UTC+2", 8..8), "374" to Cc("Армения", "UTC+4", 8..8),
        "375" to Cc("Беларусь", "UTC+3", 9..9), "380" to Cc("Украина", "UTC+2 (лето UTC+3)", 9..9),
        "381" to Cc("Сербия", "UTC+1", 8..9), "385" to Cc("Хорватия", "UTC+1", 8..9), "420" to Cc("Чехия", "UTC+1", 9..9),
        "421" to Cc("Словакия", "UTC+1", 9..9), "966" to Cc("Саудовская Аравия", "UTC+3", 9..9), "971" to Cc("ОАЭ", "UTC+4", 9..9),
        "972" to Cc("Израиль", "UTC+2", 8..9), "994" to Cc("Азербайджан", "UTC+4", 9..9), "995" to Cc("Грузия", "UTC+4", 9..9),
        "996" to Cc("Киргизия", "UTC+6", 9..9), "998" to Cc("Узбекистан", "UTC+5", 9..9)
    )

    private val ipv4 = Regex("""^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$""")
    private val domain = Regex("""^(?=.{4,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,24}$""", RegexOption.IGNORE_CASE)
    private val nick = Regex("""^@[A-Za-z0-9_.]{3,32}$""")
    private val phoneShape = Regex("""^\+?[\d\s().\-]{8,22}$""")

    /** Тип и нормализованное значение, либо null. */
    fun detect(raw: String): Pair<String, String>? {
        val t = raw.trim()
        if (t.length > 80 || t.contains('\n') || t.contains(' ') && !phoneShape.matches(t)) return null
        if (nick.matches(t)) return "user" to t.removePrefix("@")
        if (ipv4.matches(t)) return "ip" to t
        if (t.count { it == ':' } >= 2 && Regex("^[0-9a-fA-F:]{3,39}$").matches(t)) return "ip" to t
        val digits = t.filter { it.isDigit() }
        if (phoneShape.matches(t) && digits.length in 8..15 && (t.startsWith("+") || digits.length >= 10)) {
            return "phone" to ((if (t.startsWith("+")) "+" else "") + digits)
        }
        if (domain.matches(t)) return "domain" to t.lowercase()
        return null
    }

    fun typeEnabled(type: String): Boolean = when (type) {
        "phone" -> IslandPrefs.b("lkPhone")
        "ip", "domain" -> IslandPrefs.b("lkIp")
        "user" -> IslandPrefs.b("lkUser")
        else -> false
    }

    fun auto(app: JarvisApp, text: String) {
        val d = detect(text)
        if (d == null) IslandApi.note("Пробив", "Не похоже на номер, IP, домен или @ник.") else start(app, d.first, d.second)
    }

    fun start(app: JarvisApp, type: String, value: String) {
        val head = when (type) {
            "phone" -> "Номер телефона"
            "ip" -> "IP-адрес"
            "domain" -> "Домен"
            else -> "Ник @$value"
        }
        show(app, head, value, "Собираю данные…", true, null, null)
        IslandAi.launch {
            val report = try {
                when (type) {
                    "phone" -> phone(value)
                    "ip" -> ip(value, null)
                    "domain" -> domainReport(value)
                    else -> username(value)
                }
            } catch (e: Exception) {
                "Не удалось собрать данные: " + (e.message ?: e.javaClass.simpleName)
            }
            val geo = Regex("""geo:(-?[\d.]+),(-?[\d.]+)""").find(report)
            val clean = report.replace(Regex("""\ngeo:[^\n]*"""), "")
            IslandAi.ui { show(app, head, value, clean, false, type, geo?.value) }
        }
    }

    private fun show(app: JarvisApp, head: String, sub: String, body: String, busy: Boolean, type: String?, geo: String?) {
        IslandBus.post(IslandItem("lookup", Kind.LOOKUP).apply {
            title = head
            subtitle = sub
            this.body = body
            indeterminate = busy
            ttlMs = if (busy) 0L else IslandPrefs.f("lkHide").toLong() * 1000L
            if (!busy) {
                val list = ArrayList<IslandAction>()
                list += IslandAction("Копировать отчёт", Tone.ACCENT, dismissAfter = false) { IslandClip.setClipboard(app, "$head $sub\n$body") }
                if (geo != null) list += IslandAction("На карте", Tone.NEUTRAL) { openUri(app, geo + "?q=" + geo.removePrefix("geo:")) }
                if (type == "user") list += IslandAction("Telegram", Tone.NEUTRAL) { openUri(app, "https://t.me/$sub") }
                if (type == "phone") list += IslandAction("Поиск", Tone.NEUTRAL) { openUri(app, "https://www.google.com/search?q=" + Uri.encode(sub)) }
                actions = list
            }
        })
    }

    private fun openUri(app: JarvisApp, uri: String) {
        try {
            app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    // ---- телефон ----

    private fun phone(num: String): String {
        val digits = num.filter { it.isDigit() }
        if (!num.startsWith("+")) {
            return "Укажите номер в международном формате: +код страны и номер.\nЦифр: ${digits.length}."
        }
        val code = listOf(3, 2, 1).map { digits.take(it) }.firstOrNull { codes.containsKey(it) }
        val sb = StringBuilder()
        if (code == null) {
            sb.append("Страна: не определена по коду\n")
            sb.append(if (digits.length in 8..15) "Формат: длина допустима (${digits.length} цифр)" else "Формат: нестандартная длина (${digits.length} цифр)")
            return sb.toString()
        }
        val cc = codes.getValue(code)
        val national = digits.drop(code.length)
        var country = cc.name
        if (code == "7") country = if (national.startsWith("6") || national.startsWith("7")) "Казахстан" else "Россия"
        sb.append("Страна: $country (+$code)\n")
        val ok = national.length in cc.len
        sb.append("Формат: " + (if (ok) "корректная длина" else "длина не совпадает (${national.length}, ожидается ${cc.len.first}${if (cc.len.first != cc.len.last) "–" + cc.len.last else ""})") + "\n")
        sb.append("Часовой пояс: ${cc.tz}\n")
        if (code == "380" && national.length >= 2) {
            val op = when (national.take(2)) {
                "39", "67", "68", "96", "97", "98" -> "Київстар"
                "50", "66", "95", "99" -> "Vodafone Україна"
                "63", "73", "93" -> "lifecell"
                else -> null
            }
            sb.append("Оператор: " + (op ?: "не определён") + " (по префиксу, при переносе номера может отличаться)\n")
        } else {
            sb.append("Оператор: по префиксу надёжно не определить из-за переноса номеров\n")
        }
        sb.append("Регион: для мобильного номера не определяется")
        return sb.toString()
    }

    // ---- IP и домен ----

    private fun get(url: String, timeout: Int = 7000): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = timeout
            c.readTimeout = timeout
            c.setRequestProperty("User-Agent", "birfort-lookup/4.0")
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to text
        } catch (_: Exception) {
            -1 to ""
        } finally {
            c.disconnect()
        }
    }

    private fun tcpPing(host: String, port: Int): String {
        val times = ArrayList<Long>()
        repeat(3) {
            val s = Socket()
            val t0 = System.nanoTime()
            try {
                s.connect(InetSocketAddress(host, port), 3000)
                times += (System.nanoTime() - t0) / 1_000_000
            } catch (_: Exception) {
            } finally {
                try { s.close() } catch (_: Exception) {}
            }
        }
        if (times.isEmpty()) return "нет ответа на порту $port"
        return "${times.min()} мс (мин), ${times.average().roundToInt()} мс (средн.), порт $port"
    }

    private fun ip(ip: String, hostLine: String?): String {
        val sb = StringBuilder()
        if (hostLine != null) sb.append(hostLine).append('\n')
        val (code, body) = get("https://ipwho.is/" + Uri.encode(ip))
        if (code == 200) {
            val j = JSONObject(body)
            if (j.optBoolean("success", false)) {
                val conn = j.optJSONObject("connection")
                sb.append("Страна: ").append(j.optString("country")).append(", ").append(j.optString("city")).append('\n')
                val region = j.optString("region")
                if (region.isNotBlank()) sb.append("Регион: ").append(region).append('\n')
                sb.append("Провайдер: ").append(conn?.optString("isp").orEmpty()).append('\n')
                sb.append("ASN: AS").append(conn?.optInt("asn") ?: 0).append(" ").append(conn?.optString("org").orEmpty()).append('\n')
                sb.append("Часовой пояс: ").append(j.optJSONObject("timezone")?.optString("id").orEmpty()).append('\n')
                sb.append("Геолокация приблизительная, до уровня города.\n")
                val lat = j.optDouble("latitude", Double.NaN)
                val lon = j.optDouble("longitude", Double.NaN)
                if (!lat.isNaN() && !lon.isNaN()) sb.append("\ngeo:").append(lat).append(',').append(lon)
            } else {
                sb.append("Геолокация: ").append(j.optString("message", "нет данных")).append('\n')
            }
        } else {
            sb.append("Геолокация недоступна (нет сети или лимит сервиса).\n")
        }
        if (IslandPrefs.b("lkPing")) sb.append("Пинг: ").append(tcpPing(ip, 443)).append('\n')
        return sb.toString().trimEnd()
    }

    private fun domainReport(host: String): String {
        val addrs = InetAddress.getAllByName(host).map { it.hostAddress.orEmpty() }.distinct()
        if (addrs.isEmpty()) return "Домен не резолвится."
        val line = "Адреса: " + addrs.take(3).joinToString(", ")
        val rest = ip(addrs.first(), line)
        val http = if (IslandPrefs.b("lkPing")) {
            val t0 = System.nanoTime()
            val (code, _) = get("https://$host", 5000)
            "\nHTTP: " + (if (code > 0) "$code за ${(System.nanoTime() - t0) / 1_000_000} мс" else "нет ответа")
        } else ""
        return rest.replace(Regex("""(\ngeo:[^\n]*)$"""), "") + http + (Regex("""\ngeo:[^\n]*""").find(rest)?.value ?: "")
    }

    // ---- ник ----

    private fun username(u: String): String {
        val safe = u.filter { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' }
        if (safe.length < 3) return "Слишком короткий ник."
        class R(val name: String, val url: String, val state: String)
        val out = java.util.Collections.synchronizedList(ArrayList<R>())
        val checks = listOf<Pair<String, () -> String>>(
            "GitHub" to { val (c, _) = get("https://api.github.com/users/$safe", 5000); if (c == 200) "найден" else if (c == 404) "свободен" else "неизвестно" },
            "GitLab" to { val (c, b) = get("https://gitlab.com/api/v4/users?username=$safe", 5000); if (c == 200) (if (JSONArray(b).length() > 0) "найден" else "свободен") else "неизвестно" },
            "Reddit" to { val (c, _) = get("https://www.reddit.com/user/$safe/about.json", 5000); if (c == 200) "найден" else if (c == 404) "свободен" else "неизвестно" },
            "Keybase" to { val (c, b) = get("https://keybase.io/_/api/1.0/user/lookup.json?usernames=$safe", 5000); if (c == 200) (if (JSONObject(b).optJSONArray("them")?.isNull(0) == false) "найден" else "свободен") else "неизвестно" }
        )
        val threads = checks.map { (name, fn) ->
            Thread { out += R(name, "", try { fn() } catch (_: Exception) { "неизвестно" }) }.also { it.start() }
        }
        threads.forEach { try { it.join(7000) } catch (_: Exception) {} }
        val sb = StringBuilder()
        for ((name, _) in checks) {
            val r = out.firstOrNull { it.name == name }
            sb.append(name).append(": ").append(r?.state ?: "неизвестно").append('\n')
        }
        sb.append("Проверить вручную:\n")
        sb.append("t.me/$safe\ninstagram.com/$safe\ntiktok.com/@$safe\nx.com/$safe\nyoutube.com/@$safe\nvk.com/$safe")
        return sb.toString()
    }
}
