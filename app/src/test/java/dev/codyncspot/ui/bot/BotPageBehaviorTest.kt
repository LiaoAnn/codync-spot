package dev.codyncspot.ui.bot

import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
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
class BotPageBehaviorTest {
    private val context = RuntimeEnvironment.getApplication()
    private val recorders = Recorders()
    private val page = BotPageTestKit.page(context, recorders.factories)
    private val avatar get() = recorders.avatar!!
    private val mine = SpotFixtures.host(SpotFixtures.mine, SpotFixtures.mineBots)
    private val ops = SpotFixtures.mineBots[3]

    @Test
    fun bindPassesTheWholeBotAndItsOwnDot() {
        val idleFailed = ops.copy(status = BotStatus.IDLE, dot = BotDot.FAILED)
        page.bind(idleFailed, mine)
        assertEquals(listOf(idleFailed), avatar.bound)
        // The model's dot, never one worked out from the status.
        assertEquals(listOf<BotDot?>(BotDot.FAILED), recorders.dot!!.bound)
        assertEquals(listOf(BotStatus.IDLE), recorders.status!!.bound)
        page.bind(idleFailed.copy(dot = BotDot.UNREAD), mine)
        assertEquals(BotDot.UNREAD, recorders.dot!!.bound.last())
        page.bind(idleFailed.copy(status = BotStatus.NEEDS_YOU, dot = null), mine)
        assertNull(recorders.dot!!.bound.last())
    }

    @Test
    fun anEqualGroupIsBoundAgainSoItsMembersRefresh() {
        val group = SpotFixtures.oddities.hosts.single().bots[1]
        val host = SpotFixtures.oddities.hosts.single()
        page.bind(group, host)
        page.bind(group.copy(), host)
        assertEquals(2, avatar.bound.size)
    }

    @Test
    fun onlyTheActivePageOfAConnectedHostMoves() {
        page.bind(SpotFixtures.mineBots[0], mine)
        assertFalse("inactive by default", avatar.moving)
        page.setActive(true)
        assertTrue(avatar.moving)
        page.setActive(false)
        assertFalse(avatar.moving)
        page.setActive(true)
        for (link in listOf(
            HostLink.Offline,
            HostLink.Connecting,
            HostLink.NeedsPairing(PairingLoss.EXPIRED),
            HostLink.UpdateNeeded(UpdateSide.HOST),
        )) {
            page.bind(SpotFixtures.mineBots[0], mine.copy(link = link))
            assertFalse("$link stops the character", avatar.moving)
        }
        page.bind(SpotFixtures.mineBots[0], mine)
        assertTrue("connected again", avatar.moving)
    }

    @Test
    fun underTheCharacterOnlyTheNameNeverTheStatusWords() {
        page.bind(ops, mine)
        assertEquals("部署小幫手", page.nameView.text.toString())
        assertFalse("the status label is never on screen", recorders.status!!.parent != null)
        val words = (0 until page.childCount).mapNotNull { (page.getChildAt(it) as? TextView)?.text?.toString() }
        for (status in listOf("閒置", "正在工作", "需要你", "失敗", "未知狀態", "status-")) {
            assertTrue("no '$status' on screen: $words", words.none { it.contains(status) })
        }
    }

    @Test
    fun offlineDimsTheOldBotAndSaysWhenItLastHeard() {
        page.bind(ops, mine.copy(link = HostLink.Offline, lastSeenMillis = SpotFixtures.NOW - 600_000L))
        assertEquals("部署小幫手", page.nameView.text.toString())
        assertEquals("我的電腦", page.hostView.text.toString())
        assertEquals("連不上\n最後更新 12/9 10:32", page.noteView.text.toString())
        assertTrue("dimmed", avatar.alpha < 1f)
        // The dot keeps its full colour: dimmed, the coral dot would drop below 3:1 contrast.
        assertEquals(1f, recorders.dot!!.alpha)
        assertEquals(context.getColor(R.color.spot_text_disabled), page.nameView.currentTextColor)
        page.bind(ops, mine)
        assertEquals(1f, avatar.alpha)
        assertEquals("我的電腦", page.hostView.text.toString())
        assertEquals(android.view.View.INVISIBLE, page.noteView.visibility)
    }

    @Test
    fun lastHeardAlwaysHasItsDateSoItNeverGoesStaleAndIsNeverMadeUp() {
        page.bind(ops, mine.copy(link = HostLink.Offline, lastSeenMillis = SpotFixtures.NOW - 12 * 3_600_000L))
        assertEquals("連不上\n最後更新 12/8 22:42", page.noteView.text.toString())
        // A host clock ahead of the Spot's never shows an update from the future.
        page.bind(ops, mine.copy(link = HostLink.Offline, lastSeenMillis = SpotFixtures.NOW + 3_600_000L))
        assertEquals("連不上\n最後更新 12/9 10:42", page.noteView.text.toString())
        page.bind(ops, mine.copy(link = HostLink.Offline, lastSeenMillis = null))
        assertEquals("連不上\n尚無更新紀錄", page.noteView.text.toString())
    }

    @Test
    fun connectingKeepsTheOldBotUndimmed() {
        page.bind(ops, mine.copy(link = HostLink.Connecting))
        assertEquals("部署小幫手", page.nameView.text.toString())
        assertEquals("連線中…", page.noteView.text.toString())
        assertEquals(1f, avatar.alpha)
    }

    @Test
    fun pairingAndUpdateProblemsSayWhatToDo() {
        val cases = mapOf(
            HostLink.NeedsPairing(PairingLoss.REVOKED) to "已從電腦移除\n需要重新配對",
            HostLink.NeedsPairing(PairingLoss.EXPIRED) to "配對已過期\n需要重新配對",
            HostLink.NeedsPairing(PairingLoss.IDENTITY_CHANGED) to "電腦身分已變更\n需要重新配對",
            HostLink.UpdateNeeded(UpdateSide.HOST) to "電腦需要更新 Codync",
            HostLink.UpdateNeeded(UpdateSide.APP) to "這個 App 需要更新",
        )
        for ((link, words) in cases) {
            page.bind(ops, mine.copy(link = link))
            assertEquals("$link", words, page.noteView.text.toString())
            assertEquals("我的電腦", page.hostView.text.toString())
        }
    }

    @Test
    fun descriptionHasTheFullNameStatusDotHostAndConnection() {
        val long = SpotFixtures.oddities.hosts.single()
        val bot = long.bots.first()
        page.bind(bot, long.copy(link = HostLink.Offline, lastSeenMillis = SpotFixtures.NOW - 600_000L))
        val description = page.contentDescription.toString()
        assertTrue(description, description.contains(bot.name))
        assertTrue(description, description.contains("status-WORKING"))
        assertTrue(description, description.contains("needsYou"))
        assertTrue(description, description.contains(long.host.name) && description.contains("連不上"))
        assertTrue(description, description.contains("最後更新 12/9 10:32"))
        page.bind(bot, long.copy(link = HostLink.NeedsPairing(PairingLoss.EXPIRED)))
        val spoken = page.contentDescription.toString()
        assertTrue(spoken, spoken.endsWith("配對已過期，需要重新配對"))
    }
}
