// Cell idea from leepokai/Codync v2.58.3 (Apache-2.0): apps/ios/Kit/Sources/CodyncUI/Bots/BotRow.swift (character,
// one-line semibold name, notification dot). Ported and modified: a round-screen cell, the character over its name
// and the dot before the name; no status words (the owner wants state shown by the character, its motion and dot).
package dev.codyncspot.ui.overview

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import dev.codyncspot.ui.common.BotAvatar
import dev.codyncspot.ui.common.BotDotIndicator
import dev.codyncspot.ui.common.SpotType

/** One bot: its character with the name row (dot, then name) below. The whole cell is one touch target. */
@SuppressLint("ViewConstructor") // Built in code with injected factories; never inflated from XML.
internal class OverviewCellView(
    context: Context,
    val avatar: BotAvatar,
    val dot: BotDotIndicator,
) : ViewGroup(context) {
    val name =
        TextView(context).apply {
            isSingleLine = true
            setHorizontallyScrolling(false)
            gravity = Gravity.CENTER
            maxLines = 1
            SpotType.apply(this, SpotType.Role.NAME)
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    val avatarView: View get() = avatar.view
    val dotView: View get() = dot.view

    /** Set by the page before measuring: character size, name row height and span (cell px), place in the page. */
    var boundKey: dev.codyncspot.model.BotKey? = null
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
        val dotHeight = dotView.measuredHeight
        return maxOf(name.measuredHeight, dotHeight)
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val exact = MeasureSpec.makeMeasureSpec(avatarPx, MeasureSpec.EXACTLY)
        avatarView.measure(exact, exact)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        dotView.measure(free, free)
        // Keep the name on the cell axis; the dot hangs left and needs room even while hidden.
        val mid = MeasureSpec.getSize(widthMeasureSpec) / 2
        val nameRoom = (2 * minOf(mid - labelLo - dotWidth(), labelHi - mid)).coerceAtLeast(0)
        name.measure(MeasureSpec.makeMeasureSpec(nameRoom, MeasureSpec.AT_MOST), free)
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    private fun dotWidth() = dotView.measuredWidth + DOT_GAP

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
        val rowTop = avatarPx + OverviewGeometry.LABEL_GAP.toInt()
        val x = mid - name.measuredWidth / 2
        val dotLeft = x - dotWidth()
        val dotTop = rowTop + (labelHeight - dotView.measuredHeight) / 2
        dotView.layout(dotLeft, dotTop, dotLeft + dotView.measuredWidth, dotTop + dotView.measuredHeight)
        val y = rowTop + (labelHeight - name.measuredHeight) / 2
        name.layout(x, y, x + name.measuredWidth, y + name.measuredHeight)
    }

    private companion object {
        const val DOT_GAP = 6
    }
}
