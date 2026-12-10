package dev.codyncspot.ui.common

import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.PairingState
import dev.codyncspot.ui.bot.BotHostHeaderView
import dev.codyncspot.ui.shell.FullScreenStateView
import dev.codyncspot.ui.shell.ShellScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #68: every screen's text uses [SpotType]'s one Regular face at the 2c sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TypographyAdoptionTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun assertSpot(
        label: String,
        view: TextView,
        sp: Float,
        lineSp: Float? = null,
    ) {
        assertSame("$label face", SpotType.typeface(), view.typeface)
        assertEquals("$label weight", SpotType.WEIGHT, view.typeface.weight)
        assertFalse("$label bold", view.paint.isFakeBoldText || view.typeface.isBold)
        assertEquals("$label size", sp, view.textSize, 0.01f)
        if (lineSp != null) assertEquals("$label line", lineSp.toInt(), view.lineHeight)
    }

    @Test
    fun secondaryTextIsThe2cGrey() {
        assertEquals(0xFFBBBBBB.toInt(), context.getColor(R.color.spot_text_secondary))
    }

    @Test
    fun fullScreensUseTheRegularFaceAt2cSizes() {
        val code = SpotFixtures.pairingStates.filterIsInstance<PairingState.AwaitingApproval>().first()
        val screen =
            FullScreenStateView(context, Clock { SpotFixtures.NOW }).apply { show(ShellScreen.Pairing(code)) }
        assertSpot("title", screen.title, 28f, 34f)
        assertSpot("message", screen.message, 23f, 30f)
        assertSpot("code", screen.code, SpotType.Role.CODE.sp)
        // The face's digits are one width already (no tnum feature needed), so the 3 + 3 groups line up.
        val widths = "0123456789".map { screen.code.paint.measureText(it.toString()) }.toSet()
        assertEquals("digit widths $widths", 1, widths.size)
        assertEquals(null, screen.code.fontFeatureSettings)
        assertSpot("primary", screen.primary, 23f)
        assertSpot("secondary", screen.secondary, 23f)
        assertEquals(context.getColor(R.color.spot_text_secondary), screen.message.currentTextColor)
    }

    @Test
    fun checkCodeBoxHugsItsDigits() {
        val code = SpotFixtures.pairingStates.filterIsInstance<PairingState.AwaitingApproval>().first()
        val screen =
            FullScreenStateView(context, Clock { SpotFixtures.NOW }).apply { show(ShellScreen.Pairing(code)) }
        val spec = android.view.View.MeasureSpec.makeMeasureSpec(480, android.view.View.MeasureSpec.EXACTLY)
        screen.setCircle(240f, 240f, 240f)
        screen.measure(spec, spec)
        screen.layout(0, 0, 480, 480)
        // One em (80 px) instead of the face's 116 px box; the digits (about 0.73 em) stay whole inside it.
        assertEquals(SpotType.Role.CODE.lineSp.toInt(), screen.code.height)
        assertEquals("482 913", screen.code.text.toString())
    }

    @Test
    fun singleBotHostHeaderUsesTheRegularFace() {
        val host = SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots)
        val header = BotHostHeaderView(context).apply { bind(host) }
        assertSpot("host", header.name, 18f)
    }
}
