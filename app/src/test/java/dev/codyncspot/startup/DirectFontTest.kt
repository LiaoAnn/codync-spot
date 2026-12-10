package dev.codyncspot.startup

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import dev.codyncspot.ui.common.SpotType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #82: opening the CJK face straight from its file gives the very face the system font search finds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DirectFontTest {
    private fun face(font: Font) =
        Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build()).setSystemFallback("sans-serif").build()

    private fun width(
        face: Typeface,
        text: String,
    ) = Paint().apply {
        typeface = face
        textSize = 23f
    }.measureText(text)

    @Test
    fun theFileGivesTheSameFaceAsTheSearch() {
        val searched = requireNotNull(SpotType.systemFont()) { "the search finds the face here" }
        val direct = requireNotNull(SpotType.directFont(requireNotNull(searched.file).parentFile!!))
        assertEquals(searched.file, direct.file)
        assertEquals(searched.ttcIndex, direct.ttcIndex)
        assertEquals(searched.style.weight, direct.style.weight)
        assertEquals(searched.style.slant, direct.style.slant)
        for (text in listOf("Code Review", "CI 看門狗", "部署小幫手 0123")) {
            assertEquals(text, width(face(searched), text), width(face(direct), text), 0f)
        }
    }

    @Test
    fun noFileMeansTheSearchIsUsed() {
        val empty = TemporaryFolder().apply { create() }
        try {
            assertNull(SpotType.directFont(empty.root))
        } finally {
            empty.delete()
        }
    }
}
