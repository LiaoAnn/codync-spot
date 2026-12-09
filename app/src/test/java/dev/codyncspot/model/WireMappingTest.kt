package dev.codyncspot.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WireMappingTest {
    @Test
    fun outsideStatusWinsOverTheChatStatus() {
        assertEquals(BotStatus.WORKING, BotStatus.fromWire(outside = "working", status = "idle"))
        assertEquals(BotStatus.NEEDS_YOU, BotStatus.fromWire(outside = null, status = "needsYou"))
    }

    @Test
    fun everyStatusAndTheOldNamesMap() {
        assertEquals(BotStatus.IDLE, BotStatus.fromWire(null, "idle"))
        assertEquals(BotStatus.WORKING, BotStatus.fromWire(null, "working"))
        assertEquals(BotStatus.NEEDS_YOU, BotStatus.fromWire(null, "needsYou"))
        assertEquals(BotStatus.FAILED, BotStatus.fromWire(null, "failed"))
        // Hosts before 2.57.0.
        assertEquals(BotStatus.NEEDS_YOU, BotStatus.fromWire(null, "needsInput"))
        assertEquals(BotStatus.FAILED, BotStatus.fromWire("error", "idle"))
    }

    @Test
    fun unknownStatusIsOtherAndMissingIsIdle() {
        assertEquals(BotStatus.OTHER, BotStatus.fromWire(null, "dreaming"))
        assertEquals(BotStatus.IDLE, BotStatus.fromWire(null, null))
    }

    @Test
    fun theHostsDotWinsWhenItSendsOne() {
        assertEquals(BotDot.UNREAD, BotDot.resolve("unread", unread = 0, waiting = 3))
        assertEquals(BotDot.FAILED, BotDot.resolve("failed", unread = 0, waiting = 0))
        assertEquals(BotDot.NEEDS_YOU, BotDot.resolve("needsYou", unread = 0, waiting = 0))
        // One this app doesn't know shows none.
        assertNull(BotDot.resolve("sparkle", unread = 5, waiting = 1))
    }

    @Test
    fun anOlderHostsDotIsWorkedOutFromUnreadAndWaiting() {
        assertEquals(BotDot.NEEDS_YOU, BotDot.resolve(null, unread = 2, waiting = 1))
        assertEquals(BotDot.UNREAD, BotDot.resolve(null, unread = 2, waiting = 0))
        // Every unread message is a waiting card: still amber (upstream `NotificationDot.ofChat`).
        assertEquals(BotDot.NEEDS_YOU, BotDot.resolve(null, unread = 1, waiting = 1))
        assertNull(BotDot.resolve(null, unread = 0, waiting = 0))
    }

    @Test
    fun allShapesAndColorsReadAndUnknownOnesFallBack() {
        val shapes = listOf("blob", "pebble", "squircle", "tablet", "wedge", "hex", "cloud", "teardrop")
        assertEquals(shapes, AvatarShape.entries.map { it.wire })
        shapes.forEach { assertEquals(it, AvatarShape.fromWire(it).wire) }
        assertEquals(AvatarShape.BLOB, AvatarShape.fromWire("star"))
        assertEquals(AvatarShape.BLOB, AvatarShape.fromWire(null))

        val colors =
            listOf("black", "brown", "red", "orange", "yellow", "green", "cyan", "blue", "violet", "magenta", "gray")
        assertEquals(colors, AvatarColor.entries.map { it.wire })
        colors.forEach { assertEquals(it, AvatarColor.fromWire(it).wire) }
        assertEquals(AvatarColor.BLUE, AvatarColor.fromWire("pink"))
        assertEquals(AvatarColor.BLUE, AvatarColor.fromWire(null))
    }

    @Test
    fun knownDevicesStayAndUnknownOnesAreNull() {
        listOf("laptop", "macmini", "macstudio", "imac", "macpro", "desktop", "linux", "cloud").forEach {
            assertEquals(it, HostRef.deviceFromWire(it))
        }
        assertNull(HostRef.deviceFromWire("toaster"))
        assertNull(HostRef.deviceFromWire(null))
    }
}
