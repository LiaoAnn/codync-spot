package dev.codyncspot.ui.bot

import android.content.Context
import android.graphics.Rect
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.ui.common.BotAvatar
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.common.BotDotFactory
import dev.codyncspot.ui.common.BotDotIndicator
import dev.codyncspot.ui.common.StatusLabel
import dev.codyncspot.ui.common.StatusLabelFactory

/**
 * One bot, full screen (#21): its character as big as the circle allows, then its name (with its notification
 * dot), then its host and what is wrong with the host's connection. Character and text fill the radius-240 circle
 * together; every row is as wide as the circle at its height ([RoundViewport]). The status shows through the
 * character's own look, motion and badge and the dot, never as words on screen (owner, 2026-12-09); the words are
 * in [getContentDescription].
 *
 * #22 calls [setActive] for the page on screen and [setRoundViewport] with the shifted circle and its indicator's
 * edge; #18 calls [bind]. The status label from [statusLabelFactory] is never shown: its description gives the
 * status words for accessibility.
 */
@Suppress("TooManyFunctions") // View measure/layout overrides plus the page's public calls.
class BotPageView(
    context: Context,
    avatarFactory: BotAvatarFactory,
    dotFactory: BotDotFactory,
    statusLabelFactory: StatusLabelFactory,
    clock: Clock,
) : ViewGroup(context) {
    internal val avatar: BotAvatar = avatarFactory.create(context)
    internal val dot: BotDotIndicator = dotFactory.create(context)
    internal val statusLabel: StatusLabel = statusLabelFactory.create(context)
    internal val nameView = text(NAME_SP, R.color.spot_text, maxLines = 2)
    internal val hostView = text(BODY_SP, R.color.spot_text_secondary, maxLines = 1)
    internal val noteView = text(BODY_SP, R.color.spot_text, maxLines = 2)
    internal val texts = BotPageText(context, clock)
    internal var viewport = RoundViewport.DEFAULT
        private set
    internal var characterSize = 0
        private set
    private val placed = HashMap<View, Rect>()
    private var active = false
    private var link: HostLink = HostLink.Connecting

    init {
        setBackgroundColor(context.getColor(R.color.spot_background))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        for (child in listOf(avatar.view, dot.view, nameView, hostView, noteView)) {
            child.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(child)
        }
        noteView.visibility = GONE
    }

    /** Show [bot] of [host]. Always rebinds the character, so a group shows its members' latest looks. */
    fun bind(
        bot: BotSummary,
        host: HostSnapshot,
    ) {
        link = host.link
        avatar.bind(bot)
        dot.bind(bot.dot)
        statusLabel.bind(bot.status)
        nameView.text = bot.name
        val lines = texts.lines(host)
        hostView.text = lines.host
        noteView.text = lines.note
        noteView.visibility = if (lines.note == null) GONE else VISIBLE
        noteView.setTextColor(
            context.getColor(if (link == HostLink.Offline) R.color.spot_text_secondary else R.color.spot_text),
        )
        val old = link == HostLink.Offline
        avatar.view.alpha = if (old) OLD_ALPHA else 1f
        nameView.setTextColor(context.getColor(if (old) R.color.spot_text_disabled else R.color.spot_text))
        contentDescription =
            listOfNotNull(
                bot.name,
                statusLabel.view.contentDescription?.toString(),
                dot.view.contentDescription?.toString(),
                lines.host,
                lines.note?.replace('\n', '，'),
            ).filter { it.isNotEmpty() }.joinToString(SEPARATOR)
        updateMotion()
        requestLayout()
    }

    /** The character moves only on the page on screen ([active]) while its host is connected; off by default. */
    fun setActive(active: Boolean) {
        this.active = active
        updateMotion()
    }

    /**
     * The visible circle (centre, radius) and the bottom of this page's content, in this page's px. #22 passes the
     * circle shifted for burn-in and the measured top of its page indicator; the page lays itself out again to fit.
     */
    fun setRoundViewport(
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

    private fun updateMotion() = avatar.setAnimating(active && link == HostLink.Connected)

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        // The page is the whole frame (normally match_parent); unsized, it takes the circle's square.
        val frame = (2 * viewport.radius).toInt()
        setMeasuredDimension(resolveSize(frame, widthMeasureSpec), resolveSize(frame, heightMeasureSpec))
        placed.clear()
        var bottom = viewport.lowestRowBottom
        for (row in listOf(noteView, hostView)) {
            if (row.visibility != GONE) bottom = placeText(row, bottom) - ROW_GAP_PX
        }
        val textTop = placeName(bottom)
        val box = viewport.character(textTop - CHARACTER_GAP_PX)
        if (box.size != characterSize && box.size > 0) avatar.setSizePx(box.size)
        characterSize = box.size
        val exact = MeasureSpec.makeMeasureSpec(box.size, MeasureSpec.EXACTLY)
        avatar.view.measure(exact, exact)
        val left = Math.round(measuredWidth / 2f - box.size / 2f)
        placed[avatar.view] = Rect(left, box.top, left + box.size, box.top + box.size)
    }

    /** Measures [view] as wide as the circle allows from its top to [bottom]; returns its top. */
    private fun placeText(
        view: View,
        bottom: Float,
    ): Float {
        val top = fit(bottom) { width -> measureAtMost(view, width) }
        val left = Math.round(measuredWidth / 2f - view.measuredWidth / 2f)
        placed[view] = Rect(left, top.toInt(), left + view.measuredWidth, bottom.toInt())
        return top
    }

    /** The name, with the dot before its first line; returns the row's top. */
    private fun placeName(bottom: Float): Float {
        val dotView = dot.view
        val hasDot = dotView.visibility != GONE
        if (hasDot) dotView.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val dotWidth = if (hasDot) dotView.measuredWidth + DOT_GAP_PX else 0
        val top = fit(bottom) { width ->
            measureAtMost(nameView, (width - dotWidth).coerceAtLeast(0))
            nameView.measuredHeight.coerceAtLeast(if (hasDot) dotView.measuredHeight else 0)
        }
        val rowHeight = (bottom - top).toInt()
        val rowLeft = Math.round(measuredWidth / 2f - (dotWidth + nameView.measuredWidth) / 2f)
        val nameTop = top.toInt() + (rowHeight - nameView.measuredHeight) / 2
        placed[nameView] = Rect(
            rowLeft + dotWidth, nameTop, rowLeft + dotWidth + nameView.measuredWidth,
            nameTop + nameView.measuredHeight,
        )
        if (hasDot) {
            val firstLine = nameView.layout?.let { it.getLineBottom(0) + nameView.paddingTop } ?: rowHeight
            val dotTop = if (dotView.measuredHeight >= firstLine) {
                top.toInt() + (rowHeight - dotView.measuredHeight) / 2
            } else {
                nameTop + (firstLine - dotView.measuredHeight) / 2
            }
            placed[dotView] = Rect(rowLeft, dotTop, rowLeft + dotView.measuredWidth, dotTop + dotView.measuredHeight)
        }
        return top
    }

    /**
     * Measures a row that ends at [bottom] at the circle's width there, then again at the narrower width of its top
     * when it reaches higher than its bottom is from the centre. Returns the row's top.
     */
    private inline fun fit(
        bottom: Float,
        measure: (Int) -> Int,
    ): Float {
        var width = viewport.widthBetween(bottom, bottom)
        var height = measure(width)
        repeat(FIT_PASSES) {
            val narrower = viewport.widthBetween(bottom - height, bottom)
            if (narrower >= width) return bottom - height
            width = narrower
            height = measure(width)
        }
        return bottom - height
    }

    private fun measureAtMost(
        view: View,
        width: Int,
    ): Int {
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        return view.measuredHeight
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val rect = placed[child]
            if (child.visibility == GONE || rect == null) continue
            child.layout(rect.left, rect.top, rect.right, rect.bottom)
        }
    }

    override fun shouldDelayChildPressedState(): Boolean = false

    private fun text(
        sp: Float,
        color: Int,
        maxLines: Int,
    ): TextView =
        TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(context.getColor(color))
            gravity = Gravity.CENTER_HORIZONTAL
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }

    private companion object {
        /** Titles ≥ 28 sp, body ≥ 20 sp (skill round-screen-ui). */
        const val NAME_SP = 28f
        const val BODY_SP = 20f

        /** Between the character and the name; between text rows; between the dot and the name. Not insets. */
        const val CHARACTER_GAP_PX = 8f
        const val ROW_GAP_PX = 2f
        const val DOT_GAP_PX = 8

        /** Old data (host unreachable) is dimmed, still readable; the dot keeps its colour (3:1 contrast). */
        const val OLD_ALPHA = 0.5f
        const val FIT_PASSES = 3
        const val SEPARATOR = "，"
    }
}
