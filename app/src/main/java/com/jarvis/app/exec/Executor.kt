package com.jarvis.app.exec

import android.content.Context
import android.util.Log
import com.jarvis.app.data.DeviceState
import com.jarvis.app.data.NotesStore
import com.jarvis.app.model.BrainPlan
import com.jarvis.app.model.Command
import com.jarvis.app.model.ModuleResult
import com.jarvis.app.telegram.TelegramGateway

class Executor(
    private val context: Context,
    private val notes: NotesStore,
    private val device: DeviceState,
    private val gateway: TelegramGateway,
    private val foreground: () -> Boolean,
    private val undoEnabled: () -> Boolean,
    private val confirmTelegramSend: suspend (target: String, text: String) -> Boolean
) {
    suspend fun run(plan: BrainPlan): List<ModuleResult> {
        val results = ArrayList<ModuleResult>()
        if (plan.truncated) {
            results.add(ModuleResult.warn("В ответе было больше 25 команд. Лишние отброшены."))
        }
        var sends = 0
        for (command in plan.commands) {
            if (command.module == "TELEGRAM_NATIVE" && command.action == "send_message") {
                sends++
                if (sends > 1) {
                    results.add(ModuleResult.fail("За одну реплику можно отправить только одно сообщение Telegram. Лишняя отправка отклонена."))
                    continue
                }
            }
            val result = try {
                dispatch(command)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ModuleResult.fail("Сбой ${command.module}.${command.action}: ${e.message ?: "ошибка"}")
            }
            Log.i("Jarvis", "exec ${command.module}.${command.action} -> ${result.status}")
            results.add(result)
        }
        if (plan.commands.isEmpty() && !plan.truncated) {
            results.add(ModuleResult.warn("Модель не прислала ни одной известной команды."))
        }
        return results
    }

    private suspend fun dispatch(command: Command): ModuleResult {
        val args = command.args
        return when (command.module) {
            "SYSTEM_CORE" -> system(command.action, args)
            "APP_CONTROLLER" -> apps(command.action, args)
            "OSINT_AND_WEB" -> web(command.action, args)
            "DATA_SAFE" -> data(command.action, args)
            "TELEGRAM_NATIVE" -> telegram(command.action, args)
            "ASSISTANT_CHAT" -> speak(args)
            else -> ModuleResult.fail("Неизвестный модуль ${command.module}.")
        }
    }

    private fun system(action: String, args: Map<String, String>): ModuleResult {
        return when (action) {
            "set_volume" -> {
                val level = SystemCore.parseLevel(args["level"])
                    ?: return ModuleResult.fail("Для громкости нужно число level от 0 до 100.")
                SystemCore.setVolume(context, level)
            }
            "set_brightness" -> {
                val level = SystemCore.parseLevel(args["level"])
                    ?: return ModuleResult.fail("Для яркости нужно число level от 0 до 100.")
                SystemCore.setBrightness(context, level)
            }
            "flashlight" -> {
                val on = SystemCore.parseOnOff(args["state"])
                    ?: return ModuleResult.fail("Для фонарика нужен state: on или off.")
                SystemCore.setFlashlight(context, on, device)
            }
            "toggle_wifi" -> {
                val on = SystemCore.parseOnOff(args["state"])
                    ?: return ModuleResult.fail("Для Wi‑Fi нужен state: on или off.")
                SystemCore.setWifi(context, on)
            }
            "toggle_bluetooth" -> {
                val on = SystemCore.parseOnOff(args["state"])
                    ?: return ModuleResult.fail("Для Bluetooth нужен state: on или off.")
                SystemCore.setBluetooth(context, on)
            }
            else -> ModuleResult.fail("Неизвестное действие SYSTEM_CORE: $action")
        }
    }

    private fun apps(action: String, args: Map<String, String>): ModuleResult {
        val name = args["package_name"].orEmpty().ifBlank { args["name"].orEmpty() }
        return when (action) {
            "launch" -> AppController.launch(context, device, name)
            "kill" -> AppController.kill(name)
            else -> ModuleResult.fail("Неизвестное действие APP_CONTROLLER: $action")
        }
    }

    private fun web(action: String, args: Map<String, String>): ModuleResult {
        return when (action) {
            "search_google" -> WebModule.searchGoogle(context, args["query"].orEmpty())
            "fetch_url_content" -> WebModule.fetchUrl(args["url"].orEmpty())
            "termux_run_script" -> {
                val script = args["script_name"].orEmpty().ifBlank { args["name"].orEmpty() }
                val local = Scenarios.match(script)
                if (local != null && !script.trim().endsWith(".sh")) {
                    Scenarios.run(context, device, local)
                } else if (local != null && script.trim().endsWith(".sh")) {
                    val termux = WebModule.termuxScript(context, script.trim())
                    if (termux.ok) termux
                    else {
                        val fallback = Scenarios.run(context, device, local)
                        ModuleResult(
                            ok = fallback.ok,
                            warning = true,
                            message = termux.message + " Выполнен локальный сценарий. " + fallback.message
                        )
                    }
                } else {
                    WebModule.termuxScript(context, script)
                }
            }
            else -> ModuleResult.fail("Неизвестное действие OSINT_AND_WEB: $action")
        }
    }

    private fun data(action: String, args: Map<String, String>): ModuleResult {
        return when (action) {
            "save_note" -> DataSafe.saveNote(notes, args["content"].orEmpty())
            "read_notes" -> DataSafe.readNotes(notes)
            "get_clipboard" -> DataSafe.getClipboard(context, foreground())
            "set_clipboard" -> DataSafe.setClipboard(context, args["content"].orEmpty())
            else -> ModuleResult.fail("Неизвестное действие DATA_SAFE: $action")
        }
    }

    private suspend fun telegram(action: String, args: Map<String, String>): ModuleResult {
        val target = args["target"].orEmpty().trim()
        return when (action) {
            "send_message" -> {
                val text = args["text"].orEmpty()
                if (target.isBlank() || text.isBlank()) {
                    return ModuleResult.fail("Для сообщения нужны адресат и текст.")
                }
                if (!gateway.isReady) {
                    return gateway.sendMessage(target, text)
                }
                if (undoEnabled()) {
                    val proceed = confirmTelegramSend(target, text)
                    if (!proceed) {
                        return ModuleResult.warn("Отправка отменена. Сообщение не уходило.")
                    }
                }
                gateway.sendMessage(target, text)
            }
            "read_chat" -> {
                if (target.isBlank()) return ModuleResult.fail("Не указан чат.")
                gateway.readChat(target)
            }
            "forward_message" -> {
                if (target.isBlank()) return ModuleResult.fail("Не указан чат.")
                gateway.forwardMessage(target)
            }
            else -> ModuleResult.fail("Неизвестное действие TELEGRAM_NATIVE: $action")
        }
    }

    private fun speak(args: Map<String, String>): ModuleResult {
        val text = args["text"].orEmpty().trim()
        if (text.isBlank()) return ModuleResult.fail("Пустой ответ ассистента.")
        return ModuleResult.success(text)
    }
}
