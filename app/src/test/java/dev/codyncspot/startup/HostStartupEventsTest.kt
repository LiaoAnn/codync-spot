package dev.codyncspot.startup

import dev.codyncspot.model.HostId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HostStartupEventsTest {
    private var now = 0L
    private val timeline = StartupTimeline({ now })

    @Test
    fun recreatingConnectionKeepsAttemptSequenceAndBoundsLogs() {
        val lines = mutableListOf<String>()
        val events = HostStartupEvents(timeline, lines::add)
        repeat(100) {
            events.forHost(HostId("private-computer")).newAttempt()
                .mark(dev.codyncspot.connection.AttemptTrace.Phase.START)
        }
        assertEquals(3, lines.size)
        assertEquals(listOf("a1", "a2", "a3"), lines.map { it.split(' ')[1] })
        assertFalse(lines.joinToString().contains("private"))
    }

    @Test
    fun eachComputersStepsAreNumberedInConnectionOrderWithoutIds() {
        timeline.beginCold(0)
        val events = HostStartupEvents(timeline)
        val first = events.forHost(HostId("computer-secret-a"))
        val second = events.forHost(HostId("computer-secret-b"))
        now = 100
        first.socketOpened()
        second.socketOpened()
        first.attemptFailed()
        now = 400
        first.secured(helloMillis = 120, finishMillis = 80)
        now = 450
        first.helloAnswered()
        now = 500
        first.rosterReady()
        now = 900
        first.rosterReady() // only the first counts
        val tail = timeline.summary().substringAfter("allRosters=- ")
        assertEquals(
            "h1.open=100ms h2.open=100ms h1.secure=400ms h1.helloCrypto=120ms h1.welcomeCrypto=80ms h1.failed=1 " +
                "h1.hello=450ms h1.roster=500ms",
            tail,
        )
        assertFalse(timeline.summary().contains("secret"))
        events.forHost(HostId("computer-secret-a")) // the same computer keeps its number
        events.forHost(HostId("computer-secret-c")).socketOpened()
        assertEquals(true, timeline.summary().contains("h3.open=900ms"))
    }
}
