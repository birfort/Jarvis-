package com.jarvis.app.telegram

import com.jarvis.app.model.ModuleResult

/**
 * Единственная дверь к Telegram. Исполнитель не шлёт сообщения сам.
 * В этой сборке стоит [UnconnectedTelegramGateway]: TDLib не вшита,
 * поэтому isReady всегда false и никакая отправка не имитируется.
 *
 * Чтобы подключить настоящий клиент:
 * 1. Получите api_id и api_hash на https://my.telegram.org — в код их не кладите,
 *    читайте из SecureStore (telegramApiId / telegramApiHash / telegramPhone).
 * 2. Соберите TDLib (libtdjni / libtdjson) для arm64-v8a и armeabi-v7a
 *    и добавьте jniLibs или AAR. Готового официального AAR в Maven нет,
 *    поэтому библиотека не положена в этот проект «для вида».
 * 3. Реализуйте TdLibTelegramGateway : TelegramGateway.
 *    Вход: setTdlibParameters → setAuthenticationPhoneNumber →
 *    checkAuthenticationCode → checkAuthenticationPassword (2FA).
 *    Код и облачный пароль спрашивайте в момент входа и не пишите их в журнал.
 * 4. Поиск адресата: контакты, список чатов и searchPublicChat по @username.
 *    Одно сообщение — один адресат. Массовых рассылок не делайте.
 * 5. sendMessage — обычная отправка. readChat — последние сообщения чата.
 *    forwardMessage — переслать последнее входящее сообщение этого чата
 *    в «Избранное». Без id сообщения спецификация цели не задаёт, поэтому
 *    поведение зафиксировано здесь.
 * 6. В JarvisApp.onCreate замените UnconnectedTelegramGateway() на свою реализацию.
 *    Пока isReady == false, Executor даже не показывает плашку «ОТМЕНИТЬ»
 *    и сразу возвращает честный отказ. Когда isReady станет true,
 *    отправка (если включена в настройках) ждёт 3 секунды и её можно отменить.
 */
interface TelegramGateway {
    val isReady: Boolean
    val statusText: String
    suspend fun sendMessage(target: String, text: String): ModuleResult
    suspend fun readChat(target: String): ModuleResult
    suspend fun forwardMessage(target: String): ModuleResult
}

class UnconnectedTelegramGateway : TelegramGateway {
    override val isReady: Boolean = false
    override val statusText: String = "не подключён"

    override suspend fun sendMessage(target: String, text: String): ModuleResult {
        return notConnected("Сообщение для «$target» НЕ отправлено.")
    }

    override suspend fun readChat(target: String): ModuleResult {
        return notConnected("Чат «$target» не читался.")
    }

    override suspend fun forwardMessage(target: String): ModuleResult {
        return notConnected("Пересылка в «$target» не выполнялась.")
    }

    private fun notConnected(prefix: String): ModuleResult {
        return ModuleResult.fail(
            "$prefix Модуль Telegram не подключён: в этой сборке нет TDLib. " +
                "Это не демо-отправка. Инструкция — на экране «Телеграм»."
        )
    }
}
