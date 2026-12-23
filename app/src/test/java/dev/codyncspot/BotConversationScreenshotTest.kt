package dev.codyncspot

import dev.codyncspot.data.Clock
import dev.codyncspot.data.RosterResult
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.roster.RosterImpl
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.shell.ShellRoute
import dev.codyncspot.ui.shell.SpotScreenView
import dev.codyncspot.ui.shell.host
import dev.codyncspot.ui.shell.idle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #98: two computers whose rosters mix bots, the user's groups and conversations between two bots, from the host's
 * events (the shape of codync-host v2.64.3) to the screens. Captures come before the assertions, so the same test run
 * on the code before #98 draws the "before" images.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BotConversationScreenshotTest {
    private val mine = roster(
        SpotFixtures.mine,
        """"id":"lead","name":"助理","kind":"agent","lead":true,"position":0""",
        """"id":"research","name":"研究員","kind":"agent","status":"needsYou","dot":"needsYou","position":1,
            "avatarShape":"pebble","avatarColor":"orange"""",
        """"id":"review","name":"審稿員","kind":"agent","position":2,"avatarShape":"squircle","avatarColor":"violet"""",
        """"id":"weekly","name":"週會小組","kind":"group","members":["lead","research","review"],"position":3""",
        """"id":"talk1","name":"助理 ⇄ 研究員","kind":"group","members":["lead","research"],"conversation":{},
            "status":"working","position":4""",
        """"id":"talk2","name":"審稿員 ⇄ Code Review","kind":"group","members":["review"],
            "conversation":{"peer":{"id":"code@work","name":"Code Review"}},"position":5""",
    )
    private val work = roster(
        SpotFixtures.work,
        """"id":"code","name":"Code Review","kind":"agent","status":"working","position":0,
            "avatarShape":"tablet","avatarColor":"cyan"""",
        """"id":"ci","name":"CI 看門狗","kind":"agent","position":1,"avatarShape":"teardrop","avatarColor":"magenta"""",
        """"id":"deploy","name":"部署小組","kind":"group","members":["code","ci"],"position":2""",
        """"id":"talk3","name":"Code Review ⇄ CI 看門狗","kind":"group","members":["code","ci"],"conversation":{},
            "status":"working","position":3""",
    )

    private fun roster(host: HostRef, vararg bots: String): List<BotSummary> {
        val roster = RosterImpl(host.id)
        roster.apply(Json.parseToJsonElement("""{"type":"hello","rev":0,"catchUp":0}""").jsonObject)
        return bots.mapIndexed { index, bot ->
            roster.apply(Json.parseToJsonElement("""{"type":"bot","rev":${index + 1},"bot":{$bot}}""").jsonObject)
        }.last().let { (it as RosterResult.Ready).bots }
    }

    private fun shown(mine: List<BotSummary> = this.mine): SpotScreenView {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        val hosts = listOf(SpotFixtures.host(SpotFixtures.mine, mine), SpotFixtures.host(SpotFixtures.work, work))
        presentation.bind(SpotState(hosts, PairingState.Idle))
        host(presentation.screen)
        presentation.screen.applyBurnIn(0, 0)
        idle(SETTLE_MS)
        return presentation.screen
    }

    @Test
    fun allComputersShowOnlyBotsAndGroupsOnEveryPage() {
        val screen = shown()
        for (page in 0 until screen.overviewPager.adapter!!.count) {
            screen.showOverviewPage(page)
            idle(SETTLE_MS)
            RoundShot.capture(screen, "conversations-all-page-${page + 1}")
        }
        assertEquals(
            listOf("research", "code", "lead", "review", "weekly", "ci", "deploy"),
            screen.selection.projection.bots.map { it.key.botId },
        )
        assertEquals("7 rows on 2 pages", 2, screen.overviewPager.adapter!!.count)
    }

    @Test
    fun oneComputerShowsOnlyItsBotsAndGroups() {
        val screen = shown()
        screen.requestSelector()
        idle(SETTLE_MS)
        (screen.selector.view as HostSelectorView).rows
            .first { it.contentDescription.toString().startsWith(SpotFixtures.mine.name) }
            .performClick()
        idle(SETTLE_MS)
        RoundShot.capture(screen, "conversations-one-computer")
        assertEquals(
            listOf("research", "lead", "review", "weekly"),
            screen.selection.projection.bots.map { it.key.botId },
        )
        assertEquals("one page", 1, screen.overviewPager.adapter!!.count)
    }

    @Test
    fun theBotPagesToSwipeThroughHoldNoConversation() {
        val screen = shown()
        screen.openBot(screen.selection.projection.bots.first().key)
        idle(ROUTE_TRANSITION_SETTLE_MS)
        val route = screen.selection.bots.map { it.key.botId }
        val second = screen.selection.bots[1].key
        screen.handleBack()
        idle(ROUTE_TRANSITION_SETTLE_MS)
        screen.openBot(second)
        idle(ROUTE_TRANSITION_SETTLE_MS)
        RoundShot.capture(screen, "conversations-second-bot-page")
        assertEquals(ShellRoute.Bot(second), screen.route)
        assertEquals(listOf("research", "code", "lead", "review", "weekly", "ci", "deploy"), route)
    }

    /** #100: 審稿員 waits for an approval in its conversation with a bot elsewhere. */
    @Test
    fun aCardInAConversationShowsOnItsBotOnBothPages() {
        val waiting = roster(
            SpotFixtures.mine,
            """"id":"lead","name":"助理","kind":"agent","lead":true,"position":0""",
            """"id":"review","name":"審稿員","kind":"agent","position":1,"avatarShape":"squircle",
                "avatarColor":"violet","groupChats":[{"group":"talk","status":"needsYou"}]""",
            """"id":"weekly","name":"週會小組","kind":"group","members":["lead","review"],"position":2""",
            """"id":"talk","name":"審稿員 ⇄ Code Review","kind":"group","members":["review"],"waiting":1,
                "dot":"needsYou","conversation":{"peer":{"id":"code@work","name":"Code Review"}},"position":3""",
        )
        val screen = shown(waiting)
        RoundShot.capture(screen, "conversation-card-overview")
        val first = screen.selection.projection.bots.first()
        assertEquals("needs you comes first", "review", first.key.botId)
        assertEquals(BotStatus.NEEDS_YOU, first.bot.status)
        screen.openBot(first.key)
        idle(ROUTE_TRANSITION_SETTLE_MS)
        RoundShot.capture(screen, "conversation-card-bot-page")
        assertEquals(ShellRoute.Bot(first.key), screen.route)
    }

    private companion object {
        const val SETTLE_MS = 1_000L
    }
}
