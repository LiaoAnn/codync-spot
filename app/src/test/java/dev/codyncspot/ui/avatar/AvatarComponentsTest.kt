package dev.codyncspot.ui.avatar

import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class AvatarComponentsTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test fun avatarFactoryBindsSizeAndFullDescriptionWithoutStartingAnimation() {
        val avatar = AvatarComponents(Clock { 400 }).avatars.create(context)
        val bot = SpotFixtures.mineBots[1]
        avatar.bind(bot)
        avatar.setSizePx(280)
        avatar.view.measure(0, 0)
        assertEquals(280, avatar.view.measuredWidth)
        assertEquals("研究員，需要你，需要你", avatar.view.contentDescription)
        assertFalse((avatar as BotAvatarView).framePending)
        avatar.setAnimating(true)
        assertFalse(avatar.framePending) // Detached is never eligible.
        avatar.setAnimating(false)
        assertFalse(avatar.framePending)
    }

    @Test fun dotUsesSingleMeaningAndClearsDescriptionWhenAbsent() {
        val dot = AvatarComponents().dots.create(context)
        for (value in BotDot.entries) {
            dot.bind(value)
            assertEquals(View.VISIBLE, dot.view.visibility)
            assertTrue(dot.view.contentDescription.isNotBlank())
        }
        dot.bind(null)
        assertEquals(View.INVISIBLE, dot.view.visibility)
        assertNull(dot.view.contentDescription)
    }

    @Test fun everyStatusHasDifferentTextAndGlyph() {
        val label = StatusLabelView(context)
        val descriptions = BotStatus.entries.map {
            label.bind(it)
            assertTrue(label.text.contains(label.contentDescription))
            label.text.toString()
        }
        assertEquals(5, descriptions.distinct().size)
        assertTrue(descriptions.any { it.contains("正在工作") })
    }

    @Test fun groupResolverOnlyUsesSameHostAndFallbackRetainsOwnAppearance() {
        val group = SpotFixtures.oddities.hosts.first().bots.first { it.isGroup }
        var requested = 0
        val view = BotAvatarView(
            context,
            memberResolver = MemberResolver {
                requested++
                SpotFixtures.mineBots.first() // Wrong host must be rejected.
            },
        )
        view.bind(group)
        assertTrue(requested > 0)
        assertEquals(0, view.resolvedMemberCount)
        assertEquals(group.shape, view.displayShape)
        val roster = SpotFixtures.oddities.hosts.first().bots.associateBy { it.key }
        val good = BotAvatarView(context, memberResolver = MemberResolver { roster[it] })
        good.bind(group)
        assertEquals(2, good.resolvedMemberCount)
    }

    @Test fun detachedRedrawNeverReadsAnimationClock() {
        var reads = 0
        val avatar = BotAvatarView(
            context,
            Clock {
                reads++
                400
            },
        )
        avatar.bind(SpotFixtures.mineBots.first())
        avatar.setAnimating(true)
        avatar.measure(
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
        )
        avatar.layout(0, 0, 100, 100)
        val bitmap = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
        repeat(10) { avatar.draw(android.graphics.Canvas(bitmap)) }
        assertEquals(0, reads)
    }

    @Test fun notificationColorsMeetThreeToOneContrast() {
        val background = context.getColor(dev.codyncspot.R.color.spot_background)
        for (id in listOf(
            dev.codyncspot.R.color.spot_dot_unread,
            dev.codyncspot.R.color.spot_dot_failed,
            dev.codyncspot.R.color.spot_dot_needs_you,
        )) {
            assertTrue(contrast(context.getColor(id), background) >= 3)
        }
    }

    private fun contrast(a: Int, b: Int): Double {
        fun luminance(color: Int): Double {
            fun channel(shift: Int): Double {
                val s = (color shr shift and 255) / 255.0
                return if (s <= .04045) s / 12.92 else Math.pow((s + .055) / 1.055, 2.4)
            }
            return .2126 * channel(16) + .7152 * channel(8) + .0722 * channel(0)
        }
        return (luminance(a) + .05) / (luminance(b) + .05)
    }
}
