package dev.codyncspot.ui.bot

import android.graphics.BitmapFactory
import android.widget.FrameLayout
import dev.codyncspot.R
import dev.codyncspot.RoundShot
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One PNG per state of the single bot page (#21), drawn with the official #16 components at a fixed pose. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BotPageScreenshotTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val mine = SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots)
    private val work = SpotFixtures.host(SpotFixtures.work, SpotFixtures.workBots)
    private val odd = SpotFixtures.oddities.hosts.single()
    private val lead = SpotFixtures.mineBots[0]

    @After
    fun normalFont() = RuntimeEnvironment.setFontScale(1f)

    private fun shot(name: String, bot: BotSummary, host: HostSnapshot, dx: Int = 0, dy: Int = 0) {
        val page = BotPageTestKit.page(context, BotPageTestKit.official())
        page.bind(bot, host)
        page.setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
        val root = FrameLayout(context).apply {
            setBackgroundColor(context.getColor(R.color.spot_background))
            addView(page, FrameLayout.LayoutParams(480, 480))
        }
        page.translationX = dx.toFloat()
        page.translationY = dy.toFloat()
        val file = RoundShot.capture(root, name)
        BotPageTestKit.assertFits(page, name)
        // The page paints its own dark background over the whole circle, the indicator's strip included.
        assertEquals(context.getColor(R.color.spot_background), BitmapFactory.decodeFile(file.path).getPixel(240, 470))
    }

    @Test
    fun idle() = shot("bot-idle", SpotFixtures.mineBots[4], mine)

    @Test
    fun working() = shot("bot-working", lead, mine)

    @Test
    fun needsYou() = shot("bot-needs-you", SpotFixtures.mineBots[1], mine)

    @Test
    fun failed() = shot("bot-failed", SpotFixtures.mineBots[3], mine)

    @Test
    fun otherStatus() = shot("bot-other-status", odd.bots[2], odd.copy(host = SpotFixtures.mine))

    @Test
    fun dotUnread() = shot("bot-dot-unread", SpotFixtures.mineBots[2], mine)

    @Test
    fun idleWithFailedDot() =
        shot("bot-dot-failed-idle", SpotFixtures.mineBots[4].copy(dot = BotDot.FAILED), mine)

    @Test
    fun host2() = shot("bot-host2", SpotFixtures.workBots[1], work)

    @Test
    fun hostOffline() =
        shot(
            "bot-host-offline",
            SpotFixtures.workBots[0],
            work.copy(link = HostLink.Offline, lastSeenMillis = SpotFixtures.NOW - 600_000L),
        )

    @Test
    fun hostConnecting() = shot("bot-host-connecting", lead, mine.copy(link = HostLink.Connecting))

    @Test
    fun hostNeedsPairing() =
        shot("bot-host-needs-pairing", lead, mine.copy(link = HostLink.NeedsPairing(PairingLoss.REVOKED)))

    @Test
    fun hostUpdateHost() =
        shot("bot-host-update-host", SpotFixtures.workBots[0], work.copy(link = HostLink.UpdateNeeded(UpdateSide.HOST)))

    @Test
    fun hostUpdateApp() =
        shot("bot-host-update-app", SpotFixtures.workBots[0], work.copy(link = HostLink.UpdateNeeded(UpdateSide.APP)))

    @Test
    fun longName() = shot("bot-long-name", odd.bots[0], odd)

    @Test
    fun group() = shot("bot-group", odd.bots[1], odd)

    @Test
    fun font13() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("bot-font-1.3", SpotFixtures.mineBots[2], mine)
    }

    @Test
    fun longNameFont13() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("bot-long-name-font-1.3", odd.bots[0], odd)
    }

    @Test
    fun problemFont13() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot(
            "bot-host-needs-pairing-font-1.3",
            odd.bots[0],
            odd.copy(link = HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED)),
        )
    }

    @Test
    fun headerEdgeCases() {
        shot("bot-header-long-host", lead, odd)
        shot("bot-host-offline-no-time", lead, mine.copy(link = HostLink.Offline, lastSeenMillis = null))
        RuntimeEnvironment.setFontScale(1.3f)
        shot("bot-header-long-host-font-1.3", lead, odd)
        shot("bot-host-offline-font-1.3", odd.bots[0], odd.copy(link = HostLink.Offline))
        shot("bot-host-update-font-1.3", odd.bots[0], odd.copy(link = HostLink.UpdateNeeded(UpdateSide.HOST)))
        val problem = odd.copy(link = HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED))
        shot("bot-header-shift-up-left-font-1.3", odd.bots[0], problem, -4, -4)
        shot("bot-header-shift-down-right-font-1.3", odd.bots[0], problem, 4, 4)
    }
}
