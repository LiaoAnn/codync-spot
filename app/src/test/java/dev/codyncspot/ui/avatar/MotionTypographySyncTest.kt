package dev.codyncspot.ui.avatar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.TextView
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.ui.common.SpotType
import dev.codyncspot.ui.hostselector.HostSelectorView
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class MotionTypographySyncTest {
    @After fun restore() = RuntimeEnvironment.setFontScale(1f)

    @Test fun badgeAndGroupCountUseSpotRegularFace() {
        val context = RuntimeEnvironment.getApplication()
        val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        val renderer = AvatarRenderer(context)
        renderer.bind(SpotFixtures.mineBots[1])
        renderer.draw(Canvas(bitmap), 200f, 0.0, false)
        val paint = ReflectionHelpers.getField<Paint>(renderer, "paint")
        assertSame("needsYou badge uses the shared face", SpotType.typeface(), paint.typeface)
        assertFalse(paint.isFakeBoldText)
        renderer.bind(SpotFixtures.mineBots[0], List(6) { SpotFixtures.mineBots[0] })
        renderer.draw(Canvas(bitmap), 200f, 0.0, false)
        assertSame("group overflow count uses the shared face", SpotType.typeface(), paint.typeface)
        assertFalse(paint.isFakeBoldText)
    }

    @Test fun selectorHintFitsTheRealLargeFontLine() {
        RuntimeEnvironment.setFontScale(1.3f)
        val view = HostSelectorView(RuntimeEnvironment.getApplication())
        view.render(HostSelectorState(HostFilter.All, SpotFixtures.twoHosts.hosts))
        view.setOpen(true)
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, 480, 480)
        val hint = view.getChildAt(0) as TextView
        assertTrue("hint height ${hint.height} must fit line ${hint.lineHeight}", hint.height >= hint.lineHeight)
    }
}
