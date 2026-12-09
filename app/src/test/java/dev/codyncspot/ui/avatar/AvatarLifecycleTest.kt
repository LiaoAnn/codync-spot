package dev.codyncspot.ui.avatar

import android.app.Activity
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class AvatarLifecycleTest {
    @Suppress(
        "LongMethod",
    ) // One lifecycle sequence verifies callbacks are cancelled and resumed without leaking loops.
    @Test
    fun attachedViewStopsAndRestartsForVisibilityFocusScaleAndDetach() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val root = FrameLayout(activity)
        var reads = 0
        val avatar = BotAvatarView(
            activity,
            Clock {
                reads++
                400
            },
        )
        avatar.bind(SpotFixtures.mineBots.first())
        root.addView(avatar, FrameLayout.LayoutParams(100, 100))
        activity.setContentView(root)
        ReflectionHelpers.setField(
            ReflectionHelpers.getField<Any>(avatar, "mAttachInfo"),
            "mWindowVisibility",
            View.VISIBLE,
        )
        activity.window.decorView.dispatchWindowVisibilityChanged(View.VISIBLE)
        controller.windowFocusChanged(true)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 480, 480)
        avatar.setAnimating(true)
        avatar.viewTreeObserver.dispatchOnPreDraw()
        assertTrue("visible working view schedules", avatar.framePending)
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(49))
        org.junit.Assert.assertEquals(0, reads)
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(1))
        org.junit.Assert.assertEquals(1, reads)
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(49))
        org.junit.Assert.assertEquals(1, reads)
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(1))
        org.junit.Assert.assertEquals(2, reads)
        avatar.setAnimating(false)
        assertFalse(avatar.framePending)
        avatar.setAnimating(true)
        assertTrue(avatar.framePending)
        root.visibility = View.INVISIBLE
        assertFalse(avatar.framePending)
        root.visibility = View.VISIBLE
        avatar.viewTreeObserver.dispatchOnPreDraw()
        assertTrue(avatar.framePending)
        controller.windowFocusChanged(false)
        val beforeUnfocusedDraw = reads
        val bitmap = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
        repeat(30) { avatar.draw(android.graphics.Canvas(bitmap)) }
        org.junit.Assert.assertEquals(beforeUnfocusedDraw, reads)
        assertFalse(avatar.framePending)
        controller.windowFocusChanged(true)
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(1))
        assertFalse(avatar.framePending)
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(1))
        assertTrue(avatar.framePending)
        avatar.translationX = 600f
        avatar.viewTreeObserver.dispatchOnPreDraw()
        assertFalse("off viewport", avatar.framePending)
        avatar.translationX = 0f
        avatar.viewTreeObserver.dispatchOnPreDraw()
        assertTrue(avatar.framePending)
        root.removeView(avatar)
        assertFalse(avatar.framePending)
        controller.pause().stop().destroy()
    }
}
