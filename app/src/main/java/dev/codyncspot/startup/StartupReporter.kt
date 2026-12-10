package dev.codyncspot.startup

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.SpotState
import dev.codyncspot.startup.StartupTimeline.Milestone

/**
 * Feeds one launch's milestones to [timeline] from the main window's draws and the states it shows, and logs the
 * summary once: after the first frame drawn with every computer's live roster, or at [stop] / [TIMEOUT_MILLIS],
 * whichever comes first (missing milestones print as `-`). Main thread only.
 */
internal class StartupReporter(
    private val timeline: StartupTimeline,
    private val root: View,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var botsBound = false
    private var noHosts = false
    private var reportOnNextDraw = false
    private var attached = false
    private val timeout = Runnable { finish() }

    // Pre-draw, then the first message after that traversal: the frame has been drawn by then. (OnDrawListener would
    // be closer, but it never runs without a real surface, as in the JVM tests.)
    private val drawn =
        ViewTreeObserver.OnPreDrawListener {
            handler.postAtFrontOfQueue { onDraw() }
            true
        }

    fun attach() {
        if (attached) return
        attached = true
        root.viewTreeObserver.addOnPreDrawListener(drawn)
        handler.postDelayed(timeout, TIMEOUT_MILLIS)
    }

    /** Every state the screen is bound to, before its frame is drawn. */
    fun onState(state: SpotState) {
        noHosts = state.hosts.isEmpty()
        if (state.hosts.any { it.bots.isNotEmpty() }) botsBound = true
        val live = state.hosts.count { it.link == HostLink.Connected && it.rosterReady }
        if (live > 0) timeline.mark(Milestone.FIRST_ROSTER)
        if (state.hosts.isNotEmpty() && live == state.hosts.size) {
            timeline.mark(Milestone.ALL_ROSTERS)
            reportOnNextDraw = true
        }
    }

    private fun onDraw() {
        timeline.mark(Milestone.FIRST_FRAME)
        if (botsBound) timeline.mark(Milestone.BOTS_SHOWN)
        // Not paired: the first frame is the whole launch.
        if (reportOnNextDraw || noHosts) finish()
    }

    /** The Activity stops: log what this launch got to. */
    fun stop() = finish()

    private fun finish() {
        if (!attached) return
        attached = false
        handler.removeCallbacks(timeout)
        root.viewTreeObserver.removeOnPreDrawListener(drawn)
        timeline.report()
    }

    companion object {
        const val TAG = "SpotStartup"
        const val TIMEOUT_MILLIS = 60_000L
    }
}
