package dev.codyncspot.ui.hostselector

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import dev.codyncspot.RoundShot
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSelectorState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HostSelectorViewTest {
    @After fun reset() = RuntimeEnvironment.setFontScale(1f)
    private fun selector(state: HostSelectorState = HostSelectorState(HostFilter.All, SpotFixtures.twoHosts.hosts)) =
        HostSelectorView(RuntimeEnvironment.getApplication()).apply {
            render(state)
            setOpen(true)
            layoutRound()
        }
    private fun View.layoutRound() {
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        measure(spec, spec)
        layout(0, 0, 480, 480)
    }
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun touch(view: View, action: Int, x: Float = 30f, y: Float = 30f) {
        MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, x, y, 0).let {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
    }

    @Test fun selectionClosesAndAllCannotForget() {
        val view = selector()
        assertEquals(3, view.rows.size)
        assertTrue(view.rows.all { it.height >= 64 })
        var selected: HostFilter? = null
        var forgot = false
        view.onSelected = { selected = it }
        view.onForgetRequested = { forgot = true }
        assertFalse(view.rows[0].performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        val info = view.rows[0].createAccessibilityNodeInfo()
        assertFalse(info.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK })
        touch(view.rows[0], MotionEvent.ACTION_DOWN)
        idle(3001)
        assertFalse(forgot)
        touch(view.rows[0], MotionEvent.ACTION_CANCEL)
        view.rows[1].performClick()
        assertEquals(HostFilter.Single(SpotFixtures.mine.id), selected)
        assertEquals(View.GONE, view.visibility)
    }

    @Test fun holdRequiresThreeSecondsAndConsumesClick() {
        val view = selector()
        val ids = mutableListOf<HostId>()
        var clicks = 0
        view.onForgetRequested = { ids += it }
        view.onSelected = { clicks++ }
        val row = view.rows[1]
        touch(row, MotionEvent.ACTION_DOWN)
        idle(2999)
        assertTrue(ids.isEmpty())
        idle(1)
        assertEquals(listOf(SpotFixtures.mine.id), ids)
        assertEquals(View.GONE, view.visibility)
        touch(row, MotionEvent.ACTION_UP)
        assertEquals(0, clicks)
    }

    @Test fun movementCancelRebindAndRemovalCancelHolds() {
        for (reason in 0..3) {
            val view = selector()
            var forgot = false
            var selected = false
            view.onForgetRequested = { forgot = true }
            view.onSelected = { selected = true }
            val row = view.rows[1]
            touch(row, MotionEvent.ACTION_DOWN)
            idle(1500)
            when (reason) {
                0 -> touch(row, MotionEvent.ACTION_MOVE, y = 90f)
                1 -> touch(row, MotionEvent.ACTION_CANCEL)
                2 -> view.render(HostSelectorState(HostFilter.All, emptyList()))
                3 -> view.setOpen(false)
            }
            idle(3000)
            touch(row, MotionEvent.ACTION_UP)
            assertFalse("reason $reason", forgot)
            assertFalse("reason $reason click", selected)
        }
    }

    @Test fun accessibilityForgetNamesFullHostAndStableId() {
        val view = selector()
        var id: HostId? = null
        view.onForgetRequested = { id = it }
        val row = view.rows[2]
        assertTrue(
            row.createAccessibilityNodeInfo().actionList.any {
                it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK && it.label.contains(SpotFixtures.work.name)
            },
        )
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertEquals(SpotFixtures.work.id, id)
        assertEquals(View.GONE, view.visibility)
    }

    @Test fun largeFontFocusAndScrollReachEveryWholeRow() {
        RuntimeEnvironment.setFontScale(1.3f)
        val hosts = SpotFixtures.twoHosts.hosts + SpotFixtures.twoHosts.hosts.mapIndexed { i, host ->
            host.copy(host = host.host.copy(id = HostId("extra-$i")))
        }
        val view = selector(HostSelectorState(HostFilter.Single(hosts.last().host.id), hosts))
        assertEquals(View.VISIBLE, view.rows.last().visibility)
        assertTrue(view.rows.last().hasFocus())
        assertEquals(2, view.rows.count { it.visibility == View.VISIBLE })
        while (view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null)) view.layoutRound()
        assertEquals(View.VISIBLE, view.rows.first().visibility)
        while (view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)) view.layoutRound()
        assertEquals(View.VISIBLE, view.rows.last().visibility)
        view.rows.filter { it.visibility == View.VISIBLE }.forEach { assertTrue(it.height >= 64) }
    }

    @Test fun backWithFocusedRowClosesWithoutChangingScope() {
        val view = selector()
        var dismissed = false
        var selected = false
        view.onDismissed = { dismissed = true }
        view.onSelected = { selected = true }
        view.rows[1].requestFocus()
        view.dispatchKeyEvent(
            android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK),
        )
        view.dispatchKeyEvent(
            android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK),
        )
        assertTrue(dismissed)
        assertFalse(selected)
        assertEquals(View.GONE, view.visibility)
    }

    @Test fun actualDragAndDetachCancelPendingHold() {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val view = selector()
        activity.setContentView(view)
        view.layoutRound()
        var forgot = false
        var selected = false
        view.onForgetRequested = { forgot = true }
        view.onSelected = { selected = true }
        touch(view, MotionEvent.ACTION_DOWN, 240f, 220f)
        idle(1500)
        touch(view, MotionEvent.ACTION_MOVE, 240f, 160f)
        touch(view, MotionEvent.ACTION_UP, 240f, 160f)
        idle(3000)
        assertFalse(forgot)
        assertFalse(selected)
        touch(view.rows[1], MotionEvent.ACTION_DOWN)
        idle(1500)
        activity.setContentView(android.widget.FrameLayout(activity))
        idle(3000)
        assertFalse(forgot)
        assertEquals(View.GONE, view.visibility)
        activity.finish()
    }

    @Test fun nativeLabelsHaveVisibleInk() {
        val view = selector()
        val bitmap = android.graphics.BitmapFactory.decodeFile(
            RoundShot.capture(view, "host-selector-native-labels").path,
        )
        val ink = (80..400).sumOf { x ->
            (110..180).count { y ->
                val pixel = bitmap.getPixel(x, y)
                android.graphics.Color.red(pixel) > 160 && android.graphics.Color.green(pixel) > 160
            }
        }
        assertTrue("selected name native text ink $ink", ink > 100)
    }
}
