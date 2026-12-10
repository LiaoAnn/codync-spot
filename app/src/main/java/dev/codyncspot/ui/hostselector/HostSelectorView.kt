package dev.codyncspot.ui.hostselector

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.ui.common.HostSelector
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

// Hierarchy reference: leepokai/Codync v2.58.3 (Apache-2.0), desktop ComputerRosterSection.tsx and iOS
// Views/ComputerSection.swift. Adapted for a round, centered Android selector; no upstream icons or APIs.
/** Whole-row scrolling keeps partial targets outside the hit/a11y tree. Shell owns burn-in translation. */
@Suppress("TooManyFunctions") // Shared contract plus View lifecycle and accessibility entry points.
class HostSelectorView(context: Context) : ViewGroup(context), HostSelector {
    override val view: View get() = this
    override var onSelected: (HostFilter) -> Unit = {}
    override var onDismissed: () -> Unit = {}
    override var onForgetRequested: (HostId) -> Unit = {}
    internal val rows = mutableListOf<SelectorRow>()
    private val hint = label(HINT_SP).apply {
        text = context.getString(R.string.selector_hint)
        setTextColor(context.getColor(R.color.spot_text_secondary))
        isSingleLine = false
        maxLines = 2
    }
    private val panelBounds = RectF()
    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#171C24") }
    private var visibleRows = 0
    private var state: HostSelectorState? = null
    private var pendingFocus = true
    private var focusAfterLayout = false
    private var first = 0
    private var capacity = 3
    private var rowHeight = 84
    private var hintHeight = HINT_HEIGHT
    private var cx = 240f
    private var cy = 240f
    private var radius = 240f
    private var bottom = 450f
    private var downY = 0f
    private var scrolling = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var restoreFocus: View? = null
    private var opened = false
    private var motionAllowed = false
    private var fade: ValueAnimator? = null
    private val easing = DecelerateInterpolator()

    init {
        visibility = GONE
        isFocusableInTouchMode = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        setBackgroundColor(Color.parseColor("#F2080A0E"))
        setWillNotDraw(false)
        addView(hint)
    }

