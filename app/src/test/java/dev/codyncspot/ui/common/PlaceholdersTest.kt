package dev.codyncspot.ui.common

import android.view.View
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class PlaceholdersTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun View.measured(): View {
        measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        return this
    }

    @Test
    fun theAvatarSaysWhoAndTakesItsSize() {
        val bot = SpotFixtures.twoHosts.botsInOrder().first()
        val avatar = Placeholders.avatars.create(context)
        avatar.bind(bot)
        avatar.setSizePx(120)
        avatar.setAnimating(true)
        assertTrue(avatar.view.contentDescription.toString().contains(bot.name))
        assertEquals(120, avatar.view.measured().measuredWidth)
        assertEquals(120, avatar.view.measuredHeight)
    }

    @Test
    fun theDotHidesWhenThereIsNone() {
        val dot = Placeholders.dots.create(context)
        dot.bind(BotDot.NEEDS_YOU)
        assertEquals(View.VISIBLE, dot.view.visibility)
        assertNotNull(dot.view.contentDescription)
        dot.bind(null)
        assertEquals(View.GONE, dot.view.visibility)
    }

    @Test
    fun theStatusLabelShowsEveryStatusInWords() {
        val label = Placeholders.statusLabels.create(context)
        BotStatus.entries.forEach { status ->
            label.bind(status)
            assertTrue(status.name, label.view.contentDescription.isNotBlank())
        }
    }
}
