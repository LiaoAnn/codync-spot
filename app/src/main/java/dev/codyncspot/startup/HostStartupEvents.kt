package dev.codyncspot.startup

import dev.codyncspot.connection.AttemptTrace
import dev.codyncspot.connection.ConnectionEvents
import dev.codyncspot.model.HostId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Each computer's first connection of a launch, in the startup summary (#82): `h1.open`, `h1.secure`, `h1.hello`,
 * `h1.roster` (milliseconds since the launch began), `h1.helloCrypto` / `h1.welcomeCrypto` (the handshake's crypto,
 * milliseconds) and `h1.failed` (addresses that failed before the first handshake won). Computers are numbered in
 * the order their connections are made (paired order); their ids, names and addresses never appear.
 */
class HostStartupEvents(
    private val timeline: StartupTimeline,
    private val traceLog: (String) -> Unit = {},
) {
    private val labels = ConcurrentHashMap<HostId, String>()
    private val next = AtomicInteger(1)
    private val observers = ConcurrentHashMap<HostId, ConnectionEvents>()

    fun forHost(id: HostId): ConnectionEvents {
        val label = labels.getOrPut(id) { "h${next.getAndIncrement()}" }
        return observers.getOrPut(id) { Events(label) }
    }

    private inner class Events(
        private val label: String,
    ) : ConnectionEvents {
        private val failed = AtomicInteger()
        private val attempts = AtomicInteger()

        override fun newAttempt(): AttemptTrace {
            val attempt = attempts.incrementAndGet()
            return if (attempt <= MAX_ATTEMPTS) {
                AttemptTrace(label.drop(1).toInt(), attempt, log = traceLog)
            } else {
                AttemptTrace.NONE
            }
        }

        private fun at(step: String) = timeline.detail("$label.$step", "${timeline.sinceStart()}ms")

        override fun socketOpened() = at("open")

        override fun attemptFailed() {
            failed.incrementAndGet()
        }

        override fun secured(
            helloMillis: Long,
            finishMillis: Long,
        ) {
            at("secure")
            timeline.detail("$label.helloCrypto", "${helloMillis}ms")
            timeline.detail("$label.welcomeCrypto", "${finishMillis}ms")
            timeline.detail("$label.failed", failed.get().toString())
        }

        override fun helloAnswered() = at("hello")

        override fun rosterReady() = at("roster")
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
