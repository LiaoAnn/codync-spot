package dev.codyncspot.startup

import dev.codyncspot.startup.StartupTimeline.Milestone
import dev.codyncspot.startup.StartupTimeline.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupTimelineTest {
    private var now = 0L
    private var main = true
    private val lines = mutableListOf<String>()
    private val timeline = StartupTimeline({ now }, { main }, { lines += it })

    @Test
    fun milestonesCountFromTheProcessStartAndStepsNameTheirThread() {
        now = 1_000
        timeline.beginCold(processStartMillis = 400)
        timeline.count("hosts", 2)
        timeline.measure(Step.ACTIVITY_CREATE) { now += 120 }
        main = false
        timeline.measure(Step.KEYSTORE) { now += 300 }
        timeline.measure(Step.KEYSTORE) { main = true } // only the first run of a step counts
        timeline.mark(Milestone.FIRST_FRAME)
        timeline.mark(Milestone.FIRST_FRAME)
        assertTrue(timeline.report())
        assertFalse("once per launch", timeline.report())
        assertEquals(
            "launch=cold hosts=2 firstFrame=1020ms botsShown=- firstRoster=- allRosters=- " +
                "activityCreate=120ms@main keystore=300ms@bg",
            lines.single(),
        )
    }

    @Test
    fun aWarmLaunchCountsFromItsOwnStartWithAFreshSummary() {
        timeline.beginCold(0)
        timeline.mark(Milestone.FIRST_FRAME)
        timeline.report()
        now = 5_000
        timeline.beginWarm()
        now = 5_040
        timeline.mark(Milestone.FIRST_FRAME)
        assertTrue(timeline.report())
        assertTrue(lines.last(), lines.last().startsWith("launch=warm firstFrame=40ms"))
    }
}
