package dev.codyncspot.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttemptTraceTest {
    @Test
    fun attemptsKeepTheirOwnClockCountsAndFinitePhases() {
        var now = 100L
        val lines = mutableListOf<String>()
        val one = AttemptTrace(1, 1, { now }, lines::add)
        now = 110
        val two = AttemptTrace(1, 2, { now }, lines::add)
        one.mark(AttemptTrace.Phase.HELLO_QUEUED)
        one.mark(AttemptTrace.Phase.HELLO_QUEUED)
        two.mark(AttemptTrace.Phase.HELLO_QUEUED)
        one.event(42)
        one.ready()
        two.ready()
        assertEquals(5, lines.size)
        assertTrue(lines[0].contains("h1 a1 phase=HELLO_QUEUED elapsed=10"))
        assertTrue(lines[1].contains("h1 a2 phase=HELLO_QUEUED elapsed=0"))
        assertTrue(lines[3].contains("events=1 bytes=42"))
        assertTrue(lines[4].contains("events=0 bytes=0"))
        assertTrue(lines.all { it.matches(Regex("[A-Za-z0-9_ =]+")) })
    }

    @Test
    fun disabledAndCompletedTracesDoNotKeepCountingOrLogging() {
        val lines = mutableListOf<String>()
        AttemptTrace.NONE.event(99)
        val trace = AttemptTrace(1, 1, { 0 }, lines::add)
        trace.ready()
        repeat(1000) {
            trace.event(99)
            trace.ready()
        }
        assertEquals(1, lines.size)
    }
}
