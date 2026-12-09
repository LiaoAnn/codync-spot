// Source: leepokai/Codync v2.58.3, Apache-2.0,
// apps/ios/Kit/Sources/CodyncKit/Design/CharacterAvatar.swift (DottedBody.inks).
// Ported and modified: reusable scalar ink, fixed 9x9 Canvas grid, no per-frame objects.
@file:Suppress("MagicNumber") // Upstream light, radius and eye constants.

package dev.codyncspot.ui.avatar

import dev.codyncspot.model.BotStatus
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class AvatarMood {
    IDLE,
    WORKING,
    NEEDS_YOU,
    ;

    companion object {
        fun of(status: BotStatus): AvatarMood =
            when (status) {
                BotStatus.WORKING -> WORKING
                BotStatus.NEEDS_YOU -> NEEDS_YOU
                else -> IDLE
            }
    }
}

/** Reused output of the upstream light calculation; NaN phase means no ripple. */
internal class AvatarInk {
    var shade = 0.0
        private set
    var radius = 0f
        private set
    var ink = 0.0
        private set
    var tint = 0.0
        private set
    var eye = false
        private set

    @Suppress("LongParameterList") // Scalar pose arguments avoid allocating a pose object per dot.
    fun update(row: Int, col: Int, size: Float, yaw: Double, glance: Int, blinking: Boolean, phase: Double) {
        val u = (col + 0.5) * 2 / 9 - 1
        val v = 1 - (row + 0.5) * 2 / 9
        val z = sqrt(max(0.2, 1 - u * u - v * v))
        val lx = sin(yaw) * 0.8
        val ly = 0.55
        val lz = cos(yaw) * 0.5 + 0.6
        val length = sqrt(lx * lx + ly * ly + lz * lz)
        val normal = sqrt(u * u + v * v + z * z)
        shade = 0.3 + 0.7 * max(0.0, (u * lx + v * ly + z * lz) / (normal * length))
        if (!phase.isNaN()) {
            val ripple = 0.5 + 0.5 * sin(sqrt(u * u + v * v) * 9 - phase)
            shade *= 0.6 + 0.4 * ripple
        }
        radius = (size / 9 * 0.4 * (0.7 + 0.3 * shade)).toFloat()
        ink = 0.4 + 0.4 * shade
        tint = max(0.0, (shade - 0.6) / 0.4)
        eye = (col == 3 + glance || col == 6 + glance) && (row == 4 || (!blinking && row == 3))
    }
}
