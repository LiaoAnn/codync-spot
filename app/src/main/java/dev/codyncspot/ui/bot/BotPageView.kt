package dev.codyncspot.ui.bot

import android.content.Context
import android.graphics.Rect
import android.text.TextUtils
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
import dev.codyncspot.ui.common.SpotType
import dev.codyncspot.ui.common.StateNoticeView
import dev.codyncspot.ui.common.StatusLabel
import dev.codyncspot.ui.common.StatusLabelFactory
import kotlin.math.ceil
import kotlin.math.min

/**
 * One bot, full screen (#52): a moderately sized character, its name and notification dot, with its computer
 * heading and connection notice above. The character has a firm size cap at either system font scale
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
    internal val nameView = text(SpotType.Role.BOT_NAME, R.color.spot_text, maxLines = 2)

    /** Header exported to the pager; its layout and binding stay owned by this page. */
    val fixedChrome: View get() = header
    internal val header = BotHostHeaderView(context)
    internal val hostView: TextView get() = header.name
    internal val noteView = StateNoticeView(context).apply {
        exposesAccessibility = false
        setTextColor(context.getColor(R.color.spot_text))
        gravity = Gravity.CENTER_HORIZONTAL
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        SpotType.apply(this, SpotType.Role.BODY)
        // Keep the complete two-line band even when the notice clears; a larger character must not jump on reconnect.
        minimumHeight = maxOf(
            lineHeight * maxLines,
            ceil(paint.fontMetrics.descent - paint.fontMetrics.ascent).toInt() + (maxLines - 1) * lineHeight,
        )
    }
    internal val texts = BotPageText(context, clock)
    internal var viewport = RoundViewport.DEFAULT
        private set
    internal var characterSize = 0
        private set
    private val placed = HashMap<View, Rect>()
    private var boundKey: dev.codyncspot.model.BotKey? = null
    private var active = false
    private var rosterReady = false
    private var link: HostLink = HostLink.Connecting

    init {
        setBackgroundColor(context.getColor(R.color.spot_background))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        for (child in listOf(avatar.view, dot.view, nameView, header, noteView)) {
            child.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(child)
        }
        noteView.visibility = INVISIBLE
    }

    /** Show [bot] of [host]. Always rebinds the character, so a group shows its members' latest looks. */
    fun bind(
        bot: BotSummary,
        host: HostSnapshot,
    ) {
        link = host.link
        rosterReady = host.rosterReady
        avatar.bind(bot)
        if (boundKey != bot.key) dot.resetAnimation()
        boundKey = bot.key
        dot.setAnimating(active && link == HostLink.Connected && host.rosterReady)
        dot.bind(bot.dot)
        statusLabel.bind(bot.status)
        nameView.text = bot.name
        val lines = texts.lines(host)
        header.bind(host)
        noteView.show(host.host.id, host.link to host.rosterReady, lines.note)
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

    private fun updateMotion() {
        val live = active && link == HostLink.Connected && rosterReady
        avatar.setAnimating(live)
        dot.setAnimating(live)
        noteView.setAnimating(active)
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        // The page is the whole frame (normally match_parent); unsized, it takes the circle's square.
        val frame = (2 * viewport.radius).toInt()
        setMeasuredDimension(resolveSize(frame, widthMeasureSpec), resolveSize(frame, heightMeasureSpec))
        placed.clear()
        var headingBottom = placeHeading(header, HEADER_TOP_PX)
        if (noteView.visibility != GONE) headingBottom = placeHeading(noteView, headingBottom + NOTICE_GAP_PX)
        val box = fitCharacter(headingBottom)
        if (box.size != characterSize && box.size > 0) avatar.setSizePx(box.size)
        characterSize = box.size
        val exact = MeasureSpec.makeMeasureSpec(box.size, MeasureSpec.EXACTLY)
        avatar.view.measure(exact, exact)
        val left = Math.round(measuredWidth / 2f - box.size / 2f)
        placed[avatar.view] = Rect(left, box.top, left + box.size, box.top + box.size)
    }

    /** Fit the unshifted page first, then shrink about that fixed centre for the actual burn-in viewport. */
    private fun fitCharacter(headingBottom: Float): CharacterBox {
        val nominal = viewport.copy(
            centerX = measuredWidth / 2f,
            centerY = measuredHeight / 2f,
            contentBottom = viewport.contentBottom + measuredHeight / 2f - viewport.centerY,
        )
        var size = min(CHARACTER_CAP_PX, (viewport.radius * 2).toInt())

        // The larger character may sit below the page centre to clear the fixed heading/notice band.
        fun centre(sizePx: Int) = maxOf(measuredHeight / 2f, headingBottom + CHARACTER_GAP_PX + sizePx / 2f)

        var centreY = centre(size)
        while (size > 0) {
            val top = centreY - size / 2f
            val bottom = nameBelow(centreY + size / 2f + CHARACTER_GAP_PX, nominal)
            if (size <= nominal.widthBetween(top, top + size) && bottom <= nominal.lowestRowBottom) break
            size -= 2
            centreY = centre(size)
        }
        // centreY now belongs to the nominal layout. Never recompute it from a viewport-constrained size.
        var top = centreY - size / 2f
        var bottom = nameBelow(centreY + size / 2f + CHARACTER_GAP_PX)
        while (size > 0) {
            if (size <= viewport.widthBetween(top, top + size) && bottom <= viewport.lowestRowBottom) break
            size -= 2
            top = centreY - size / 2f
            bottom = nameBelow(centreY + size / 2f + CHARACTER_GAP_PX)
        }
        return CharacterBox(size, top.toInt())
    }

    /** New top chrome stays at its nominal page position; the shifted circle only limits its width. */
    private fun placeHeading(view: View, top: Float): Float {
        val centre = measuredWidth / 2f
        var width = viewport.widthBetween(top, top)
        view.forceLayout()
        var height = measureAtMost(view, width)
        repeat(FIT_PASSES) {
            width = min(width, viewport.widthBetween(top, top + height))
            view.forceLayout()
            height = measureAtMost(view, width)
        }
        val left = Math.round(centre - view.measuredWidth / 2f)
        placed[view] = Rect(left, top.toInt(), left + view.measuredWidth, top.toInt() + height)
        return top + height
    }

    /** Measure the name at its actual system scale, then place it just below the capped character. */
    private fun nameBelow(top: Float, circle: RoundViewport = viewport): Float {
        val dotView = dot.view
        val hasDot = true
        if (hasDot) dotView.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val dotWidth = if (hasDot) dotView.measuredWidth + DOT_GAP_PX else 0
        var width = circle.widthBetween(top, top)
        var height = 0
        repeat(FIT_PASSES) {
            nameView.forceLayout()
            height = measureAtMost(nameView, (width - dotWidth).coerceAtLeast(0))
                .coerceAtLeast(if (hasDot) dotView.measuredHeight else 0)
            width = min(width, circle.widthBetween(top, top + height))
        }
        val bottom = top + height
        placeName(bottom, circle)
        return bottom
    }

    /** The name, with the dot before its first line; returns the row's top. */
    private fun placeName(bottom: Float, circle: RoundViewport): Float {
        val dotView = dot.view
        val hasDot = true
        if (hasDot) dotView.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val dotWidth = if (hasDot) dotView.measuredWidth + DOT_GAP_PX else 0
        val top = fit(bottom, circle) { width ->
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
        circle: RoundViewport,
        measure: (Int) -> Int,
    ): Float {
        var width = circle.widthBetween(bottom, bottom)
        var height = measure(width)
        repeat(FIT_PASSES) {
            val narrower = circle.widthBetween(bottom - height, bottom)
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
        placed[header]?.let { header.layout(it.left, it.top, it.right, it.bottom) }
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val rect = placed[child]
            if (child.visibility == GONE || rect == null) continue
            child.layout(rect.left, rect.top, rect.right, rect.bottom)
        }
    }

    override fun shouldDelayChildPressedState(): Boolean = false

    private fun text(
        role: SpotType.Role,
        color: Int,
        maxLines: Int,
    ): TextView =
        TextView(context).apply {
            setTextColor(context.getColor(color))
            gravity = Gravity.CENTER_HORIZONTAL
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
            SpotType.apply(this, role)
        }

    private companion object {
        /** Owner requested 1.2x of the former 200px cap (#74); fitting may shrink it for text/circle constraints. */
        const val CHARACTER_CAP_PX = 240

        /** Between the character and the name; between text rows; between the dot and the name. Not insets. */
        const val HEADER_TOP_PX = 30f

        // Design 2c's 12 px, less half of how much taller the name's box is here (37 px at 25 sp) than its 32 px line.
        const val CHARACTER_GAP_PX = 10f
        const val NOTICE_GAP_PX = 6f
        const val DOT_GAP_PX = 8

        /** Old data (host unreachable) is dimmed, still readable; the dot keeps its colour (3:1 contrast). */
        const val OLD_ALPHA = 0.5f
        const val FIT_PASSES = 3
        const val SEPARATOR = "，"
    }
}
