package dev.codyncspot.connection

import dev.codyncspot.data.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** Synthetic ignored history envelopes, not official entry/artifact/icon shapes or Spot throughput. */
class StartupTailExperimentTest {
    @Test
    fun fixedBotCountHistoryAndHelloDelayMatrix() = runBlocking {
        for (history in listOf(0, 200, 2000)) {
            for (helloDelay in listOf(0L, 200L)) {
                val hosts = listOf(FakeHost(1), FakeHost(2))
                val lines = Collections.synchronizedList(mutableListOf<String>())
                val connections = hosts.mapIndexed { index, host ->
                    val url = "http://h${index + 1}.test"
                    val observer = object : ConnectionEvents {
                        override fun newAttempt() = AttemptTrace(index + 1, 1, log = lines::add)
                    }
                    HostConnectionFactoryImpl(
                        SystemClock,
                        FakeDialer(mapOf(url to host)),
                        events = { observer },
                    ).create(host.paired(url), ByteArray(32) { 9 })
                }
                val servers = hosts.mapIndexed { index, host ->
                    launch {
                        val side = host.accept()
                        side.handshake()
                        val hello = requireNotNull(side.receiveInner())
                        if (index == 1) delay(helloDelay)
                        side.ok(hello, buildJsonObject { put("computerId", host.computerId) })
                        val sub = requireNotNull(side.receiveInner())
                        side.event(sub, hostHello(1, history + 1L))
                        repeat(history) {
                            side.event(
                                sub,
                                buildJsonObject {
                                    put("type", "entry")
                                    put("rev", 1)
                                    put("syntheticPadding", "x".repeat(1024))
                                },
                            )
                        }
                        side.event(sub, botEvent("b1", 1))
                        repeat(100) { side.event(sub, botEvent("b1", 2)) }
                    }
                }
                try {
                    connections.forEach { it.start() }
                    withTimeout(30_000) { connections.forEach { it.status.first { state -> state.rosterReady } } }
                    connections.forEach { assertEquals(1, it.status.value.bots.size) }
                    verifyAndPrint(lines.toList(), history, helloDelay)
                } finally {
                    connections.forEach { it.stop() }
                    servers.forEach { it.cancel() }
                }
            }
        }
    }

    private fun verifyAndPrint(lines: List<String>, history: Int, helloDelay: Long) {
        val ready = lines.filter { "phase=READY " in it }
        assertEquals(2, ready.size)
        assertTrue(ready.all { "events=${history + 2} " in it })
        println("TAIL synthetic history=$history helloDelay=$helloDelay " + ready.joinToString(" | "))
        fun elapsed(phase: String): Long = lines.first { "h2 a1 phase=$phase " in it }
            .substringAfter("elapsed=").substringBefore(' ').toLong()
        val helloMs = elapsed("HELLO_DECRYPTED") - elapsed("HELLO_QUEUED")
        val catchupMs = elapsed("READY") - elapsed("FIRST_EVENT")
        assertTrue(helloMs >= helloDelay)
        println("TAIL h2 helloWait=$helloMs catchup=$catchupMs")
        val phases = lines.filter { it.startsWith("h2 ") }
        val names = phases.map { it.substringAfter("phase=").substringBefore(' ') }
        for (phase in AttemptTrace.Phase.entries) assertTrue("missing $phase", phase.name in names)
    }

    @Test
    fun heldHelloDoesNotBlockOtherHost() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val hosts = listOf(FakeHost(1), FakeHost(2))
        val connections = hosts.mapIndexed { index, host ->
            val url = "http://h${index + 1}.test"
            HostConnectionFactoryImpl(SystemClock, FakeDialer(mapOf(url to host)))
                .create(host.paired(url), ByteArray(32) { 9 })
        }
        val servers = hosts.mapIndexed { index, host ->
            launch {
                val side = host.accept()
                side.handshake()
                val hello = requireNotNull(side.receiveInner())
                if (index == 1) release.await()
                side.ok(hello, buildJsonObject { put("computerId", host.computerId) })
                val sub = requireNotNull(side.receiveInner())
                side.event(sub, hostHello(1, 1))
                side.event(sub, botEvent("b1", 1))
            }
        }
        try {
            connections.forEach { it.start() }
            withTimeout(10_000) { connections[0].status.first { it.rosterReady } }
            assertTrue(!connections[1].status.value.rosterReady)
            release.complete(Unit)
            withTimeout(10_000) { connections[1].status.first { it.rosterReady } }
        } finally {
            connections.forEach { it.stop() }
            servers.forEach { it.cancel() }
        }
        Unit
    }
}
