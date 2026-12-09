package dev.codyncspot.ui.avatar

import dev.codyncspot.model.BotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarInkTest {
    @Test fun failedAndOtherKeepIdleFace() {
        assertEquals(AvatarMood.IDLE, AvatarMood.of(BotStatus.FAILED))
        assertEquals(AvatarMood.IDLE, AvatarMood.of(BotStatus.OTHER))
        assertEquals(AvatarMood.WORKING, AvatarMood.of(BotStatus.WORKING))
        assertEquals(AvatarMood.NEEDS_YOU, AvatarMood.of(BotStatus.NEEDS_YOU))
    }

    @Test fun fixedCenterInkMatchesIosFormula() {
        val ink = AvatarInk()
        ink.update(4, 4, 90f, -0.7, 0, false, Double.NaN)
        assertEquals(0.8553765933598829, ink.shade, 0.0000001)
        assertEquals(0.7421506373439533, ink.ink, 0.0000001)
        assertEquals(0.6384414833997073, ink.tint, 0.0000001)
        assertEquals(3.8264519120318594, ink.radius.toDouble(), 0.000001)
        assertFalse(ink.eye)
    }

    @Test fun hollowEyesMoveByWholeCellsAndBlinkClosesUpperRow() {
        val ink = AvatarInk()
        ink.update(3, 3, 90f, -0.7, 0, false, Double.NaN)
        assertTrue(ink.eye)
        ink.update(3, 3, 90f, -0.7, 1, false, Double.NaN)
        assertFalse(ink.eye)
        ink.update(3, 4, 90f, -0.7, 1, true, Double.NaN)
        assertFalse(ink.eye)
        ink.update(4, 4, 90f, -0.7, 1, true, Double.NaN)
        assertTrue(ink.eye)
    }

    @Test fun nonCenterWorkingAndTwoRipplePhasesMatchIndependentIosGoldens() {
        val ink = AvatarInk()
        val inputs = listOf(1.1 to Double.NaN, -0.7 to 2.0, -0.7 to 5.0)
        val shades = listOf(.9954237666130723, .35979772626504036, .5534360109017936)
        val radii = listOf(3.9945085199356862, 3.231757271518048, 3.464123213082152)
        val inks = listOf(.798169506645229, .5439190905060162, .6213744043607174)
        val tints = listOf(.9885594165326808, 0.0, 0.0)
        inputs.forEachIndexed { i, (yaw, phase) ->
            ink.update(2, 7, 90f, yaw, 0, false, phase)
            assertEquals(shades[i], ink.shade, .0000001)
            assertEquals(radii[i], ink.radius.toDouble(), .000001)
            assertEquals(inks[i], ink.ink, .0000001)
            assertEquals(tints[i], ink.tint, .0000001)
        }
    }
}
