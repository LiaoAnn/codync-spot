package dev.codyncspot.ui.bot

import android.content.Context
import android.graphics.Rect
import android.view.View
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.avatar.BotAvatarView
import dev.codyncspot.ui.avatar.BotDotView
import dev.codyncspot.ui.avatar.MemberResolver
import dev.codyncspot.ui.common.BotAvatar
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.common.BotDotFactory
import dev.codyncspot.ui.common.BotDotIndicator
import dev.codyncspot.ui.common.StatusLabel
import dev.codyncspot.ui.common.StatusLabelFactory
import org.junit.Assert.assertTrue
import java.util.TimeZone

/** Test-only components and checks for the bot page; the shared fakes stay untouched. */
internal object BotPageTestKit {
    val clock = Clock { SpotFixtures.NOW }
    val taipei: TimeZone = TimeZone.getTimeZone("Asia/Taipei")

    /** The official #16 components, posed at a fixed time; the group resolves members from every fixture bot. */
    fun official(millis: Long = 400): Triple<BotAvatarFactory, BotDotFactory, StatusLabelFactory> {
        val all = SpotFixtures.mineBots + SpotFixtures.workBots + SpotFixtures.oddities.hosts.flatMap { it.bots }
        val components = AvatarComponents(clock, MemberResolver { key -> all.firstOrNull { it.key == key } })
        val avatars = BotAvatarFactory { ctx ->
            (components.avatars.create(ctx) as BotAvatarView).apply { snapshotMillis = millis }
        }
        return Triple(avatars, BotDotFactory { BotDotView(it, LARGE_DOT_PX) }, components.statusLabels)
    }

    fun page(context: Context, factories: Triple<BotAvatarFactory, BotDotFactory, StatusLabelFactory>) =
        BotPageView(context, factories.first, factories.second, factories.third, clock).apply {
            texts.timeZone = taipei
        }

    fun measure(view: View, size: Int = SIZE) {
        val spec = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        view.measure(spec, spec)
        view.layout(0, 0, size, size)
    }

    fun bounds(view: View): Rect = Rect(view.left, view.top, view.right, view.bottom)

    fun shown(page: BotPageView): List<View> =
        (0 until page.childCount).map { page.getChildAt(it) }.filter { it.visibility == View.VISIBLE }

    /** Every corner of [rect] lies inside the circle of [viewport]. */
    fun assertInCircle(what: String, rect: Rect, viewport: RoundViewport) {
        for ((x, y) in listOf(
            rect.left to rect.top,
            rect.right to rect.top,
            rect.left to rect.bottom,
            rect.right to rect.bottom,
        )) {
            val dx = x - viewport.centerX
            val dy = y - viewport.centerY
            assertTrue(
                "$what corner ($x,$y) outside circle $viewport (r=${Math.sqrt((dx * dx + dy * dy).toDouble())})",
                dx * dx + dy * dy <= viewport.radius * viewport.radius,
            )
        }
    }

    /** All shown parts in the circle, above the content bottom, none overlapping another. */
    fun assertFits(page: BotPageView, label: String) {
        val viewport = page.viewport
        val parts = shown(page)
        for (part in parts) {
            val rect = bounds(part)
            assertTrue("$label $part has no size", rect.width() > 0 && rect.height() > 0)
            assertInCircle("$label $part", rect, viewport)
            assertTrue(
                "$label $part ends at ${rect.bottom} below ${viewport.contentBottom}",
                rect.bottom <= viewport.contentBottom,
            )
        }
        for (i in parts.indices) {
            for (j in i + 1 until parts.size) {
                assertTrue(
                    "$label ${parts[i]} overlaps ${parts[j]}",
                    !Rect.intersects(bounds(parts[i]), bounds(parts[j])),
                )
            }
        }
    }

    const val SIZE = 480
    const val LARGE_DOT_PX = 24
}

/** Records every call; never a TextView. Its height can change like a real component's. */
internal class RecordingAvatar(context: Context) : View(context), BotAvatar {
    override val view: View get() = this
    val bound = mutableListOf<BotSummary>()
    var moving = false
    var size = 0

    override fun bind(bot: BotSummary) {
        bound += bot
        contentDescription = bot.name
    }

    override fun setAnimating(on: Boolean) {
        moving = on
    }

    override fun setSizePx(px: Int) {
        size = px
        requestLayout()
    }
}

/** A non-TextView dot whose size the test changes; it asks for layout itself, like a real component would. */
internal class RecordingDot(context: Context) : View(context), BotDotIndicator {
    override val view: View get() = this
    val bound = mutableListOf<BotDot?>()
    var widthPx = 24
    var heightPx = 24

    override fun bind(dot: BotDot?) {
        bound += dot
        visibility = if (dot == null) GONE else VISIBLE
        contentDescription = dot?.wire
    }

    fun resize(width: Int, height: Int) {
        widthPx = width
        heightPx = height
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(resolveSize(widthPx, widthMeasureSpec), resolveSize(heightPx, heightMeasureSpec))
}

/** A non-TextView status label; it is never shown on the page, only described. */
internal class RecordingStatus(context: Context) : View(context), StatusLabel {
    override val view: View get() = this
    val bound = mutableListOf<BotStatus>()

    override fun bind(status: BotStatus) {
        bound += status
        contentDescription = "status-${status.name}"
    }
}

/** One recording set per test. */
internal class Recorders {
    var avatar: RecordingAvatar? = null
    var dot: RecordingDot? = null
    var status: RecordingStatus? = null

    val factories: Triple<BotAvatarFactory, BotDotFactory, StatusLabelFactory> =
        Triple(
            BotAvatarFactory { RecordingAvatar(it).also { avatar = it } },
            BotDotFactory { RecordingDot(it).also { dot = it } },
            StatusLabelFactory { RecordingStatus(it).also { status = it } },
        )
}
