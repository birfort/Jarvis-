package com.jarvis.app.listen.room

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class RoomSyncLogicTest {
    private fun state(playing: Boolean = true) =
        PlayerState("a", "a", "t", "x", 200_000, null, playing, 10_000, 1_000_000, "h")

    @Test fun offsetUsesLowestRtt() {
        assertEquals(5_000L, RoomSync.bestOffset(listOf(Triple(0L, 9_000L, 1_000L), Triple(2_000L, 7_050L, 2_100L))))
    }

    @Test fun expectedPosition() {
        assertEquals(15_000L, RoomSync.expectedPosition(state(), 1_005_000))
        assertEquals(10_000L, RoomSync.expectedPosition(state(false), 1_005_000))
        assertEquals(200_000L, RoomSync.expectedPosition(state(), 9_000_000))
    }

    @Test fun seekOnlyAboveThreshold() {
        assertNull(RoomSync.seekTarget(state(), 13_300, 1_005_000))
        assertEquals(15_000L, RoomSync.seekTarget(state(), 13_000, 1_005_000))
        assertEquals(15_000L, RoomSync.seekTarget(state(), 17_000, 1_005_000))
    }

    @Test fun snapshotExcludesForeignAndSurvivesForeignPlayback() {
        val first = HostQueue.capture<String>(null, listOf("a", "b"), 1, 42, { it }, emptySet())!!
        assertEquals(QueueSnapshot(listOf("a", "b"), 1, 42), first)
        // играет чужой трек — снимок не меняется
        assertEquals(first, HostQueue.capture(first, listOf("z"), 0, 5, { it }, setOf("z")))
        // хост перешёл дальше по своей очереди — снимок обновился без чужих
        assertEquals(
            QueueSnapshot(listOf("a", "b", "c"), 2, 7),
            HostQueue.capture(first, listOf("a", "z", "b", "c"), 3, 7, { it }, setOf("z"))
        )
    }

    private val next = TrackRef("b", "next", "x", 180_000)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test fun nextTrackIsOptionalForOldPayloads() {
        val old = """{"trackId":"a","sourceKey":"a","title":"t","artist":"x","durationMs":1,"isPlaying":true,
            "positionMs":0,"serverUpdatedAtMs":0,"hostId":"h"}"""
        val decoded = json.decodeFromString(PlayerState.serializer(), old)
        assertNull(decoded.nextTrack)
        assertFalse(decoded.fromGuest)
    }

    @Test fun nextTrackSurvivesRoundTrip() {
        val s = state().copy(nextTrack = next, fromGuest = true)
        assertEquals(s, json.decodeFromString(PlayerState.serializer(), json.encodeToString(PlayerState.serializer(), s)))
    }

    @Test fun guestAheadOnlyNearTheEnd() {
        val s = state().copy(nextTrack = next)
        // позиция хоста 10 с + 187 с = 197 с из 200
        assertTrue(RoomSync.aheadOfHost(s, "b", 1_187_000))
        assertFalse(RoomSync.aheadOfHost(s, "b", 1_005_000))
        assertFalse(RoomSync.aheadOfHost(s, "z", 1_187_000))
        assertFalse(RoomSync.aheadOfHost(s.copy(isPlaying = false), "b", 1_187_000))
    }

    @Test fun driftAfterReconnectUsesNewOffset() {
        // после смены сети часы измерены заново: локальные 500 с ≈ серверные 1030 с
        val offset = RoomSync.bestOffset(listOf(Triple(499_900L, 1_030_000L, 500_100L)))
        assertEquals(40_000L, RoomSync.seekTarget(state(), 12_000, 500_000 + offset))
        assertNull(RoomSync.seekTarget(state(), 39_000, 500_000 + offset))
    }

    @Test fun staleOnlyWhileHostPlays() {
        assertTrue(RoomSync.isStale(13_000, true))
        assertFalse(RoomSync.isStale(13_000, false))
        assertFalse(RoomSync.isStale(3_000, true))
    }

    @Test fun backoffGrowsAndCaps() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L), (0..2).map(RoomSync::backoffMs))
        assertEquals(30_000L, RoomSync.backoffMs(50))
    }
}
