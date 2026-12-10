package dev.codyncspot.connection

/** Bounded, numbers-only diagnostics. One instance per connection attempt; no protocol inputs enter the sink. */
class AttemptTrace(
    private val host: Int,
    private val attempt: Int,
    private val nowMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
    private val log: (String) -> Unit = {},
) {
    private val start = nowMillis()
    private val phases = mutableSetOf<Phase>()
    private var events = 0L
    private var bytes = 0L

    @Volatile private var complete = false

    val collecting: Boolean get() = host > 0 && !complete

    enum class Phase {
        START, SECURED, RACE_WINNER, RACE_FINALIZED, HELLO_QUEUED, HELLO_WRITTEN,
        HELLO_FIRST_WIRE, HELLO_DECRYPTED, HELLO_COMPLETED, SUBSCRIBE_SENT, FIRST_EVENT, READY,
    }

    @Synchronized
    fun mark(phase: Phase) {
        if (host <= 0 || complete || !phases.add(phase)) return
        log("h$host a$attempt phase=$phase elapsed=${nowMillis() - start} events=$events bytes=$bytes")
    }

    /** Applied plaintext RPC envelope bytes, including JSON; first catch-up only, through reducer readiness. */
    @Synchronized
    fun event(size: Int) {
        if (host <= 0 || complete) return
        events++
        bytes += size.coerceAtLeast(0)
        mark(Phase.FIRST_EVENT)
    }

    @Synchronized
    fun ready() {
        mark(Phase.READY)
        complete = true
    }

    companion object {
        private const val NANOS_PER_MILLI = 1_000_000L
        val NONE = AttemptTrace(0, 0)
    }
}
