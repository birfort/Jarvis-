package com.jarvis.app.v8

import com.jarvis.app.island.IslandPrefs
import com.jarvis.app.island.Kind

/**
 * v8.0: фильтр карточек острова для пресетов.
 * stealth — остров показывает только критичное и то, что вызвал сам пользователь;
 * blockPopups — глушит всплывающие уведомления (сообщения, коды, буфер, зарядка, Bluetooth…).
 * Воздушная тревога, звонки, будильник, голос и подтверждения агента не блокируются никогда.
 */
object PopupGate {
    private val always = setOf(Kind.VOICE, Kind.CONFIRM, Kind.CALL, Kind.CALL_ACTIVE, Kind.ALARM, Kind.AIRALERT)
    private val userInitiated = setOf(Kind.ANSWER, Kind.QUICK, Kind.QR, Kind.LOOKUP, Kind.TRACKID)
    private val popups = setOf(
        Kind.MESSAGE, Kind.CLIP, Kind.OTP, Kind.LOOKUP, Kind.TRACKID, Kind.BLUETOOTH, Kind.CHARGE,
        Kind.BATTERY, Kind.PULSE, Kind.TEST, Kind.HOOK
    )

    fun blocked(kind: Kind): Boolean {
        if (kind in always) return false
        if (IslandPrefs.b("stealth") && kind !in userInitiated) return true
        if (IslandPrefs.b("blockPopups") && kind in popups && kind !in userInitiated) return true
        return false
    }
}
