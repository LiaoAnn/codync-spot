package dev.codyncspot.ui.hostselector

import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostSelectorState
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class SelectorMotionTest {
    @Test fun semanticRebindKeepsRowsAndSelectionCommitsBeforeClose() {
        val view = HostSelectorView(RuntimeEnvironment.getApplication())
        val state = HostSelectorState(HostFilter.All, SpotFixtures.twoHosts.hosts)
        view.render(state)
        view.setOpen(true)
        val row = view.rows[1]
        view.render(state.copy(selected = HostFilter.Single(SpotFixtures.mine.id)))
        assertSame("rebind must preserve row identity", row, view.rows[1])
        assertTrue(row.isSelected)
        var committedWhileVisible = false
        view.onSelected = { committedWhileVisible = view.visibility == android.view.View.VISIBLE }
        row.performClick()
        assertTrue("data commits before visual dismissal", committedWhileVisible)
    }

    @Test fun attachedFadeRetargetsAndHiddenSettles() {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val view = HostSelectorView(activity.get())
        view.render(HostSelectorState(HostFilter.All, SpotFixtures.twoHosts.hosts))
        val root = android.widget.FrameLayout(activity.get())
        root.setBackgroundColor(android.graphics.Color.BLACK)
        val trigger = android.widget.TextView(activity.get()).apply {
            text = "電腦"
            isFocusableInTouchMode = true
        }
        root.addView(trigger)
        root.addView(view)
        activity.get().setContentView(root)
        activity.visible()
        org.robolectric.util.ReflectionHelpers.setField(
            org.robolectric.util.ReflectionHelpers.getField<Any>(view, "mAttachInfo"),
            "mWindowVisibility",
            android.view.View.VISIBLE,
        )
        activity.get().window.decorView.dispatchWindowVisibilityChanged(android.view.View.VISIBLE)
        view.setAnimating(true)
        trigger.requestFocus()
        view.setOpen(true)
        dev.codyncspot.RoundShot.capture(root, "motion-selector-open-000")
        assertTrue("opening starts transparent", view.alpha < 1f)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(64))
        dev.codyncspot.RoundShot.capture(root, "motion-selector-open-064")
        val current = view.alpha
        view.setOpen(false)
        assertTrue("first close restores trigger", trigger.hasFocus())
        assertTrue("close keeps current opacity", view.alpha == current)
        view.setOpen(true)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(240))
        dev.codyncspot.RoundShot.capture(root, "motion-selector-open-240")
        org.junit.Assert.assertEquals(1f, view.alpha)
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, view.visibility)
        view.setOpen(false)
        assertTrue("second close restores trigger", trigger.hasFocus())
        view.setOpen(true)
        view.visibility = android.view.View.INVISIBLE
        view.setAnimating(false)
        activity.get().window.decorView.dispatchWindowVisibilityChanged(android.view.View.GONE)
        org.junit.Assert.assertEquals(android.view.View.INVISIBLE, view.visibility)
        view.setOpen(false)
        activity.get().setContentView(android.widget.FrameLayout(activity.get()))
        org.junit.Assert.assertEquals(android.view.View.GONE, view.visibility)
        org.junit.Assert.assertEquals(0f, view.alpha)
        activity.pause().stop().destroy()
    }

    @Test fun externalHideIsRespectedAndSelectionHasOneCheck() {
        val view = HostSelectorView(RuntimeEnvironment.getApplication())
        view.render(HostSelectorState(HostFilter.All, SpotFixtures.twoHosts.hosts))
        view.setOpen(true)
        view.rows[1].performClick()
        val checked = view.rows.count { it.isSelected }
        assertTrue(view.rows.none { (it.getChildAt(0) as android.widget.TextView).text.startsWith("✓ ") })
        org.junit.Assert.assertEquals(1, checked)
        view.setOpen(true)
        view.visibility = android.view.View.INVISIBLE
        view.setAnimating(false)
        org.junit.Assert.assertEquals(android.view.View.INVISIBLE, view.visibility)
        org.junit.Assert.assertEquals(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            view.rows[0].getChildAt(0).layoutParams.width,
        )
    }

    @Test fun disabledPlatformAnimationsApplyFinalSelectorStateImmediately() {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().visible()
        val view = HostSelectorView(activity.get())
        view.render(HostSelectorState(HostFilter.All, SpotFixtures.twoHosts.hosts))
        activity.get().setContentView(view)
        org.robolectric.util.ReflectionHelpers.setField(
            org.robolectric.util.ReflectionHelpers.getField<Any>(view, "mAttachInfo"),
            "mWindowVisibility",
            android.view.View.VISIBLE,
        )
        activity.get().window.decorView.dispatchWindowVisibilityChanged(android.view.View.VISIBLE)
        view.setAnimating(true)
        val scale = android.animation.ValueAnimator::class.java.getDeclaredMethod(
            "setDurationScale",
            java.lang.Float.TYPE,
        )
        try {
            scale.invoke(null, 0f)
            org.junit.Assert.assertFalse(android.animation.ValueAnimator.areAnimatorsEnabled())
            view.setOpen(true)
            org.junit.Assert.assertEquals(android.view.View.VISIBLE, view.visibility)
            org.junit.Assert.assertEquals(1f, view.alpha)
            view.setOpen(false)
            org.junit.Assert.assertEquals(android.view.View.GONE, view.visibility)
            org.junit.Assert.assertEquals(0f, view.alpha)
        } finally {
            scale.invoke(null, 1f)
            activity.pause().stop().destroy()
        }
    }
}
