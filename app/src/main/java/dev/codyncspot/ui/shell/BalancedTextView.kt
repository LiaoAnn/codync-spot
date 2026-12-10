package dev.codyncspot.ui.shell

import android.content.Context
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.widget.TextView

/**
 * A wrapping text whose lines are about the same length (#83), like CSS `text-wrap: balance`: after the normal
 * measure, it takes the narrowest width that still needs the same number of lines. This avoids lonely tails
 * for these screens ("准。"); the block stays centred and is never taller, so the round layout around it holds.
 * One line, ellipsized text and unbounded widths are left as they are.
 */
internal open class BalancedTextView(
    context: Context,
) : TextView(context) {
    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val layout = layout
        val bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
        if (layout == null || !bounded || layout.lineCount < 2) return
        val lines = layout.lineCount
        if ((0 until lines).any { layout.getEllipsisCount(it) > 0 }) return
        var low = 1
        var high = layout.width
        while (low < high) {
            val middle = (low + high) / 2
            if (fits(middle, lines)) high = middle else low = middle + 1
        }
        if (high < layout.width) {
            val width = high + totalPaddingLeft + totalPaddingRight
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
        }
    }

    /**
     * Whether [text] takes at most [lines] lines at [width], broken exactly as this view breaks them, with every line
     * within [width] as [Layout.getLineWidth] counts it (a trailing space included, like [RoundColumnLayout]'s check).
     */
    private fun fits(
        width: Int,
        lines: Int,
    ): Boolean {
        val layout =
            StaticLayout.Builder
                .obtain(text, 0, text.length, paint, width)
                .setBreakStrategy(breakStrategy)
                .setHyphenationFrequency(hyphenationFrequency)
                .setJustificationMode(justificationMode)
                .setIncludePad(includeFontPadding)
                .setLineSpacing(lineSpacingExtra, lineSpacingMultiplier)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .build()
        return layout.lineCount <= lines &&
            (0 until layout.lineCount).all { layout.getLineWidth(it) <= width + ROUNDING }
    }

    private companion object {
        /** The same rounding slack as [RoundColumnLayout]'s text check. */
        const val ROUNDING = 0.5f
    }
}
