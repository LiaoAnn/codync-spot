// Cell idea from leepokai/Codync v2.58.3 (Apache-2.0): apps/ios/Kit/Sources/CodyncUI/Bots/BotRow.swift (character,
// one-line semibold name, notification dot). Ported and modified: a round-screen cell, the character over its name
// and the dot before the name; no status words (the owner wants state shown by the character, its motion and dot).
package dev.codyncspot.ui.overview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.ui.common.BotAvatar
import dev.codyncspot.ui.common.BotDotIndicator

/** One bot: its character with the name row (dot, then name) below. The whole cell is one touch target. */
@SuppressLint("ViewConstructor") // Built in code with injected factories; never inflated from XML.
internal class OverviewCellView(
    context: Context,
    val avatar: BotAvatar,
    val dot: BotDotIndicator,
) : ViewGroup(context) {
    val name =
        TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, context.resources.getDimension(R.dimen.spot_text_body))
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    val avatarView: View get() = avatar.view
    val dotView: View get() = dot.view

    /** Set by the page before measuring: character size, name row height and span (cell px), place in the page. */
    var avatarPx = 0
    var labelHeight = 0
    var labelLo = 0
    var labelHi = 0
    var plannedLeft = 0
    var plannedTop = 0

    init {
        avatarView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        dotView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        avatarView.isClickable = false
        dotView.isClickable = false
        addView(avatarView)
        addView(dotView)
        addView(name)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /** The name row's natural height: the taller of name and dot. */
    fun measureLabel(): Int {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        name.measure(free, free)
        dotView.measure(free, free)
        val dotHeight = if (dotView.visibility == GONE) 0 else dotView.measuredHeight
        return maxOf(name.measuredHeight, dotHeight)
    }

    private var staleBadge: TextView? = null
    var stale = false
        set(value) {
            field = value
            staleBadge?.let { removeView(it) }
            staleBadge = if (value) {
                TextView(context).apply {
                    text = "⚠"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, STALE_BADGE_SP)
                    setTextColor(context.getColor(R.color.spot_text_secondary))
                    includeFontPadding = false
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    addView(this)
                }
            } else {
                null
            }
        }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val exact = MeasureSpec.makeMeasureSpec(avatarPx, MeasureSpec.EXACTLY)
        avatarView.measure(exact, exact)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        staleBadge?.measure(free, free)
        dotView.measure(free, free)
        val nameRoom = (labelHi - labelLo - dotWidth()).coerceAtLeast(0)
        name.measure(MeasureSpec.makeMeasureSpec(nameRoom, MeasureSpec.AT_MOST), free)
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    private fun dotWidth() = if (dotView.visibility == GONE) 0 else dotView.measuredWidth + DOT_GAP

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        val mid = (r - l) / 2
        val a = avatarView.measuredWidth
        avatarView.layout(mid - a / 2, 0, mid - a / 2 + a, avatarView.measuredHeight)
        staleBadge?.let { badge ->
            val right = mid + a / 2
            badge.layout(right - badge.measuredWidth, 0, right, badge.measuredHeight)
        }
        val rowTop = avatarPx + OverviewGeometry.LABEL_GAP.toInt()
        val row = dotWidth() + name.measuredWidth
        // Under the character when there is room, else pushed into the span (toward the page's middle).
        var x = (mid - row / 2).coerceIn(labelLo, maxOf(labelLo, labelHi - row))
        if (dotView.visibility != GONE) {
            val y = rowTop + (labelHeight - dotView.measuredHeight) / 2
            dotView.layout(x, y, x + dotView.measuredWidth, y + dotView.measuredHeight)
            x += dotWidth()
        }
        val y = rowTop + (labelHeight - name.measuredHeight) / 2
        name.layout(x, y, x + name.measuredWidth, y + name.measuredHeight)
    }

    private companion object {
        const val DOT_GAP = 6
        const val STALE_BADGE_SP = 20f
    }
}
