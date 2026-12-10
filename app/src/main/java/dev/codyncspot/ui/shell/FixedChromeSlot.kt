package dev.codyncspot.ui.shell

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator

/** A changed heading crossfades in place this fast (owner: short, restrained motion only where state changes). */
internal const val CHROME_FADE_MS = 120L

/**
 * The one fixed heading a [SwipePager] shows on top of its pages (#72). The heading is a page's own view (the page
 * binds, measures and lays it out in page coordinates); here it only gets attached, pinned to the screen with
 * `translationX = scrollX` (never moved by a later layout pass), and swapped. A swap is instant, or a crossfade of
 * [CHROME_FADE_MS] where both headings stay where they are; a new swap mid-fade carries on from the current alphas.
 */
internal class FixedChromeSlot(
    private val pager: ViewGroup,
) {
    /** The heading on screen, the page that owns it and what it shows ([SwipePager.Adapter.chromeKey]). */
    var view: View? = null
        private set
    var owner: ShellPage? = null
        private set
    var key: Any? = null
        private set

    /** The previous heading while it fades out. */
    var fading: View? = null
        private set
    private var fade: ValueAnimator? = null

    /** The shown heading is its owner's own (not taken down). */
    fun showsOwn(): Boolean = view != null && view === owner?.fixedChrome

    /** [page]'s heading is on screen or fading out. */
    fun isShowing(page: ShellPage): Boolean = page.fixedChrome.let { it != null && (it === view || it === fading) }

    /** The shown heading stays; it now stands for a page whose key is [key]. */
    fun keep(key: Any?) {
        this.key = key
    }

    fun follow(scrollX: Int) {
        view?.translationX = scrollX.toFloat()
        fading?.translationX = scrollX.toFloat()
    }

    fun show(
        page: ShellPage?,
        key: Any?,
        scrollX: Int,
        crossfade: Boolean,
    ) {
        val next = page?.fixedChrome
        val old = view
        owner = page
        this.key = key
        if (next === old) return
        val running = fade
        fade = null
        running?.cancel()
        val previousFading = fading
        fading = null
        if (previousFading != null && previousFading !== next) detach(previousFading)
        if (next != null && next.parent !== pager) {
            (next.parent as? ViewGroup)?.removeView(next)
            next.alpha = 0f
            pager.addView(next)
        }
        view = next
        follow(scrollX)
        if (old == null || next == null || !crossfade) {
            old?.let { detach(it) }
            next?.alpha = 1f
            return
        }
        fading = old
        startFade(old, next)
    }

    /** Takes the heading off the screen at once (the pager is cleared or its owner page was rebound). */
    fun release() {
        finishFade()
        view?.let { detach(it) }
        view = null
        owner = null
        key = null
    }

    fun finishFade() {
        fade?.end()
    }

    private fun startFade(
        out: View,
        into: View,
    ) {
        val outFrom = out.alpha
        val inFrom = into.alpha
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = (CHROME_FADE_MS * maxOf(outFrom, 1f - inFrom)).toLong().coerceAtLeast(1L)
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener {
            val f = it.animatedValue as Float
            into.alpha = inFrom + (1f - inFrom) * f
            out.alpha = outFrom * (1f - f)
        }
        animator.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (fade !== animation) return
                    fade = null
                    fading?.let { detach(it) }
                    fading = null
                    view?.alpha = 1f
                }
            },
        )
        fade = animator
        animator.start()
    }

    private fun detach(view: View) {
        pager.removeView(view)
        view.alpha = 1f
        view.translationX = 0f
    }
}
