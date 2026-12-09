package dev.codyncspot.ui.avatar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarMotionTest {
    @Test fun allGatesMustBeOpenAndIdleNeverSchedules() {
        val gate = AvatarMotion()
        assertFalse(gate.allowed)
        gate.active = true
        gate.attached = true
        gate.visible = true
        gate.foreground = true
        gate.scale = 1f
        gate.mood = AvatarMood.WORKING
        assertTrue(gate.allowed)
        gate.active = false
        assertFalse(gate.allowed)
        gate.active = true
        gate.visible = false
        assertFalse(gate.allowed)
        gate.visible = true
        gate.foreground = false
        assertFalse(gate.allowed)
        gate.foreground = true
        gate.scale = 0f
        assertFalse(gate.allowed)
        gate.scale = 1f
        gate.attached = false
        assertFalse(gate.allowed)
        gate.attached = true
        gate.mood = AvatarMood.IDLE
        assertFalse(gate.allowed)
        gate.mood = AvatarMood.NEEDS_YOU
        assertTrue(gate.allowed)
    }

    @Test fun neverRendersMoreThanTwentyFramesPerSecond() {
        val gate = AvatarMotion()
        assertTrue(gate.due(0))
        assertFalse(gate.due(1))
        assertFalse(gate.due(49))
        assertTrue(gate.due(50))
        assertFalse(gate.due(99))
        assertTrue(gate.due(100))
    }
}
