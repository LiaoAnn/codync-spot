package dev.codyncspot

import org.junit.Assert.assertEquals
import org.junit.Test

class GreetingTest {
    @Test
    fun greets() {
        assertEquals("Hello, Spot", Greeting.text())
    }
}
