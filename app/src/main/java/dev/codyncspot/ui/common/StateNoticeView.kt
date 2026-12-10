package dev.codyncspot.ui.common

import android.content.Context
import android.view.View
import android.widget.TextView

/** Latest text is committed immediately. Only a same-surface link change gets a restrained fade. */
internal class StateNoticeView(context: Context) : TextView(context) {
    private var identity: Any? = null
    private var status: Any? = null
    private var latest: CharSequence? = null
    var exposesAccessibility = true
    internal val feedback = ShortFade(this) { value ->
        alpha = value
        if (value == 0f) {
            visibility = INVISIBLE
            text = latest
        }
    }

    fun setAnimating(on: Boolean) = feedback.setActive(on)

    fun show(identity: Any, status: Any, value: CharSequence?) {
        val next = value?.takeIf { it.isNotEmpty() }
        val sameIdentity = this.identity == identity
        val duplicate = sameIdentity && this.status == status && (latest == null) == (next == null)
        val changed = sameIdentity && this.status != null && this.status != status
        this.identity = identity
        this.status = status
        latest = next
        contentDescription = latest
        if (exposesAccessibility) {
            importantForAccessibility = if (latest == null) {
                IMPORTANT_FOR_ACCESSIBILITY_NO
            } else {
                IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
        }
        if (latest != null) {
            text = latest
            visibility = VISIBLE
            if (duplicate && feedback.running) return
            if (changed && !feedback.running) feedback.snap(START_ALPHA)
            feedback.to(1f, ENTER_MILLIS, changed)
        } else {
            if (duplicate && feedback.running) return
            feedback.to(0f, EXIT_MILLIS, changed)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        feedback.attach()
    }

    override fun onDetachedFromWindow() {
        feedback.detach()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE && identity != null) feedback.finish()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE && identity != null) feedback.finish()
    }

    private companion object {
        const val START_ALPHA = 0.72f
        const val ENTER_MILLIS = 160L
        const val EXIT_MILLIS = 120L
    }
}
