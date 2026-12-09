package dev.codyncspot.roster

import dev.codyncspot.data.CloseOutcome
import dev.codyncspot.fake.FakeClock
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReconnectPolicyImplTest {
    @Test
    fun delaysHaveFullJitterAndStableConnectionResets() {
        val clock = FakeClock()
        val random = Random(14)
        val expected = Random(14)
        val policy = ReconnectPolicyImpl(clock, random)
        for (cap in listOf(1000L, 2000L, 4000L, 8000L, 16000L, 30000L, 30000L)) {
            val delay = policy.nextDelayMillis()
            assertEquals(expected.nextLong(cap), delay)
            assertTrue(delay in 0 until cap)
        }
        policy.onConnected()
        clock.advance(59999)
        policy.onClose(1006)
        assertEquals(expected.nextLong(30000), policy.nextDelayMillis())
        policy.onConnected()
        clock.advance(60000)
        policy.onClose(1006)
        assertEquals(expected.nextLong(1000), policy.nextDelayMillis())
    }

    @Test
    fun closeCodesHaveExplicitOutcomes() {
        val policy = ReconnectPolicyImpl(FakeClock(), Random(1))
        for (code in listOf(4001, 4003)) {
            assertEquals(CloseOutcome.Stop(HostLink.NeedsPairing(PairingLoss.REVOKED)), policy.onClose(code))
        }
        assertEquals(CloseOutcome.Stop(HostLink.NeedsPairing(PairingLoss.EXPIRED)), policy.onClose(4410))
        assertEquals(CloseOutcome.Stop(HostLink.UpdateNeeded(UpdateSide.APP)), policy.onClose(4400))
        for (code in listOf(4011, 4100)) assertEquals(CloseOutcome.ReconnectNow, policy.onClose(code))
        for (code in listOf(1000, 1006, 4009, 4999)) assertEquals(CloseOutcome.Backoff, policy.onClose(code))
    }

    @Test
    fun networkFailureWithoutCloseFrameConsumesStableResetOnce() {
        val clock = FakeClock()
        val policy = ReconnectPolicyImpl(clock, Random(14))
        val expected = Random(14)
        policy.onConnected()
        clock.advance(60000)
        assertEquals(expected.nextLong(1000), policy.nextDelayMillis())
        assertEquals(expected.nextLong(2000), policy.nextDelayMillis())
        assertEquals(expected.nextLong(4000), policy.nextDelayMillis())
    }
}
