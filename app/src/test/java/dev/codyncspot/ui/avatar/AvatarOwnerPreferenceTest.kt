package dev.codyncspot.ui.avatar

import android.graphics.Bitmap
import android.graphics.Canvas
import dev.codyncspot.R
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AvatarOwnerPreferenceTest {
    @Test
    fun needsYouBadgeWidthAndHeightAreHalfOriginalWithRightBottomAlignment() {
        val context = RuntimeEnvironment.getApplication()
        val renderer = AvatarRenderer(context)
        renderer.bind(SpotFixtures.mineBots.first().copy(status = BotStatus.NEEDS_YOU, lead = false))
        val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(bitmap), 240f, .4, true)
        val amber = context.getColor(R.color.spot_dot_needs_you)
        var left = 240
        var right = -1
        var top = 240
        var bottom = -1
        for (y in 0..239) for (x in 0..239) {
            if (bitmap.getPixel(x, y) == amber) {
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
            }
        }
        // Fully opaque amber excludes the antialiased outer pixel; allow its raster coverage.
        assertEquals(43.2, (right - left + 1).toDouble(), 1.5)
        assertEquals(43.2, (bottom - top + 1).toDouble(), 1.5)
        assertEquals(239.0, right.toDouble(), 1.0)
        assertEquals(239.0, bottom.toDouble(), 1.0)
    }
}
