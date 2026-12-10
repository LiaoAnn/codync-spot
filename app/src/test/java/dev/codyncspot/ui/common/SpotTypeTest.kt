package dev.codyncspot.ui.common

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.FontFamily
import android.view.View
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #68: one Noto Sans CJK TC Regular face for Han, Latin and digits, from the system's own fonts (no bundled font). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpotTypeTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @After
    fun normalFont() = RuntimeEnvironment.setFontScale(1f)

    @Test
    fun picksTheSystemTraditionalChineseRegularFace() {
        val font = SpotType.systemFont()
        assertNotNull("Android 11 ships NotoSansCJK-Regular.ttc", font)
        font!!
        assertEquals("NotoSansCJK-Regular.ttc", font.file?.name)
        assertEquals(SpotType.TC_TTC_INDEX, font.ttcIndex)
        assertEquals(SpotType.WEIGHT, font.style.weight)
    }

    @Test
    fun choiceFollowsFileIndexAndWeightNotOrder() {
        val tc = SpotType.Candidate("NotoSansCJK-Regular.ttc", 3, 400)
        val pick =
            SpotType.choose(
                listOf(
                    SpotType.Candidate("Roboto-Regular.ttf", 0, 400),
                    SpotType.Candidate("NotoSansCJK-Regular.ttc", 2, 400),
                    SpotType.Candidate("NotoSansCJK-Medium.ttc", 3, 500),
                    tc,
                ),
            )
        assertEquals(tc, pick)
        assertNull(SpotType.choose(listOf(SpotType.Candidate("Roboto-Regular.ttf", 0, 400))))
    }

    @Test
    fun faceIsRegularAndNeverSyntheticBold() {
        val face = SpotType.typeface()
        assertEquals(SpotType.WEIGHT, face.weight)
        assertFalse(face.isBold)
        val view = TextView(context).also { SpotType.apply(it, SpotType.Role.NAME) }
        assertFalse(view.paint.isFakeBoldText)
        assertEquals(SpotType.WEIGHT, view.typeface.weight)
    }

    @Test
    fun latinDigitsAndHanComeFromTheSameFont() {
        val only = SpotType.systemFont()!!
        val reference = Typeface.CustomFallbackBuilder(FontFamily.Builder(only).build()).build()
        for (sample in listOf("Code Review", "CI 看門狗", "2026 482 913", "助理 Finn 07")) {
            val spot = width(SpotType.typeface(), sample)
            assertEquals(sample, width(reference, sample), spot, 0.01f)
        }
        // The old path drew Latin in Roboto: the widths must really differ, or this test proves nothing.
        assertNotEquals(width(Typeface.DEFAULT, "Code Review"), width(SpotType.typeface(), "Code Review"), 0.5f)
    }

    @Test
    fun rolesCarryThe2cSizesInSp() {
        val sizes = SpotType.Role.entries.associate { it to (it.sp to it.lineSp) }
        assertEquals(23f to 28f, sizes[SpotType.Role.NAME])
        assertEquals(25f to 32f, sizes[SpotType.Role.BOT_NAME])
        assertEquals(20f to 28f, sizes[SpotType.Role.HOST])
        assertEquals(28f to 34f, sizes[SpotType.Role.TITLE])
        assertEquals(23f to 30f, sizes[SpotType.Role.BODY])
        // mdpi: 1 sp = 1 px at the normal font scale.
        val view = TextView(context).also { SpotType.apply(it, SpotType.Role.NAME) }
        assertEquals(23f, view.textSize, 0.01f)
    }

    @Test
    fun sizesFollowTheSystemFontScale() {
        RuntimeEnvironment.setFontScale(1.3f)
        val view = TextView(context).also { SpotType.apply(it, SpotType.Role.BODY) }
        assertEquals(23f * 1.3f, view.textSize, 0.05f)
    }

    @Test
    fun multiLineRolesKeepTheirLinePitchWithoutCuttingTheLastLine() {
        for (role in listOf(SpotType.Role.BODY, SpotType.Role.TITLE, SpotType.Role.BOT_NAME)) {
            val view =
                TextView(context).apply {
                    SpotType.apply(this, role)
                    setTextColor(Color.WHITE)
                    text = "Gypsy 看門狗 jog\nqueue 審查 gjpqy"
                }
            view.measure(free(), free())
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val layout = view.layout
            assertEquals(role.name, 2, layout.lineCount)
            assertEquals(role.name, role.lineSp, (layout.getLineBaseline(1) - layout.getLineBaseline(0)).toFloat(), 1f)
            val ink = layoutInk(view)
            assertTrue("${role.name} ink ${ink.last} must stay inside ${view.height}", ink.last < view.height)
        }
    }

    @Test
    fun appliedTextReallyDraws() {
        val view =
            TextView(context).apply {
                SpotType.apply(this, SpotType.Role.NAME)
                setTextColor(Color.WHITE)
                text = "Code Review"
            }
        view.measure(free(), free())
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        assertFalse(inkRows(view).isEmpty())
    }

    private fun free() = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)

    private fun width(
        face: Typeface,
        text: String,
    ) = Paint().apply {
        typeface = face
        textSize = 23f
    }.measureText(text)

    private fun inkRows(view: View): IntRange {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return rows(bitmap, 0)
    }

    /** The text layout drawn unclipped on a taller canvas, in the view's rows: shows what the view would cut. */
    private fun layoutInk(view: TextView): IntRange {
        val bitmap = Bitmap.createBitmap(view.width, view.height + 2 * PAD, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(0f, (PAD + view.extendedPaddingTop).toFloat())
        view.layout.draw(canvas)
        return rows(bitmap, PAD)
    }

    private fun rows(
        bitmap: Bitmap,
        shift: Int,
    ): IntRange {
        val rows =
            (0 until bitmap.height).filter { y -> (0 until bitmap.width).any { x -> bitmap.getPixel(x, y) != 0 } }
        return if (rows.isEmpty()) IntRange.EMPTY else (rows.first() - shift)..(rows.last() - shift)
    }

    private companion object {
        const val PAD = 20
    }
}
