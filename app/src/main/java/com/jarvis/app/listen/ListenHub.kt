package com.jarvis.app.listen

/**
 * Честный снимок фонового слушателя. Служба сама выставляет флаги.
 * Пока служба не запущена, running остаётся false — интерфейс не рисует «слушаю».
 */
object ListenHub {
    @Volatile var running: Boolean = false
    @Volatile var paused: Boolean = false
    @Volatile var modelReady: Boolean = false
    @Volatile var engine: String = "нет"
    @Volatile var modelNote: String =
        "Модель офлайн-распознавания не скачана. Слово «Джарвис» в фоне не слушаю."
    @Volatile var status: String = "Фон выключен"
    @Volatile var heard: String = ""
    @Volatile var lastAudioAt: Long = 0L
}
