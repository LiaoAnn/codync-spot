package dev.codyncspot.data

/** Wall-clock time, injectable so animations and "last updated" times can be tested. */
fun interface Clock {
    fun nowMillis(): Long
}

/** The real clock. */
object SystemClock : Clock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}
