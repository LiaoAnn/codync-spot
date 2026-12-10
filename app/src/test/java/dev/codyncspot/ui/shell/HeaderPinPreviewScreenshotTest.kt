package dev.codyncspot.ui.shell

import android.animation.ValueAnimator
import android.graphics.BitmapFactory
import dev.codyncspot.RoundShot
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #77 owner previews at the normal font: every few frames of a real drag, release and settle, both screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeaderPinPreviewScreenshotTest {
    private fun screen(): SpotScreenView {
        RuntimeEnvironment.setFontScale(1f)
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        host(presentation.screen)
        presentation.screen.applyBurnIn(0, 0)
        idle(60)
        return presentation.screen
    }

    /** Read the actual fixed-header pixels, not just its layout bounds, from every fresh canvas. */
    private fun capture(screen: SpotScreenView, name: String): IntArray {
        val file = RoundShot.capture(screen, name)
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        val pixels = IntArray(280 * 40)
        bitmap.getPixels(pixels, 0, 280, 100, 25, 280, 40)
        bitmap.recycle()
        assertTrue("$name: header must contain visible ink", pixels.count { (it and 0x00ffffff) > 0x606060 } > 100)
        return pixels
    }

    private fun frames(screen: SpotScreenView, pager: SwipePager, name: String) {
        val headerPixels = capture(screen, "headerpin-normal-$name-0")
        val touch = Touch(screen)
        touch.down(400f, 240f)
        var shot = 1
        for (i in 1..9) {
            touch.move(400f - 30f * i, 240f, afterMs = 0)
            idle(16)
            if (i % 3 == 0) {
                assertArrayEquals(
                    "header pixels at move $i",
                    headerPixels,
                    capture(screen, "headerpin-normal-$name-${shot++}"),
                )
            }
        }
        touch.up(130f, 240f, afterMs = 0)
        val settle = SwipePager::class.java.getDeclaredField("settle").let {
            it.isAccessible = true
            it.get(pager) as? ValueAnimator
        }
        if (settle != null) {
            for (step in 1..3) {
                settle.currentPlayTime = settle.duration * step / 3
                assertArrayEquals(
                    "header pixels at settle $step",
                    headerPixels,
                    capture(screen, "headerpin-normal-$name-${shot++}"),
                )
            }
            settle.end()
        }
    }

    @Test fun overviewAndBotPageFrames() {
        val screen = screen()
        frames(screen, screen.overviewPager, "overview")
        val bots = screen.selection.bots
        val same = (0 until bots.size - 1).first { bots[it].host.host.id == bots[it + 1].host.host.id }
        screen.openBot(bots[same].key)
        idle(400)
        frames(screen, screen.botPager, "botpage")
    }
}
