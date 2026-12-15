package com.jarvis.app.model

enum class LlmProvider(val id: String, val title: String, val defaultModel: String) {
    CLAUDE("claude", "Claude", "claude-haiku-5-5"),
    GEMINI("gemini", "Gemini", "gemini-2.5-flash"),
    GROK("grok", "Grok", "grok-4-fast-non-reasoning");

    companion object {
        fun fromId(id: String?): LlmProvider = entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

data class LlmConfig(
    val provider: LlmProvider,
    val apiKey: String,
    val model: String
)

data class Command(
    val module: String,
    val action: String,
    val args: Map<String, String>
)

data class BrainPlan(
    val analysis: String,
    val commands: List<Command>,
    val voiceFeedback: String,
    val truncated: Boolean
)

data class ModuleResult(
    val ok: Boolean,
    val warning: Boolean,
    val message: String
) {
    val status: String
        get() = when {
            ok && !warning -> "ok"
            warning -> "warn"
            else -> "fail"
        }

    companion object {
        fun success(message: String) = ModuleResult(ok = true, warning = false, message = message)
        fun warn(message: String) = ModuleResult(ok = false, warning = true, message = message)
        fun fail(message: String) = ModuleResult(ok = false, warning = false, message = message)
    }
}

data class AppEntry(val label: String, val packageName: String)

data class Note(val id: Long, val text: String, val createdAt: Long)

data class FeedItem(
    val id: Long,
    val role: String,
    val text: String,
    val status: String,
    val time: Long
)

data class DeviceReadings(
    val volume: Int = 0,
    val brightness: Int? = null,
    val brightnessAuto: Boolean = false,
    val torch: Boolean = false,
    val canWriteSettings: Boolean = false,
    val wifiOn: Boolean? = null,
    val bluetoothOn: Boolean? = null,
    val appCount: Int = 0
)

enum class Tab { HOME, CHAT, TASKS, SYSTEM, NOTES, SETTINGS, CLOUD }

enum class SettingsPage { ROOT, V6, V8, VOICE, LOOK, ISLAND, WAKE, BRAIN, IMAGES, AGENT, PRIVACY, DATA, DIAG, ABOUT }

enum class OrbMode { IDLE, LISTEN, THINK, SPEAK, ACT, ERROR }

data class UndoUi(val description: String, val secondsLeft: Int)

data class TaskUi(
    val id: Long,
    val title: String,
    val status: String,
    val detail: String
)

data class DiagRow(
    val id: String,
    val title: String,
    val level: String,
    val detail: String,
    val fixable: Boolean
)

data class AliasEntry(val kind: String, val alias: String, val value: String)
