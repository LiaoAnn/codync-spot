package dev.codyncspot.ui.common

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator

/** Primitive callback avoids boxing application values on every animation frame. */
internal fun interface FadeValue {
    fun apply(value: Float)
}

/** One interruptible fade, explicitly active and visible; no loop or queued replay. */
internal class ShortFade(private val view: View, private val output: FadeValue) {
    private val bounds = Rect()
    private val easing = DecelerateInterpolator()
    private var active = false
    private var scaleEnabled = true
    private var current = 1f
    private var target = 1f
    internal var animator: ValueAnimator? = null
        private set
    val running: Boolean get() = animator != null
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        if (running && !allowed()) finish()
        true
    }
    private val scaleObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshScale()
            if (!allowed()) finish()
        }
    }

    fun attach() {
        refreshScale()
        view.viewTreeObserver.addOnPreDrawListener(preDraw)
        view.context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            scaleObserver,
        )
    }

    fun detach() {
        view.viewTreeObserver.removeOnPreDrawListener(preDraw)
        view.context.contentResolver.unregisterContentObserver(scaleObserver)
        finish()
    }

    fun setActive(on: Boolean) {
        active = on
        if (!on) finish()
    }

    fun snap(value: Float) {
        target = value
        finish()
    }

    fun to(value: Float, duration: Long, animate: Boolean) {
        refreshScale()
        animator?.cancel()
        animator = null
        target = value
        if (!animate || !allowed() || current == target) {
            finish()
            return
        }
        val next = ValueAnimator.ofFloat(current, target)
        animator = next
        next.duration = duration
        next.interpolator = easing
        next.addUpdateListener {
            if (!allowed()) {
                finish()
            } else {
                current = it.animatedValue as Float
                if (it.animatedFraction == 1f) animator = null
                output.apply(current)
            }
        }
        next.start()
    }

    fun finish() {
        animator?.cancel()
        animator = null
        current = target
        output.apply(current)
    }

    private fun refreshScale() {
        scaleEnabled = Settings.Global.getFloat(
            view.context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) > 0f
    }

    private fun viewportVisible(): Boolean =
        if (view.width == 0 || view.height == 0) {
            (view.parent as? View)?.getGlobalVisibleRect(bounds) == true
        } else {
            view.getGlobalVisibleRect(bounds)
        }

    private fun allowed(): Boolean {
        val visible = view.isAttachedToWindow && view.isShown && view.windowVisibility == View.VISIBLE
        return active && visible && scaleEnabled && ValueAnimator.areAnimatorsEnabled() &&
            viewportVisible()
    }
}