    private fun label(size: Float) = TextView(context).apply {
        dev.codyncspot.ui.common.SpotType.apply(this, dev.codyncspot.ui.common.SpotType.Role.HOST)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(context.getColor(R.color.spot_text))
        gravity = Gravity.CENTER
        includeFontPadding = false
        isSingleLine = true
        setHorizontallyScrolling(false) // Fit one centered line; avoid TextView's VERY_WIDE scrolling layout.
        ellipsize = android.text.TextUtils.TruncateAt.END
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun render(state: HostSelectorState) {
        val previous = rows.associateBy { it.tag as HostFilter }
        rows.forEach { it.cancelHold() }
        rows.clear()
        this.state = state
        val filters = listOf(HostFilter.All) + state.hosts.map { HostFilter.Single(it.host.id) }
        filters.forEachIndexed { index, filter ->
            val host = state.hosts.getOrNull(index - 1)
            val name = host?.host?.name ?: context.getString(R.string.selector_all)
            val unique = uniqueName(state, name, index)
            val row = previous[filter] ?: createRow(filter, host?.host?.id)
            val selected = state.selected == filter
            row.showSelected(selected)
            (row.getChildAt(0) as TextView).text = name
            bindHealth(row, host, unique)

            row.setOnClickListener {
                confirmRow(row)
                onSelected(filter)
                setOpen(false)
            }
            row.forget = {
                setOpen(false)
                host?.let { onForgetRequested(it.host.id) }
            }
            row.forgetLabel = context.getString(R.string.selector_forget, unique)
            rows += row
            if (row.parent == null) addView(row)
        }
        hint.text = if (state.hosts.any { it.link is HostLink.NeedsPairing }) {
            context.getString(R.string.selector_pairing_guide)
        } else {
            context.getString(R.string.selector_hint)
        }
        contentDescription = (
            listOf(
                context.getString(R.string.selector_computer),
                context.getString(R.string.selector_hint),
                hint.text.toString(),
            ).distinct()
            ).joinToString("，")
        previous.values.filter { it !in rows }.forEach { removeView(it) }
        rows.forEachIndexed { index, row ->
            if (indexOfChild(row) != index + 1) {
                removeView(row)
                addView(row, index + 1)
            }
        }
        pendingFocus = pendingFocus || visibility != VISIBLE
        requestLayout()
    }

    private fun bindHealth(row: SelectorRow, host: HostSnapshot?, unique: String) {
        val details = host?.let { selectorHealthDetails(context, it) }
        row.contentDescription = unique + if (details == null) "" else "，" + details.replace('\n', '，')
        if (host == null) return
        val short = selectorHealthSummary(context, host)
        (row.getChildAt(1) as TextView).apply {
            text = if (short.isEmpty()) "" else statusLine(short, selectorNeedsAttention(host))
            visibility = if (short.isEmpty()) INVISIBLE else VISIBLE
        }
    }

    private fun uniqueName(state: HostSelectorState, name: String, index: Int): String =
        if (index > 0) selectorHostLabel(context, state.hosts[index - 1], state.hosts) else name

    private fun createRow(filter: HostFilter, id: HostId?) = SelectorRow(context, id).apply {
        tag = filter
        addView(
            label(TITLE_SP).apply { setPadding(SELECT_PAD, 0, SELECT_PAD, 0) },
            rowLabel(),
        )
        // All uses the same quiet status box as computer rows, so every name has the same anchor.
        addView(
            label(BODY_SP).apply {
                maxLines = 1
                minLines = 1
                visibility = INVISIBLE
                setTextColor(context.getColor(R.color.spot_text_secondary))
            },
            rowLabel(),
        )
    }

    private fun rowLabel() = android.widget.LinearLayout.LayoutParams(
        LayoutParams.MATCH_PARENT,
        LayoutParams.WRAP_CONTENT,
    )

    private fun statusLine(text: String, problem: Boolean): CharSequence = SpannableString("• " + text).apply {
        setSpan(
            ForegroundColorSpan(Color.parseColor(if (problem) "#D9B48A" else "#9CA6B3")),
            0,
            1,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
    }

    private fun confirmRow(row: SelectorRow) {
        rows.forEach { it.showSelected(it === row) }
    }

    private fun focusIndex() {
        val current = state ?: return
        val index = current.hosts.indexOfFirst {
            it.host.id == current.focusHostId || current.focusHostId == null &&
                current.selected == HostFilter.Single(it.host.id)
        } + 1
        first = (index - capacity + 1).coerceIn(0, maxOf(0, rows.size - capacity))
    }

    override fun setOpen(open: Boolean) {
        rows.forEach { it.cancelHold() }
        if (opened == open) return
        opened = open
        importantForAccessibility = if (open) {
            IMPORTANT_FOR_ACCESSIBILITY_YES
        } else {
            IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        if (open) {
            restoreFocus = rootView.findFocus()?.takeIf { it !== this && it !in rows }
            if (visibility != VISIBLE) {
                alpha = 0f
                visibility = VISIBLE
            }
            pendingFocus = true
            requestLayout()
            requestFocus()
        } else if (!open) {
            restoreFocus?.takeIf { it.isAttachedToWindow && it.visibility == VISIBLE }?.requestFocus()
            restoreFocus = null
        }
        fadeToState()
    }

    override fun setAnimating(on: Boolean) {
        motionAllowed = on
        if (!on) finishFade(updateVisibility = visibility == VISIBLE)
    }

    private fun fadeToState() {
        fade?.cancel()
        fade = null
        val target = if (opened) 1f else 0f
        val visible = motionAllowed && isAttachedToWindow && isShown && windowVisibility == VISIBLE
        if (!visible || !ValueAnimator.areAnimatorsEnabled()) {
            alpha = target
            visibility = if (opened) VISIBLE else GONE
            return
        }
        val animator = ValueAnimator.ofFloat(alpha, target)
        fade = animator
        animator.duration = if (opened) OPEN_MILLIS else CLOSE_MILLIS
        animator.interpolator = easing
        animator.addUpdateListener {
            alpha = it.animatedValue as Float
            if (it.animatedFraction == 1f && fade === animator) {
                fade = null
                visibility = if (opened) VISIBLE else GONE
            }
        }
        animator.start()
    }

    private fun finishFade(updateVisibility: Boolean = true) {
        fade?.cancel()
        fade = null
        alpha = if (opened) 1f else 0f
        if (updateVisibility) visibility = if (opened) VISIBLE else GONE
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) finishFade(updateVisibility = false)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            finishFade(updateVisibility = false)
            if (!opened && this.visibility == VISIBLE) this.visibility = GONE
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        if (!opened) true else super.dispatchTouchEvent(event)

    override fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    ) {
        require(circleCenterXInPagePx.isFinite() && circleCenterYInPagePx.isFinite())
        require(radiusPx.isFinite() && radiusPx > 0 && contentBottomInPagePx.isFinite())
        val sameCenter = cx == circleCenterXInPagePx && cy == circleCenterYInPagePx
        if (sameCenter &&
            radius == radiusPx && bottom == contentBottomInPagePx
        ) {
            return
        }
        cx = circleCenterXInPagePx
        cy = circleCenterYInPagePx
        radius = radiusPx
        bottom = contentBottomInPagePx
        requestLayout()
    }

    private fun rowWidth(top: Int, height: Int): Int {
        val d = maxOf(abs(top - cy), abs(top + height - cy))
        val half = sqrt((radius * radius - d * d).coerceAtLeast(0f)) - abs(measuredWidth / 2f - cx) - EDGE
        return min(MAX_WIDTH - 2 * PANEL_PAD, (2 * half).toInt().coerceAtLeast(0))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        val large = resources.configuration.fontScale > LARGE_FONT_THRESHOLD
        rowHeight = if (large) LARGE_ROW_HEIGHT else ROW_HEIGHT
        hintHeight = maxOf(HINT_HEIGHT, hint.lineHeight * if (large) 2 else 1)
        val listRoom = min(bottom - PANEL_PAD, LIST_BOTTOM) - MENU_TOP - HINT_GAP - hintHeight
        capacity = min(MAX_ROWS, (listRoom / rowHeight).toInt()).coerceAtLeast(1)
        visibleRows = min(capacity, rows.size)
        if (pendingFocus) {
            focusIndex()
            pendingFocus = false
            focusAfterLayout = true
        }
        first = first.coerceIn(0, maxOf(0, rows.size - capacity))
        rows.forEachIndexed { index, row ->
            val slot = index - first
            row.visibility = if (slot in 0 until capacity) VISIBLE else GONE
            if (row.visibility == VISIBLE) {
                row.measure(exact(rowWidth(MENU_TOP + slot * rowHeight, rowHeight)), exact(rowHeight))
            }
        }
        hint.measure(
            MeasureSpec.makeMeasureSpec(
                rowWidth(MENU_TOP + visibleRows * rowHeight + HINT_GAP, hintHeight),
                MeasureSpec.AT_MOST,
            ),
            exact(hintHeight),
        )
    }

    private fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        rows.forEachIndexed { index, row ->
            if (row.visibility == VISIBLE) {
                val x = (width - row.measuredWidth) / 2
                val y = MENU_TOP + (index - first) * rowHeight
                row.layout(x, y, x + row.measuredWidth, y + rowHeight)
            }
        }
        val x = (width - hint.measuredWidth) / 2
        val y = MENU_TOP + visibleRows * rowHeight + HINT_GAP
        hint.layout(x, y, x + hint.measuredWidth, y + hint.measuredHeight)
        val panelWidth = min(MAX_WIDTH, rowWidth(MENU_TOP, 0) + 2 * PANEL_PAD)
        panelBounds.set(
            (width - panelWidth) / 2f,
            MENU_TOP - PANEL_PAD.toFloat(),
            (width + panelWidth) / 2f,
            (hint.bottom + PANEL_PAD).toFloat(),
        )
        if (focusAfterLayout) {
            val wanted = state?.focusHostId?.let { id -> state?.hosts?.indexOfFirst { it.host.id == id }?.plus(1) }
                ?: rows.indexOfFirst { it.isSelected }
            rows.getOrNull(wanted)?.takeIf { it.visibility == VISIBLE }?.let {
                it.requestFocus()
                it.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
            }
            focusAfterLayout = false
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawPanel(canvas)
    }

    internal fun drawPanel(canvas: Canvas) {
        canvas.drawRoundRect(panelBounds, PANEL_RADIUS, PANEL_RADIUS, panelPaint)
    }

    private fun scrollRows(direction: Int): Boolean {
        val next = (first + direction).coerceIn(0, maxOf(0, rows.size - capacity))
        rows.forEach { it.cancelHold() }
        if (next == first) return false
        first = next
        requestLayout()
        return true
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y
                scrolling = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.y - downY) > slop) {
                scrolling = true
                rows.forEach { it.cancelHold() }
                return true
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility") // Rows implement click; outside gesture is dismiss-only.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            if (scrolling) {
                scrollRows(if (event.y < downY) 1 else -1)
            } else {
                setOpen(false)
                onDismissed()
            }
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) {
            setOpen(false)
            onDismissed()
        }
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = rows.size > capacity
        if (first > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (first + capacity < rows.size) {
            info.addAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD,
            )
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> scrollRows(1)
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> scrollRows(-1)
        else -> super.performAccessibilityAction(action, arguments)
    }

    override fun onDetachedFromWindow() {
        setOpen(false)
        finishFade()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val OPEN_MILLIS = 180L
        const val CLOSE_MILLIS = 120L
        const val MENU_TOP = 96
        const val TITLE_SP = 24f
        const val BODY_SP = 20f
        const val EDGE = 4
        const val MAX_WIDTH = 340
        const val MAX_ROWS = 3
        const val LARGE_FONT_THRESHOLD = 1.1f
        const val LARGE_ROW_HEIGHT = 112
        const val ROW_HEIGHT = 88
        const val LIST_BOTTOM = 424f
        const val HINT_GAP = 12
        const val HINT_HEIGHT = 32
        const val HINT_SP = 18f
        const val PANEL_PAD = 12
        const val PANEL_RADIUS = 36f
        const val SELECT_PAD = 24
    }
}
