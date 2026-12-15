package com.jarvis.app.island

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import com.jarvis.app.JarvisApp

/** Результат поиска адресата: номер для звонка и/или @username для Telegram. */
class Resolved(val display: String, val phone: String?, val username: String?)

/**
 * Нечёткий поиск адресата: сначала словарь псевдонимов («папа», «мама», друзья),
 * потом контакты телефона. Падежи («папе», «маме») сводятся к основе.
 */
object ContactResolver {
    private fun norm(s: String): String =
        s.lowercase().replace('ё', 'е').replace(Regex("""[^a-zа-я0-9@_ ]"""), " ").replace(Regex("""\s+"""), " ").trim()

    private fun stem(w: String): String =
        if (w.length > 4) w.dropLast(1) else w

    private fun lev(a: String, b: String): Int {
        if (a == b) return 0
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    /** 0 — не похоже, чем больше, тем лучше. */
    fun score(query: String, candidate: String): Int {
        val q = norm(query)
        val c = norm(candidate)
        if (q.isEmpty() || c.isEmpty()) return 0
        if (q == c) return 100
        val qs = q.split(' ')
        val cs = c.split(' ')
        var total = 0
        for (qw in qs) {
            var best = 0
            for (cw in cs) {
                val a = stem(qw)
                val b = stem(cw)
                val s = when {
                    qw == cw -> 40
                    a == b -> 34
                    a.length >= 3 && b.startsWith(a) -> 28
                    b.length >= 3 && a.startsWith(b) -> 26
                    a.length >= 4 && b.length >= 4 && lev(a, b) <= 1 -> 24
                    a.length >= 6 && b.length >= 6 && lev(a, b) <= 2 -> 18
                    else -> 0
                }
                if (s > best) best = s
            }
            if (best == 0) return 0
            total += best
        }
        return total
    }

    fun resolve(app: JarvisApp, nameRaw: String): Resolved? {
        val name = nameRaw.trim().trim('«', '»', '"', ',', '.')
        if (name.isBlank()) return null
        // 1. псевдонимы
        val alias = app.prefs.aliases()
            .filter { it.kind == "contact" }
            .map { it to score(name, it.alias) }
            .filter { it.second >= 24 }
            .maxByOrNull { it.second }
            ?.first
        if (alias != null) {
            val v = alias.value.trim()
            return when {
                v.startsWith("@") -> Resolved(alias.alias, null, v.removePrefix("@"))
                Regex("""^[+\d][\d\s()\-]{4,}$""").matches(v) -> Resolved(alias.alias, v.replace(Regex("""[\s()\-]"""), ""), null)
                else -> searchContacts(app, v)?.let { Resolved(alias.alias, it.phone, null) }
                    ?: Resolved(alias.alias, null, null)
            }
        }
        // 2. контакты
        return searchContacts(app, name)
    }

    private fun searchContacts(context: Context, name: String): Resolved? {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        var bestName = ""
        var bestPhone = ""
        var bestScore = 0
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0).orEmpty()
                    val s = score(name, n)
                    if (s > bestScore) {
                        bestScore = s
                        bestName = n
                        bestPhone = c.getString(1).orEmpty()
                    }
                }
            }
        } catch (_: Exception) {
            return null
        }
        if (bestScore < 24 || bestPhone.isBlank()) return null
        return Resolved(bestName, bestPhone.replace(Regex("""[\s()\-]"""), ""), null)
    }

    /** Есть ли у фразы адресат — нужно, чтобы «напиши X ...» не путать с другими командами. */
    fun known(app: JarvisApp, name: String): Boolean = resolve(app, name) != null
}
