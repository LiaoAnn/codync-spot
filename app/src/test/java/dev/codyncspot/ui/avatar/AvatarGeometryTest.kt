package dev.codyncspot.ui.avatar

import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AvatarGeometryTest {
    // Independently sampled upstream normalized silhouettes at (col+.5)/9, (row+.5)/9.
    // Quadratic/cubic paths sampled at 100 subdivisions, blob at upstream's 64 vertices.
    @Test fun allEightSilhouettesMatchUpstreamGrid() {
        val golden = listOf(
            "...###.../..#####../.#######./.#######./.########/#########/.#######./.######../.........",
            "........./..#####../.#######./#########/#########/#########/.#######./..#####../.........",
            "..#####../.#######./#########/#########/#########/#########/#########/.#######./..#####..",
            "..#####../.#######./.#######./.#######./.#######./.#######./.#######./.#######./..#####..",
            "....#..../...###.../...###.../..#####../.#######./.#######./#########/#########/...###...",
            "...###.../.#######./#########/#########/#########/#########/#########/.#######./...###...",
            "........./...###.../..#####../.#######./#########/#########/#########/..#####../.........",
            "....#..../...###.../..#####../.#######./.#######./.#######./.#######./.#######./..#####..",
        )
        AvatarShape.entries.forEachIndexed { index, shape ->
            assertEquals(shape.wire, golden[index], AvatarGeometry(shape).mask())
        }
    }

    @Test fun unknownWireValuesUseContractDefaultsAndPaletteHasAllElevenSwatches() {
        assertEquals(AvatarShape.BLOB, AvatarShape.fromWire("unknown"))
        assertEquals(AvatarColor.BLUE, AvatarColor.fromWire("unknown"))
        assertEquals(0xff1084fe.toInt(), AvatarPalette.color(AvatarColor.fromWire("unknown")))
        assertEquals(11, AvatarColor.entries.map { AvatarPalette.color(it) }.distinct().size)
    }
}
