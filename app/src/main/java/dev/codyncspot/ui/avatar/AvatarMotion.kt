package dev.codyncspot.ui.avatar

/** One policy shared by the real scheduler and deterministic tests. */
internal class AvatarMotion {
    var active = false
    var attached = false
    var visible = false
    var foreground = false
    var scale = 1f
    var mood = AvatarMood.IDLE
    private var lastFrame = Long.MIN_VALUE
    val allowed: Boolean
        get() = active && attached && visible && foreground && scale > 0f && mood != AvatarMood.IDLE

    fun due(uptime: Long): Boolean {
        val previous = lastFrame
        if (previous != Long.MIN_VALUE && uptime - previous < FRAME_MILLIS) return false
        lastFrame = uptime
        return true
    }

    companion object {
        const val FRAME_MILLIS = 50L
    }
}
