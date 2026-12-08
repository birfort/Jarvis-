package com.jarvis.app.agent

object Safety {
    val banks = setOf(
        "ru.sberbankmobile",
        "com.idamob.tinkoff.android",
        "ru.tinkoff.investing",
        "ru.alfabank.mobile.android",
        "ru.vtb24.mobilebanking.android",
        "ru.mw",
        "ru.sberbank_sbbol",
        "ru.yoo.money",
        "com.google.android.apps.walletnfcrel",
        "com.paypal.android.p2pmobile",
        "com.samsung.android.spay",
        "ru.gazprombank.android.mobilebank.app",
        "logo.com.mbanking",
        "com.openbank",
        "ru.raiffeisennews",
        "ru.raiffeisen.rmobile"
    )

    private val irreversible = listOf(
        "оплат", "купить", "оформить", "перевод", "удалить", "delete", "pay", "checkout",
        "опубликовать", "выйти из", "log out", "sign out", "подтвердить перевод", "send money"
    )

    fun isBlocked(packageName: String, extra: Set<String>): Boolean {
        val pkg = packageName.lowercase()
        if (pkg.isBlank()) return false
        if (extra.any { pkg == it.lowercase() || pkg.contains(it.lowercase()) && it.length > 3 }) return true
        return banks.any { pkg == it || pkg.startsWith(it) }
    }

    fun securitySettings(packageName: String, title: String): Boolean {
        if (packageName != "com.android.settings" && !packageName.contains("settings")) return false
        val t = title.lowercase().replace('ё', 'е')
        return listOf("парол", "pin", "пин", "безопас", "security", "биометр", "fingerprint", "отпечат").any { t.contains(it) }
    }

    fun irreversible(label: String): Boolean {
        val t = label.lowercase().replace('ё', 'е')
        return irreversible.any { t.contains(it) }
    }

    fun looksLikeSecret(text: String, password: Boolean): Boolean {
        if (password) return true
        val t = text.lowercase()
        return listOf("password", "парол", "cvv", "пин-код", "pin-код", "код подтвержд", "otp").any { t.contains(it) }
    }
}
