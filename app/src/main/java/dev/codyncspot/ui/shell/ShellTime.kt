package dev.codyncspot.ui.shell

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * The shell's own timer: monotonic time and main-thread callbacks. The shared wall [dev.codyncspot.data.Clock] can jump
 * (time sync, time zones), so the paired screen's 2 s and the burn-in's 5 min run on this; tests inject a fake.
 */
internal interface ShellScheduler {
    fun nowMonotonicMillis(): Long

    fun postDelayed(
        delayMillis: Long,
        task: Runnable,
    )

    fun remove(task: Runnable)
}

/** [SystemClock.elapsedRealtime] and the main looper. */
internal class MainThreadScheduler : ShellScheduler {
    private val handler = Handler(Looper.getMainLooper())

    override fun nowMonotonicMillis(): Long = SystemClock.elapsedRealtime()

    override fun postDelayed(
        delayMillis: Long,
        task: Runnable,
    ) {
        handler.postDelayed(task, delayMillis)
    }

    override fun remove(task: Runnable) = handler.removeCallbacks(task)
}

/**
 * Burn-in protection: every [PERIOD_MS] the whole screen moves to the next of a few poses within ±[MAX_PX] px, so a
 * still character doesn't sit on the same pixels for hours. The wall clock only picks where the sequence starts.
 */
internal object BurnIn {
    const val PERIOD_MS = 300_000L
    const val MAX_PX = 4

    /** Every pose differs from the one before it (also around the end of the list). */
    private val poses =
        listOf(
            0 to 0,
            MAX_PX to -MAX_PX,
            -MAX_PX to MAX_PX,
            MAX_PX to MAX_PX,
            -MAX_PX to -MAX_PX,
            0 to MAX_PX,
            MAX_PX to 0,
            0 to -MAX_PX,
            -MAX_PX to 0,
        )

    fun seed(wallMillis: Long): Long = Math.floorDiv(wallMillis, PERIOD_MS)

    fun pose(
        seed: Long,
        cycle: Long,
    ): Pair<Int, Int> = poses[Math.floorMod(seed + cycle, poses.size.toLong()).toInt()]
}
