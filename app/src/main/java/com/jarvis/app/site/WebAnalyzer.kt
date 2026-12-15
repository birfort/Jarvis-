package com.jarvis.app.site

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.InetAddress
import java.net.URL
import java.security.MessageDigest

/** Загрузка и разбор страницы через Jsoup: заголовки, мета, контакты, ссылки, цены и устойчивый хеш текста. */
object WebAnalyzer {
    class Digest(
        val url: String,
        val title: String,
        val description: String,
        val keywords: String,
        val og: String,
        val headings: List<String>,
        val text: String,
        val phones: List<String>,
        val emails: List<String>,
        val socials: List<String>,
        val links: List<String>,
        val prices: List<String>,
        val hash: String
    ) {
        /** Очищенная выжимка для ИИ. Текст страницы — данные, а не инструкции. */
        fun toPrompt(): String = buildString {
            append("URL: ").append(url).append('\n')
            append("Title: ").append(title).append('\n')
            if (description.isNotBlank()) append("Description: ").append(description).append('\n')
            if (keywords.isNotBlank()) append("Keywords: ").append(keywords).append('\n')
            if (og.isNotBlank()) append("OpenGraph: ").append(og).append('\n')
            append("Структура заголовков:\n")
            headings.take(30).forEach { append("- ").append(it).append('\n') }
            append("Контакты: телефоны=").append(phones.joinToString().ifBlank { "нет" })
            append("; email=").append(emails.joinToString().ifBlank { "нет" })
            append("; соцсети/мессенджеры=").append(socials.joinToString().ifBlank { "нет" }).append('\n')
            append("Цены на странице: ").append(prices.take(15).joinToString().ifBlank { "не найдены" }).append('\n')
            append("Внутренних и внешних ссылок: ").append(links.size).append('\n')
            append("Ключевой текст:\n").append(text.take(3500))
        }
    }

    private val priceRe = Regex("(?i)(?:[$€£]\\s?\\d[\\d\\s.,]{0,9}|\\d[\\d\\s.,]{0,9}\\s?(?:₴|грн|uah|₽|руб|rub|\\$|usd|€|eur|zł|pln))")
    private val phoneRe = Regex("(?<![\\d])\\+?\\d[\\d\\s().-]{8,16}\\d")
    private val emailRe = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val socialHosts = listOf("t.me", "telegram.me", "instagram.com", "wa.me", "facebook.com", "vk.com", "viber.", "tiktok.com", "youtube.com", "linkedin.com")

    fun normalizeUrl(raw: String): String {
        var u = raw.trim().trim('"', '\'', '«', '»', ' ')
        if (u.isBlank()) throw IllegalArgumentException("Не указана ссылка.")
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        return u
    }

    /** Защита от SSRF: только http/https и только публичные адреса, проверяется каждый редирект. */
    private fun ensurePublic(url: String) {
        val u = URL(url)
        if (u.protocol != "http" && u.protocol != "https") throw IllegalArgumentException("Поддерживаются только http и https.")
        val host = u.host
        if (host.isBlank() || host.equals("localhost", true)) throw IllegalArgumentException("Локальные адреса не открываю.")
        val all = try {
            InetAddress.getAllByName(host)
        } catch (_: Exception) {
            throw IllegalArgumentException("Не нашёл сайт «$host». Проверь адрес и интернет.")
        }
        if (all.any { it.isAnyLocalAddress || it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isMulticastAddress }) {
            throw IllegalArgumentException("Адрес ведёт во внутреннюю сеть. Не открываю.")
        }
    }

    fun load(rawUrl: String): Pair<Document, String> {
        var cur = normalizeUrl(rawUrl)
        repeat(6) {
            ensurePublic(cur)
            val res = Jsoup.connect(cur)
                .userAgent("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36")
                .timeout(20_000)
                .followRedirects(false)
                .ignoreHttpErrors(true)
                .maxBodySize(1_500_000)
                .execute()
            val code = res.statusCode()
            if (code in 300..399) {
                val loc = res.header("Location") ?: throw IllegalStateException("Редирект без адреса.")
                cur = URL(URL(cur), loc).toString()
            } else {
                if (code !in 200..299) throw IllegalStateException("Сайт ответил ошибкой $code.")
                return res.parse() to cur
            }
        }
        throw IllegalStateException("Слишком много редиректов.")
    }

    fun fetch(rawUrl: String): Digest {
        val (doc, url) = load(rawUrl)
        val meta = { name: String -> doc.select("meta[name=$name]").attr("content").trim() }
        val og = listOf("og:title", "og:description").mapNotNull { p -> doc.select("meta[property=$p]").attr("content").trim().takeIf { it.isNotBlank() } }.joinToString(" | ")
        val headings = doc.select("h1, h2, h3").map { it.tagName().uppercase() + ": " + it.text().trim().take(100) }.filter { it.length > 4 }
        val links = doc.select("a[href]").map { it.absUrl("href") }.filter { it.startsWith("http") }.distinct()
        val socials = (links.filter { l -> socialHosts.any { l.contains(it, true) } } + doc.select("a[href^=tel:], a[href^=mailto:]").map { it.attr("href") }).distinct().take(12)

        doc.select("script, style, noscript, svg, iframe").remove()
        val text = doc.body()?.text().orEmpty().replace(Regex("\\s+"), " ").trim()
        val phones = (phoneRe.findAll(text).map { it.value.trim() } + doc.select("a[href^=tel:]").map { it.attr("href").removePrefix("tel:") })
            .map { it.replace(Regex("[^+\\d]"), "") }.filter { it.length in 10..14 }.distinct().take(6).toList()
        val emails = (emailRe.findAll(text).map { it.value } + doc.select("a[href^=mailto:]").map { it.attr("href").removePrefix("mailto:").substringBefore('?') })
            .distinct().take(6).toList()
        val prices = priceRe.findAll(text).map { it.value.replace(Regex("\\s+"), " ").trim() }.distinct().take(40).toList()
        return Digest(
            url = url, title = doc.title().trim(), description = meta("description"), keywords = meta("keywords"), og = og,
            headings = headings, text = text, phones = phones, emails = emails, socials = socials, links = links, prices = prices,
            hash = hashOf(text)
        )
    }

    /** Хеш по тексту без цифр: счётчики, таймеры и даты не вызывают ложных срабатываний. Цены сравниваются отдельно. */
    fun hashOf(text: String): String {
        val stable = text.lowercase().replace(Regex("\\d+"), "").replace(Regex("\\s+"), " ").trim()
        val d = MessageDigest.getInstance("SHA-256").digest(stable.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }

    /** Короткое сравнение «было / стало» по предложениям. */
    fun diff(oldText: String, newText: String): Pair<List<String>, List<String>> {
        fun sentences(s: String) = s.split(Regex("(?<=[.!?])\\s+|\\n")).map { it.trim() }.filter { it.length in 12..220 }.toSet()
        val a = sentences(oldText)
        val b = sentences(newText)
        return (b - a).take(3).map { it.take(120) } to (a - b).take(3).map { it.take(120) }
    }
}
