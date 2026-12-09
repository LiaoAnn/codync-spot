package dev.codyncspot.ui.shell

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** A test page: records what the shell asks of it and reacts to taps and its own 3 s long press. */
internal open class RecordingPage(
    context: Context,
    private val log: MutableList<String> = mutableListOf(),
) : FrameLayout(context),
    ShellPage {
    override val view: View get() = this
    var name = "page"
    var active = false
        private set
    var clicks = 0
    var longPresses = 0
    var cancels = 0
    var downs = 0
    var viewport: RoundViewport = RoundViewport.DEFAULT
        private set

    /** The viewport the last measure and the last layout used. */
    var measuredViewport: RoundViewport? = null
        private set
    var laidOutViewport: RoundViewport? = null
        private set
    var layouts = 0
        private set
    private var pressing = false
    private var downX = 0f
    private var downY = 0f
    private val longPress = Runnable {
        pressing = false
        onHold(downX, downY)
    }

    open fun onTap(
        x: Float,
        y: Float,
    ) {
        clicks++
    }

    open fun onHold(
        x: Float,
        y: Float,
    ) {
        longPresses++
    }

    override fun setActive(active: Boolean) {
        if (this.active != active) log += "$name:${if (active) "on" else "off"}"
        this.active = active
    }

    override fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    ) {
        val next = RoundViewport(circleCenterXInPagePx, circleCenterYInPagePx, radiusPx, contentBottomInPagePx)
        if (next == viewport) return
        viewport = next
        requestLayout()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        measuredViewport = viewport
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(
        changed: Boolean,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ) {
        laidOutViewport = viewport
        layouts++
        super.onLayout(changed, left, top, right, bottom)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downs++
                downX = event.x
                downY = event.y
                pressing = true
                postDelayed(longPress, LONG_PRESS_MS)
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (pressing) onTap(event.x, event.y)
                pressing = false
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                pressing = false
                cancels++
            }
        }
        return true
    }

    companion object {
        const val LONG_PRESS_MS = 3_000L
    }
}

/** Builds and sends touch sequences with consistent event times, advancing the main looper with them. */
internal class Touch(
    private val target: View,
) {
    private var downTime = 0L
    private var time = 0L

    fun down(
        x: Float,
        y: Float,
    ) {
        downTime = SystemClock.uptimeMillis()
        time = downTime
        send(MotionEvent.ACTION_DOWN, x, y)
    }

    fun move(
        x: Float,
        y: Float,
        afterMs: Long = 16,
    ) {
        advance(afterMs)
        send(MotionEvent.ACTION_MOVE, x, y)
    }

    fun up(
        x: Float,
        y: Float,
        afterMs: Long = 16,
    ) {
        advance(afterMs)
        send(MotionEvent.ACTION_UP, x, y)
    }

    fun cancel(
        x: Float,
        y: Float,
    ) = send(MotionEvent.ACTION_CANCEL, x, y)

    fun hold(ms: Long) = advance(ms)

    /** A second finger lands at (x2, y2) while the first stays at (x, y). */
    fun secondDown(
        x: Float,
        y: Float,
        x2: Float,
        y2: Float,
    ) {
        advance(16)
        val event = twoPointers(
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            x,
            y,
            x2,
            y2,
        )
        target.dispatchTouchEvent(event)
        event.recycle()
    }

    fun secondUp(
        x: Float,
        y: Float,
        x2: Float,
        y2: Float,
    ) {
        advance(16)
        val event = twoPointers(
            MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            x,
            y,
            x2,
            y2,
        )
        target.dispatchTouchEvent(event)
        event.recycle()
    }

    /** DOWN at (x0, y) then [steps] moves to (x1, y) over [durationMs], then UP. */
    @Suppress("LongParameterList") // A gesture builder: named arguments with defaults read best here.
    fun swipe(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        durationMs: Long,
        steps: Int = 10,
        release: Boolean = true,
    ) {
        down(x0, y0)
        for (i in 1..steps) {
            val f = i.toFloat() / steps
            move(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, durationMs / steps)
        }
        if (release) up(x1, y1, 0)
    }

    private fun advance(ms: Long) {
        if (ms > 0) idle(ms)
        time = SystemClock.uptimeMillis()
    }

    private fun send(
        action: Int,
        x: Float,
        y: Float,
    ) {
        val event = MotionEvent.obtain(downTime, time, action, x, y, 0)
        target.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun twoPointers(
        action: Int,
        x: Float,
        y: Float,
        x2: Float,
        y2: Float,
    ): MotionEvent {
        val props =
            arrayOf(
                MotionEvent.PointerProperties().apply { id = 0 },
                MotionEvent.PointerProperties().apply { id = 1 },
            )
        val coords =
            arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    pressure = 1f
                    size = 1f
                },
                MotionEvent.PointerCoords().apply {
                    this.x = x2
                    this.y = y2
                    pressure = 1f
                    size = 1f
                },
            )
        return MotionEvent.obtain(downTime, time, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }
}

internal fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

internal fun idleNow() = shadowOf(Looper.getMainLooper()).idle()

/** A resumed activity showing [view] at 480x480. */
internal fun host(view: View): Activity {
    val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    activity.setContentView(view, FrameLayout.LayoutParams(480, 480))
    idle(FRAME_SETTLE_MS)
    return activity
}

/** Long enough for the Choreographer to run a frame (measure, layout, pre-draw) on the paused looper. */
internal const val FRAME_SETTLE_MS = 50L

/** All four corners of the box (screen px) lie inside the Spot's radius-240 circle. */
internal fun assertInsideCircle(
    what: String,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
) {
    for ((x, y) in listOf(left to top, right to top, left to bottom, right to bottom)) {
        val dx = x - 240.0
        val dy = y - 240.0
        org.junit.Assert.assertTrue("$what: corner ($x,$y) outside the circle", dx * dx + dy * dy <= 240.0 * 240.0)
    }
}
