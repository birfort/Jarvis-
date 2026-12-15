package com.jarvis.app.model

data class ChatMessage(
    val id: Long,
    val role: String,
    val text: String,
    val imagePath: String,
    val time: Long,
    /** Аудио или видео, созданное Джарвисом (файл в filesDir/media). */
    val mediaPath: String = "",
    /** "audio" или "video". */
    val mediaKind: String = ""
)
