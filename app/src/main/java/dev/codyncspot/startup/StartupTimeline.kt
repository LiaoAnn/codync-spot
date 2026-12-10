package dev.codyncspot.startup

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * How long one app launch took (#82), as one logcat line the owner reads on the real Spot:
 * `adb logcat -s SpotStartup`. Plain JVM code; the Android side gives it the clock, the launch's start, the main-thread
 * check and the logger.
 *
 * Milestones are milliseconds since the launch began (the process start for a cold launch). Steps are how long a piece
 * of work took and on which thread (`@main` or `@bg`). Only numbers and counts are ever recorded: never a key, link,
 * address, code or name.
 */
class StartupTimeline(
    private val nowMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
    private val isMainThread: () -> Boolean = { false },
    private val log: (String) -> Unit = {},
) {
    @Volatile private var base: Long = nowMillis()

    @Volatile private var cold = true
    private val milestones = ConcurrentHashMap<Milestone, Long>()
    private val steps = ConcurrentHashMap<Step, String>()
    private val counts = ConcurrentHashMap<String, Int>()
    private val details = LinkedHashMap<String, String>()
    private val reported = AtomicBoolean(false)

    /** The points the summary names, in its order. */
    enum class Milestone(
        val label: String,
    ) {
        /** The first frame of the main screen was drawn. */
        FIRST_FRAME("firstFrame"),

        /** The first frame that showed bots (saved or live). */
        BOTS_SHOWN("botsShown"),

        /** The first computer's live roster arrived. */
        FIRST_ROSTER("firstRoster"),

        /** Every paired computer's live roster arrived. */
        ALL_ROSTERS("allRosters"),
    }

    /** The work the summary times, in its order. */
    enum class Step(
        val label: String,
    ) {
        APP_CREATE("appCreate"),
        ACTIVITY_CREATE("activityCreate"),
        FONT_WAIT("fontWait"),
        FONTS("fonts"),
        STORE_READ("storeRead"),
        REPOSITORY_START("repositoryStart"),
        KEYSTORE("keystore"),
        DEVICE_KEYS("deviceKeys"),
        OKHTTP("okhttp"),
        CRYPTO_WARM("cryptoWarm"),
    }

    /** A cold launch counts from [processStartMillis] (same clock); its Application work is kept. */
    fun beginCold(processStartMillis: Long) {
        base = processStartMillis
        cold = true
    }

    /** A later launch in the same process counts from now and starts a new summary. */
    fun beginWarm() {
        base = nowMillis()
        cold = false
        milestones.clear()
        steps.clear()
        counts.clear()
        synchronized(details) { details.clear() }
        reported.set(false)
    }

    /** Records [milestone] the first time only. */
    fun mark(milestone: Milestone) {
        milestones.putIfAbsent(milestone, nowMillis() - base)
    }

    fun has(milestone: Milestone): Boolean = milestones.containsKey(milestone)

    /** Milliseconds since this launch began. */
    fun sinceStart(): Long = nowMillis() - base

    /** A named number for the summary's tail (per-computer connection steps), the first value only, in order. */
    fun detail(
        key: String,
        value: String,
    ) {
        synchronized(details) { details.putIfAbsent(key, value) }
    }

    fun count(
        name: String,
        value: Int,
    ) {
        counts[name] = value
    }

    /** Runs [block], recording its time and thread the first time [step] runs in this launch. */
    fun <T> measure(
        step: Step,
        block: () -> T,
    ): T {
        val start = nowMillis()
        val main = isMainThread()
        try {
            return block()
        } finally {
            steps.putIfAbsent(step, "${nowMillis() - start}ms@${if (main) "main" else "bg"}")
        }
    }

    /** The one-line summary: milestones, counts, then steps; `-` for what didn't happen yet. */
    fun summary(): String =
        buildString {
            append("launch=").append(if (cold) "cold" else "warm")
            counts.toSortedMap().forEach { (name, value) -> append(' ').append(name).append('=').append(value) }
            Milestone.entries.forEach { m ->
                append(' ').append(m.label).append('=').append(milestones[m]?.let { "${it}ms" } ?: "-")
            }
            Step.entries.forEach { s -> steps[s]?.let { append(' ').append(s.label).append('=').append(it) } }
            synchronized(
                details,
            ) { details.forEach { (key, value) -> append(' ').append(key).append('=').append(value) } }
        }

    /** Logs [summary] once per launch; true if this call logged it. */
    fun report(): Boolean {
        if (!reported.compareAndSet(false, true)) return false
        log(summary())
        return true
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
