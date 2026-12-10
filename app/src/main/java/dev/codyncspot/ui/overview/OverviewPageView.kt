package dev.codyncspot.ui.overview

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.ui.avatar.dotText
import dev.codyncspot.ui.avatar.statusText
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.common.BotDotFactory
import dev.codyncspot.ui.common.SpotType
import dev.codyncspot.ui.common.StateNoticeView
import dev.codyncspot.ui.common.StatusLabelFactory
import dev.codyncspot.ui.hostselector.selectorHealthDetails
import dev.codyncspot.ui.hostselector.selectorHealthText
import dev.codyncspot.ui.hostselector.selectorHostLabel
import dev.codyncspot.ui.hostselector.selectorNeedsAttention
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Production mixed overview: up to four host-owned slots, with selected-scope header and range health.
 * The single-host bind overload remains an isolated compatibility seam for explicit callers/tests.
 * The pager puts pages side by side, draws the page dots under the content bottom, calls [setActive]
 * for the page on screen and [setRoundViewport] for burn-in shifts. The page keeps its nominal layout around its own
 * centre and only fits it to the circle it is given: it never translates itself or shifts back against the shell.
 *
 * @param statusLabelFactory kept for the agreed constructor (#20 plan); the owner chose (2026-12-09) to show no status
 *   words: state is the character, its motion and the dot, and each cell's accessibility description.
 */
@Suppress("TooManyFunctions") // The agreed public surface plus the measure/layout overrides.
@SuppressLint("ViewConstructor") // Built in code with injected factories; never inflated from XML.
class OverviewPageView(
    context: Context,
    private val avatarFactory: BotAvatarFactory,
    private val dotFactory: BotDotFactory,
    @Suppress("UNUSED_PARAMETER", "UnusedPrivateProperty") statusLabelFactory: StatusLabelFactory,
    clock: Clock,
) : ViewGroup(context) {
    /** A cell was tapped: the bot's whole key (its host and id). */
    var onBotTapped: (BotKey) -> Unit = {}

    /** The host's name was held for 3 seconds (forget this computer; #22 confirms). */
    var onHostLongPressed: (HostId) -> Unit = {}

    /** Mixed grid: each nonempty slot owns its host; health covers the entire selected range. */
    fun bind(page: OverviewGridPage, health: HostHealthSummary) {
        this.page = null
        mixedPage = page
        val scopedHosts = health.hosts.filter {
            page.scope == HostFilter.All || (page.scope as HostFilter.Single).hostId == it.host.id
        }
        val problems = scopedHosts.filter { selectorNeedsAttention(it) }
        header.cancelPress()
        header.clearAccessibilityAction()
        header.selectorMode = true
        header.setOnClickListener { onHostSelectorRequested(problems.firstOrNull()?.host?.id) }
        val title = when (val scope = page.scope) {
            HostFilter.All -> context.getString(R.string.selector_all)
            is HostFilter.Single -> health.hosts.find { it.host.id == scope.hostId }?.host?.name
                ?: context.getString(R.string.selector_computer)
        }
        // The heading may be the one on screen (#72): an unchanged name is not set again.
        if (header.name.text.toString() != title) header.name.text = title
        val selectedId = (page.scope as? HostFilter.Single)?.hostId
        header.icon.setDevice(health.hosts.find { it.host.id == selectedId }?.host?.device)
        val description = (
            listOf(header.name.text.toString()) + problems.map {
                val label = selectorHostLabel(context, it, health.hosts)
                label + "，" + selectorHealthDetails(context, it).replace('\n', '，')
            }
            ).joinToString("，")
        if (header.contentDescription?.toString() != description) header.contentDescription = description
        messageTitle.visibility = GONE
        messageBody.visibility = GONE
        val items = page.slots.filterNotNull()
        resizeCells(items.size)
        items.forEachIndexed { i, item ->
            val line = if (item.isFresh) {
                null
            } else {
                selectorHealthText(context, item.host) + "・" + texts.lastUpdate(item.host.lastSeenMillis)
            }
            bindCell(
                cells[i],
                item.bot,
                item.host,
                HostNote.Bots(line, !item.isFresh, !item.isFresh),
            )
        }
        // Connection details live in the selector. This node never occupies or receives input in mixed mode.
        notice.setAnimating(false)
        notice.show(page.scope, Unit, null)
        if (notice.parent === this) removeView(notice)
        notice.setOnClickListener(null)
        notice.isClickable = false
        if (items.isEmpty()) {
            messageTitle.show(page.scope, Unit, context.getString(R.string.selector_empty))
        }
        applyMotion()
        requestLayout()
        invalidate()
    }

    /** Compatibility seam for the shell: selected-range pagination is shown only by its bottom indicator (#74). */
    @Suppress("UNUSED_PARAMETER")
    fun setPagePosition(index: Int, count: Int) = Unit

    private var mixedPage: OverviewGridPage? = null

    /** Header focuses the first affected host, or the selected scope when healthy. Forget stays in the selector. */
    var onHostSelectorRequested: (HostId?) -> Unit = {}

    private val texts = OverviewTexts(context, clock)
    internal val cells = mutableListOf<OverviewCellView>()

    /** Header exported to the pager; its layout and binding stay owned by this page. */
    val fixedChrome: View get() = header
    internal val header = HostHeaderView(context)
    internal val headerIcon: View get() = header.icon
    internal val headerName: TextView get() = header.name
    internal val headerPage: TextView get() = header.page
    internal val notice = text(SpotType.Role.BODY, R.color.spot_text_secondary, NOTICE_LINES)
    internal val messageTitle = text(SpotType.Role.TITLE, R.color.spot_text, TITLE_LINES)
    internal val messageBody = text(SpotType.Role.BODY, R.color.spot_text_secondary, BODY_LINES)

    private var viewport = RoundViewport.DEFAULT
    private var page: OverviewPage? = null
    private var active = false
    private var plan: GridPlan? = null

    init {
        setBackgroundColor(context.getColor(R.color.spot_background))
        addView(header)
        addView(messageTitle)
        addView(messageBody)
        header.onLongPress = { page?.let { onHostLongPressed(it.host.host.id) } }
    }

    private fun text(
        role: SpotType.Role,
        color: Int,
        lines: Int,
    ) = StateNoticeView(context).apply {
        setTextColor(context.getColor(color))
        gravity = Gravity.CENTER
        maxLines = lines
        ellipsize = android.text.TextUtils.TruncateAt.END
        SpotType.apply(this, role)
        visibility = GONE
    }

    /**
     * Historical single-host layout for explicit callers/tests; never dispatched by the production shell.
     * Every bot is rebound so group members are re-read. Mixed binding never falls back to this overload.
     */
    fun bind(page: OverviewPage) {
        if (notice.parent == null) addView(notice, 1)
        // The shell's action belongs to one host: never let it run on another host's page (#18 sets it again).
        if (this.page?.host?.host?.id != page.host.host.id) header.clearAccessibilityAction()
        mixedPage = null
        header.selectorMode = false
        header.setOnClickListener(null)
        header.isClickable = false
        notice.setOnClickListener(null)
        notice.isClickable = false
        this.page = page
        header.cancelPress()
        val ref = page.host.host
        header.icon.setDevice(ref.device)
        header.name.text = ref.name
        header.page.text = context.getString(R.string.overview_page, page.pageInHost + 1, page.pagesInHost)
        header.contentDescription =
            context.getString(R.string.overview_header_description, ref.name, page.pageInHost + 1, page.pagesInHost)
        when (val note = texts.note(page.host)) {
            is HostNote.Message -> showMessage(note)
            is HostNote.Bots -> showBots(page, note)
        }
        applyMotion()
        requestLayout()
        invalidate()
    }

    private fun showMessage(note: HostNote.Message) {
        resizeCells(0)
        notice.visibility = GONE
        val host = checkNotNull(page).host
        val status = host.link to host.rosterReady
        messageTitle.show(host.host.id, status, note.title)
        messageBody.show(host.host.id, status, note.body)
    }

    private fun showBots(
        page: OverviewPage,
        note: HostNote.Bots,
    ) {
        messageTitle.visibility = GONE
        messageBody.visibility = GONE
        notice.show(page.host.host.id, page.host.link to page.host.rosterReady, note.line)
        notice.setTextColor(
            context.getColor(if (note.warning) R.color.spot_status_failed else R.color.spot_text_secondary),
        )
        val bots = page.bots.take(MAX_CELLS)
        resizeCells(bots.size)
        bots.forEachIndexed { i, bot -> bindCell(cells[i], bot, page.host, note) }
    }

    private fun bindCell(
        cell: OverviewCellView,
        bot: BotSummary,
        host: HostSnapshot,
        note: HostNote.Bots,
    ) {
        cell.avatar.bind(bot)
        if (cell.boundKey != bot.key) cell.dot.resetAnimation()
        cell.boundKey = bot.key
        cell.dot.setAnimating(active && host.link == HostLink.Connected && host.rosterReady)
        cell.dot.bind(bot.dot)
        cell.name.text = bot.name
        cell.name.setTextColor(context.getColor(if (note.stale) R.color.spot_text_secondary else R.color.spot_text))
        cell.avatarView.alpha = if (note.stale) STALE_AVATAR_ALPHA else 1f
        cell.dotView.alpha = if (note.stale) STALE_DOT_ALPHA else 1f
        val description =
            context.getString(
                R.string.overview_bot_description,
                bot.name,
                context.statusText(bot.status),
                context.dotText(bot.dot),
                host.host.name,
            )
        cell.contentDescription =
            if (note.line == null) {
                description
            } else {
                context.getString(R.string.overview_stale_description, description, note.line)
            }
        val key = bot.key
        cell.setOnClickListener { onBotTapped(key) }
    }

    private fun resizeCells(count: Int) {
        while (cells.size > count) removeView(cells.removeAt(cells.lastIndex))
        while (cells.size < count) {
            val cell = OverviewCellView(context, avatarFactory.create(context), dotFactory.create(context))
            cells += cell
            addView(cell)
        }
    }

    /** Only the page on screen animates its characters (#22 calls this); off by default. */
    fun setActive(active: Boolean) {
        this.active = active
        applyMotion()
    }

    private fun applyMotion() {
        notice.setAnimating(active && mixedPage == null)
        messageTitle.setAnimating(active)
        messageBody.setAnimating(active)
        val mixed = mixedPage
        if (mixed != null) {
            cells.forEachIndexed { i, cell ->
                val live = active && mixed.slots.filterNotNull()[i].isFresh
                cell.avatar.setAnimating(live)
                cell.dot.setAnimating(live)
            }
            return
        }
        val host = page?.host
        val live = active && host != null && host.link == HostLink.Connected && host.rosterReady
        cells.forEach {
            it.avatar.setAnimating(live)
            it.dot.setAnimating(live)
        }
    }

    /**
     * The visible circle in this page's px and the lowest y content may use (above the page dots). #22 sends the
     * burn-in shifted circle (240-dx, 240-dy, R240) and the measured top of its page dots; the page lays itself out
     * again for it on the next layout pass and never translates itself. Default: the unshifted circle, bottom 450.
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
        invalidate()
    }

    /** The host's one accessibility action (#18 passes "forget this computer"); null removes it. No visible button. */
    fun setHostAccessibilityAction(
        label: CharSequence,
        action: (() -> Unit)?,
    ) {
        if (mixedPage == null) header.setAccessibilityAction(label, action)
    }

    override fun onDetachedFromWindow() {
        header.cancelPress()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        anchorX = width / 2f
        anchorY = height / 2f
        val v = viewport
        val rowHeight = header.measureRow()
        val half = HEADER_HALF_WIDTH.coerceAtMost(v.radius)
        header.rowTop = anchorY - sqrt(v.radius * v.radius - half * half)
        header.rowCenterX = anchorX
        header.rowHalf = centredHalf(v, header.rowTop, header.rowTop + rowHeight, OverviewGeometry.EDGE)
        val headerBottom = header.rowTop + rowHeight
        // The header's and cells' own sizes may not change when only the circle does: measure them again anyway.
        header.forceLayout()
        header.measure(exactly(width), exactly(max(MIN_TOUCH, (headerBottom + HEADER_PAD).toInt())))
        noticeTop = headerBottom + HEADER_PAD
        notice.maxLines = if (mixedPage == null && cells.isNotEmpty()) 1 else NOTICE_LINES
        notice.minimumHeight = if (mixedPage != null) 0 else notice.lineHeight
        var top = noticeTop
        if (mixedPage == null && notice.visibility != GONE) {
            measureCentred(notice, top, v)
            if (mixedPage == null) top += notice.measuredHeight + HEADER_PAD
        }
        val fontGrowth = ((resources.configuration.fontScale - 1f) / LARGE_FONT_GROWTH).coerceIn(0f, 1f)
        contentTop = top + HEADER_PAD + NORMAL_HEADER_EXTRA + LARGE_FONT_HEADER_EXTRA * fontGrowth
        if (mixedPage != null) {
            contentTop = headerBottom + MIN_HEADER_GAP
        } else {
            // The existing gap is a single status line; retain it even when the notice clears.
            // Do not add a second band above the cached grid, especially at system font scale 1.3.
            if (cells.isNotEmpty()) {
                val baseline = noticeTop + HEADER_PAD + NORMAL_HEADER_EXTRA + LARGE_FONT_HEADER_EXTRA * fontGrowth
                contentTop = max(baseline, noticeTop + notice.lineHeight + HEADER_PAD)
            }
        }
        if (cells.isEmpty()) {
            plan = null
            measureMessage(v)
        } else {
            measureCells(v)
        }
    }

    private var anchorX = 0f
    private var anchorY = 0f
    private var noticeTop = 0f
    private var contentTop = 0f
    private var messageTop = 0f

    /** Half the width usable over [top]..[bottom] by a row centred on the page's nominal centre. */
    private fun centredHalf(
        v: RoundViewport,
        top: Float,
        bottom: Float,
        margin: Float,
    ): Float = max(0f, v.halfSpan(top, bottom, margin) - abs(anchorX - v.cx))

    private fun exactly(px: Int) = MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY)

    /** Measure [view] as wide as the circle allows at [top], then again with its real height. */
    private fun measureCentred(
        view: TextView,
        top: Float,
        v: RoundViewport,
    ) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        var room = (centredHalf(v, top, top + view.lineHeight, TEXT_EDGE) * 2).toInt()
        view.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST), free)
        room = (centredHalf(v, top, top + view.measuredHeight, TEXT_EDGE) * 2).toInt()
        view.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST), free)
    }

    private fun measureMessage(v: RoundViewport) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val room = (centredHalf(v, anchorY - MESSAGE_BAND, anchorY + MESSAGE_BAND, TEXT_EDGE) * 2)
            .coerceAtMost(MESSAGE_MAX)
        val spec = MeasureSpec.makeMeasureSpec(room.toInt(), MeasureSpec.AT_MOST)
        messageTitle.measure(spec, free)
        val bodyHeight =
            if (messageBody.visibility == GONE) {
                0
            } else {
                messageBody.measure(spec, free)
                messageBody.measuredHeight + MESSAGE_GAP
            }
        val block = messageTitle.measuredHeight + bodyHeight
        messageTop = (anchorY - block / 2f).coerceIn(contentTop, max(contentTop, v.contentBottom - block))
    }

    private fun measureCells(v: RoundViewport) {
        val labelHeight = cells.maxOf { it.measureLabel() }
        // Health details live in the selector, so every state uses the same compact grid.
        // Its nominal bottom is independent of indicator width/height; even numeric pagination cannot resize cells.
        val gridViewport = if (mixedPage != null) {
            v.copy(contentBottom = measuredHeight - GRID_BOTTOM_CLEARANCE)
        } else {
            v
        }
        val next = OverviewGeometry.plan(
            gridViewport,
            anchorX,
            anchorY,
            if (mixedPage != null) MAX_CELLS else cells.size,
            contentTop,
            labelHeight.toFloat(),
            minimumAvatar = if (mixedPage != null) MIXED_MIN_AVATAR else OverviewGeometry.MIN_AVATAR,
        )
        plan = next
        cells.forEachIndexed { i, cell ->
            val index = mixedPage?.slots?.withIndex()?.filter { it.value != null }?.get(i)?.index ?: i
            val slot = next.slots[index]
            if (cell.avatarPx != next.avatarPx) cell.avatar.setSizePx(next.avatarPx)
            val cellWidth = (slot.cellHalf * 2).toInt()
            cell.plannedLeft = (slot.centerX - cellWidth / 2f).toInt()
            cell.plannedTop = slot.top.toInt()
            cell.avatarPx = next.avatarPx
            cell.labelHeight = labelHeight
            cell.labelLo = ceil(slot.labelLo).toInt() - cell.plannedLeft
            cell.labelHi = floor(slot.labelHi).toInt() - cell.plannedLeft
            cell.forceLayout()
            cell.measure(exactly(cellWidth), exactly(next.cellHeight.toInt()))
        }
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        header.layout(0, 0, header.measuredWidth, header.measuredHeight)
        if (notice.parent === this && notice.visibility != GONE) place(notice, anchorX, noticeTop)
        if (messageTitle.visibility != GONE) {
            place(messageTitle, anchorX, messageTop)
            if (messageBody.visibility != GONE) {
                place(messageBody, anchorX, messageTop + messageTitle.measuredHeight + MESSAGE_GAP)
            }
        }
        if (plan == null) return
        cells.forEach {
            it.layout(
                it.plannedLeft,
                it.plannedTop,
                it.plannedLeft + it.measuredWidth,
                it.plannedTop + it.measuredHeight,
            )
        }
    }

    private fun place(
        view: View,
        centerX: Float,
        top: Float,
    ) {
        val left = (centerX - view.measuredWidth / 2f).toInt()
        view.layout(left, top.toInt(), left + view.measuredWidth, top.toInt() + view.measuredHeight)
    }

    private companion object {
        const val MAX_CELLS = 4
        const val NOTICE_LINES = 2
        const val TITLE_LINES = 2
        const val BODY_LINES = 5
        const val MIN_TOUCH = 64

        // A nominal grid bottom also applies when the page indicator hides: sparse grids keep identical slots.
        const val GRID_BOTTOM_CLEARANCE = 73f
        const val MIN_HEADER_GAP = 16f

        // Accessibility fallback for large labels; text keeps its real system size.
        const val MIXED_MIN_AVATAR = 72
        const val HEADER_PAD = 3f
        const val LARGE_FONT_GROWTH = 0.3f

        /** Header row to the first characters: 3 + 3 + 10 = 16 px (design 2c keeps the header airy, #68). */
        const val NORMAL_HEADER_EXTRA = 10f

        const val LARGE_FONT_HEADER_EXTRA = 28f
        const val HEADER_HALF_WIDTH = 120f
        const val TEXT_EDGE = 6f
        const val MESSAGE_BAND = 90f
        const val MESSAGE_MAX = 360f
        const val MESSAGE_GAP = 8
        const val STALE_AVATAR_ALPHA = 0.4f
        const val STALE_DOT_ALPHA = 0.6f
    }
}
