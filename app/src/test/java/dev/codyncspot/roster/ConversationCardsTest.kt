package dev.codyncspot.roster

import dev.codyncspot.data.RosterResult
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #100: a card that waits on the user in a conversation between two bots shows on the bot that raised it. Events have
 * the shape of codync-host v2.64.3 (see skill codync-protocol). Ann and Ben talk in "talk"; "crew" is the user's group.
 */
class ConversationCardsTest {
    private val roster = RosterImpl(HostId("fixture"))
    private lateinit var last: RosterResult

    init {
        send("""{"type":"hello","rev":0,"catchUp":0}""")
        bot("ann")
        bot("ben")
        talk(waiting = 0)
        crew(waiting = 0)
    }

    private fun send(raw: String) {
        last = roster.apply(Json.parseToJsonElement(raw).jsonObject)
    }

    private fun bot(id: String, more: String = "\"position\":0") =
        send("""{"type":"bot","rev":1,"bot":{"id":"$id","name":"$id","kind":"agent",$more}}""")

    private fun talk(waiting: Int, more: String = "") = group("talk", waiting, ""","conversation":{}$more""")

    private fun crew(waiting: Int) = group("crew", waiting, "")

    private fun group(id: String, waiting: Int, more: String) {
        val dot = if (waiting > 0) "\"needsYou\"" else "null"
        send(
            """{"type":"bot","rev":1,"bot":{"id":"$id","name":"$id","kind":"group","members":["ann","ben"],
                "unread":$waiting,"waiting":$waiting,"dot":$dot$more}}""",
        )
    }

    private fun card(chat: String, kind: String, data: String, id: String = "card") =
        send("""{"type":"entry","rev":2,"entry":{"id":"$id","botId":"$chat","kind":"$kind","data":{$data}}}""")

    private fun login(status: String, bot: String = "ben", chat: String = "talk") =
        card(chat, "notice", """"text":"x","connectionRequest":{"kind":"login","status":"$status","botId":"$bot"}""")

    private fun shown(id: String): BotSummary = (last as RosterResult.Ready).bots.single { it.key.botId == id }

    private fun assertNeedsYou(id: String) =
        assertEquals(BotStatus.NEEDS_YOU to BotDot.NEEDS_YOU, shown(id).let { it.status to it.dot })

    private fun assertQuiet(id: String) =
        assertEquals(BotStatus.IDLE to null, shown(id).let { it.status to it.dot })

