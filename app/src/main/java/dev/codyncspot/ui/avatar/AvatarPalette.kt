// Source: leepokai/Codync v2.58.3, Apache-2.0,
// apps/ios/Kit/Sources/CodyncKit/Design/Theme.swift (AvatarPalette).
// Ported and modified: Android ARGB colors keyed by the shared enum.
package dev.codyncspot.ui.avatar

import dev.codyncspot.model.AvatarColor

internal object AvatarPalette {
    private val colors = intArrayOf(
        0xff2b2b2b.toInt(), 0xff936439.toInt(), 0xffff263c.toInt(), 0xffff6700.toInt(),
        0xffff9800.toInt(), 0xff00c972.toInt(), 0xff00bca6.toInt(), 0xff1084fe.toInt(),
        0xff9159fe.toInt(), 0xffff309b.toInt(), 0xff777777.toInt(),
    )

    fun color(color: AvatarColor): Int = colors[color.ordinal]
}
