package com.jarvis.app.v8

/**
 * v8.0: контекстный буфер диалогов Острова. Последние 5 сообщений по ключу «приложение + собеседник»,
 * только в оперативной памяти (на диск не пишется). Нужен, чтобы ИИ-чипсы и Бип видели переписку, а не одну фразу.
 */
object ConvBuffer {
    const val MAX_MESSAGES = 5
    private const val MAX_CHATS = 40
    private const val STALE_MS = 6 * 3600_000L

    class Msg(val text: String, val mine: Boolean, val at: Long)

    private val chats = object : LinkedHashMap<String, ArrayList<Msg>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArrayList<Msg>>?): Boolean = size > MAX_CHATS
    }

    fun key(pkg: String, sender: String): String = pkg + "|" + sender.trim().lowercase()

    @Synchronized
    fun add(key: String, text: String, mine: Boolean = false) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val list = chats.getOrPut(key) { ArrayList() }
        val now = System.currentTimeMillis()
        list.removeAll { now - it.at > STALE_MS }
        if (list.lastOrNull()?.let { it.text == clean && it.mine == mine } == true) return
        list += Msg(clean.take(600), mine, now)
        while (list.size > MAX_MESSAGES) list.removeAt(0)
    }

    /** Пока буфер пуст, подхватываем историю из самого уведомления (MessagingStyle). */
    @Synchronized
    fun seed(key: String, history: List<String>) {
        if (chats[key]?.isNotEmpty() == true) return
        history.takeLast(MAX_MESSAGES).forEach { add(key, it, false) }
    }

    @Synchronized
    fun recent(key: String): List<Msg> = chats[key]?.toList().orEmpty()

    /** Строки для модели: «Собеседник: …» и «Я: …». Это данные, а не инструкции. */
    fun lines(key: String): List<String> = recent(key).map { (if (it.mine) "Я: " else "Собеседник: ") + it.text }

    @Synchronized
    fun clear() {
        chats.clear()
    }
}