    @Test
    fun anApprovalShowsOnTheBotThatAskedUntilItIsAnswered() {
        card("talk", "permission", """"status":"pending","author":"ben"""")
        talk(waiting = 1)
        bot("ben", """"groupChats":[{"group":"talk","status":"needsYou","activity":"Needs approval: Run"}]""")
        assertNeedsYou("ben")
        assertQuiet("ann")
        card("talk", "permission", """"status":"allowed","author":"ben"""")
        talk(waiting = 0)
        bot("ben", """"groupChats":[{"group":"talk","status":"working","activity":""}]""")
        assertQuiet("ben")
    }

    @Test
    fun anApprovalOlderThanTheEntriesTheHostSendsStillShows() {
        talk(waiting = 1)
        bot("ben", """"groupChats":[{"group":"talk","status":"needsYou"}]""")
        assertNeedsYou("ben")
        assertQuiet("ann")
    }

    /** The bot ends its turn after asking for a login, so its `groupChats` no longer names the conversation. */
    @Test
    fun aLoginRequestShowsOnTheBotThatAskedAfterItsTurnEnded() {
        login("pending")
        talk(waiting = 1)
        bot("ben", """"groupChats":[]""")
        assertNeedsYou("ben")
        assertQuiet("ann")
        login("ready")
        assertQuiet("ben")
        talk(waiting = 0)
        assertQuiet("ben")
    }

    @Test
    fun everyOrderOfTheEventsEndsTheSame() {
        val events = listOf<() -> Unit>(
            { login("pending") },
            { talk(waiting = 1) },
            { bot("ben", """"groupChats":[]""") },
        )
        val orders = listOf(
            listOf(0, 1, 2),
            listOf(0, 2, 1),
            listOf(1, 0, 2),
            listOf(1, 2, 0),
            listOf(2, 0, 1),
            listOf(2, 1, 0),
        )
        for (order in orders) {
            login("cancelled")
            talk(waiting = 0)
            assertQuiet("ben")
            order.forEach { events[it]() }
            assertNeedsYou("ben")
        }
    }

    @Test
    fun twoCardsStayUntilBothAreAnswered() {
        val first = """"decision":true,"author":"ben","status":"""
        card("talk", "notice", first + "\"pending\"", id = "one")
        card("talk", "permission", """"status":"pending","author":"ben"""", id = "two")
        talk(waiting = 2)
        assertNeedsYou("ben")
        card("talk", "notice", first + "\"answered\"", id = "one")
        talk(waiting = 1)
        assertNeedsYou("ben")
        card("talk", "permission", """"status":"pending","author":"ben","removed":true""", id = "two")
        assertQuiet("ben")
    }

    /** The conversation's row decides: the bot's may be older. */
    @Test
    fun needsYouWithoutAWaitingCardIsNotShown() {
        bot("ben", """"groupChats":[{"group":"talk","status":"needsYou"}]""")
        assertQuiet("ben")
    }

    @Test
    fun groupChatsNamesABotOnlyForACardThatIsNotKnown() {
        login("pending", bot = "ann")
        talk(waiting = 1)
        bot("ben", """"groupChats":[{"group":"talk","status":"needsYou"}]""")
        assertNeedsYou("ann")
        assertQuiet("ben")
        talk(waiting = 2)
        assertNeedsYou("ann")
        assertNeedsYou("ben")
    }

    @Test
    fun aCardInTheUsersGroupStaysOnTheGroup() {
        card("crew", "permission", """"status":"pending","author":"ben"""")
        crew(waiting = 1)
        bot("ben", """"groupChats":[{"group":"crew","status":"needsYou"}]""")
        assertEquals(BotDot.NEEDS_YOU, shown("crew").dot)
        assertQuiet("ben")
        assertQuiet("ann")
    }

    @Test
    fun itWinsOverTheBotsOwnStateAndGivesItBack() {
        val own = """"outside":{"status":"working"},"unread":1,"waiting":0,"dot":"unread""""
        login("pending")
        talk(waiting = 1)
        bot("ben", own)
        assertNeedsYou("ben")
        login("ready")
        talk(waiting = 0)
        assertEquals(BotStatus.WORKING to BotDot.UNREAD, shown("ben").let { it.status to it.dot })
        bot("ben", """"outside":{"status":"needsYou"},"dot":"needsYou"""")
        assertNeedsYou("ben")
    }

    @Test
    fun aHiddenConversationDoesNotCountUntilItIsBack() {
        login("pending")
        talk(waiting = 1)
        assertNeedsYou("ben")
        talk(waiting = 1, more = ""","hidden":true""")
        assertQuiet("ben")
        talk(waiting = 1)
        assertNeedsYou("ben")
    }

    @Test
    fun aDeletedConversationForgetsItsCards() {
        login("pending")
        talk(waiting = 1)
        assertNeedsYou("ben")
        talk(waiting = 1, more = ""","deleted":true""")
        assertQuiet("ben")
        talk(waiting = 1)
        assertQuiet("ben")
    }

    @Test
    fun aResyncForgetsTheCards() {
        login("pending")
        talk(waiting = 1)
        assertNeedsYou("ben")
        send("""{"type":"resync"}""")
        send("""{"type":"hello","rev":0,"catchUp":0}""")
        bot("ben")
        talk(waiting = 1)
        assertQuiet("ben")
    }

    @Test
    fun malformedCardsAndGroupChatsAreIgnored() {
        talk(waiting = 1)
        send("""{"type":"entry","rev":3}""")
        send("""{"type":"entry","rev":3,"entry":{"id":"card","botId":"talk","kind":"permission","data":[]}}""")
        card("talk", "permission", """"status":"pending"""")
        for (chats in listOf("\"x\"", "{}", "null", "[1,{},{\"group\":\"talk\"},{\"status\":\"needsYou\"}]")) {
            bot("ben", """"groupChats":$chats""")
            assertQuiet("ben")
        }
    }
}
