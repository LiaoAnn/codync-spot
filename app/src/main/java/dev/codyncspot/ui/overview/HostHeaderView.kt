// Layout idea from leepokai/Codync v2.58.3 (Apache-2.0): apps/desktop/src/renderer/views/ComputerRosterSection.tsx
// (ComputerHeadingLabel: computer icon, name, connection state). Ported and modified for one round page.
package dev.codyncspot.ui.overview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.ui.common.HostWarningView
import dev.codyncspot.ui.common.SpotType
import kotlin.math.ceil
import kotlin.math.hypot

/**
 * The page's top: computer icon, host name (shortened with an ellipsis) and this host's page number. Holding it
 * [LONG_PRESS_MILLIS] calls [onLongPress]; the shell's accessibility action (#18) hangs here too.
 */
internal class HostHeaderView(
    context: Context,
) : ViewGroup(context) {
    var selectorMode = false
        set(value) {
            if (field == value) return
            field = value
            warning.visibility = if (value) INVISIBLE else GONE
            arrow.visibility = if (value) VISIBLE else GONE
            isClickable = value
            page.visibility = if (value) GONE else VISIBLE
            SpotType.apply(name, SpotType.Role.COMPUTER_HEADER)
        }
    internal val arrow = text(R.color.spot_text).apply {
        text = " ▾"
        typeface = Typeface.DEFAULT // A control, not text: Noto Sans CJK's ▾ is far smaller than the symbol font's.
        visibility = GONE
    }
    val warning = HostWarningView(context).apply { visibility = GONE }
    val icon = ComputerIconView(context)
    val name = text(R.color.spot_text).apply { SpotType.apply(this, SpotType.Role.COMPUTER_HEADER) }
    val page = text(R.color.spot_text_secondary)
    var onLongPress: () -> Unit = {}

    /** Where the row sits, set by the page before measuring: its top and centre, and the half width it may use. */
    var rowTop = 0f
    var rowCenterX = 0f
    var rowHalf = 0f
    private var rowHeight = 0

    private val handler = Handler(Looper.getMainLooper())
    private val fire = Runnable { onLongPress() }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var actionLabel: CharSequence? = null
    private var action: (() -> Unit)? = null

    init {
        addView(icon)
        addView(name)
        addView(warning)
        addView(page)
        addView(arrow)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityDelegate =
            object : AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfo,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    val label = actionLabel
                    if (action != null && label != null) {
                        info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.overview_host_action, label))
                    }
                }

                override fun performAccessibilityAction(
                    host: View,
                    id: Int,
                    args: Bundle?,
                ): Boolean {
                    val run = action
                    if (id == R.id.overview_host_action) {
                        run?.invoke()
                        return run != null
                    }
                    return super.performAccessibilityAction(host, id, args)
                }
            }
    }

    private fun text(color: Int) =
        TextView(context).apply {
            setTextColor(context.getColor(color))
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            SpotType.apply(this, SpotType.Role.HOST)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

    fun setAccessibilityAction(
        label: CharSequence,
        run: (() -> Unit)?,
    ) {
        actionLabel = label
        action = run
    }

    fun clearAccessibilityAction() {
        actionLabel = null
        action = null
    }

    /** Height of the row's content (icon, name, page number), measured. */
    fun measureRow(): Int {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        page.measure(free, free)
        arrow.measure(free, free)
        warning.measure(free, free)
        name.measure(free, free)
        rowHeight = maxOf(name.measuredHeight, if (selectorMode) arrow.measuredHeight else page.measuredHeight)
        icon.setSizePx(rowHeight)
        icon.measure(free, free)
        return rowHeight
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val suffixWidth = if (selectorMode) arrow.measuredWidth + HostWarningView.SLOT_PX else page.measuredWidth
        val nameRoom = (rowHalf * 2 - icon.measuredWidth - GAP - suffixWidth).toInt().coerceAtLeast(0)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        // Native ellipsis leaves the unused tail of the available width blank. Fit that width to the
        // displayed prefix plus ellipsis so the page number follows the text, while keeping the full source.
        val visible = TextUtils.ellipsize(name.text, name.paint, nameRoom.toFloat(), TextUtils.TruncateAt.END)
        val textWidth = ceil(name.paint.measureText(visible.toString())).toInt().coerceAtMost(nameRoom)
        name.measure(MeasureSpec.makeMeasureSpec(textWidth, MeasureSpec.AT_MOST), free)
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec),
        )
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        val total = icon.measuredWidth + GAP + name.measuredWidth +
            if (selectorMode) arrow.measuredWidth + HostWarningView.SLOT_PX else page.measuredWidth
        var x = (rowCenterX - total / 2f).toInt()
        val top = rowTop.toInt()
        // Keep the dropdown beside its name; the warning's fixed slot trails the compact selector label.
        for (child in listOf(icon, name, page, arrow, warning).filter { it.visibility != GONE }) {
            if (child === warning) x += HostWarningView.GAP_PX
            val y = top + (rowHeight - child.measuredHeight) / 2
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
            x += child.measuredWidth + if (child === icon) GAP else 0
        }
    }

    // Not clickable: a touch here only times a long press; the pager may take a drag away (ACTION_CANCEL).
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (selectorMode) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                cancelPress()
                handler.postDelayed(fire, LONG_PRESS_MILLIS)
            }
            MotionEvent.ACTION_MOVE -> if (hypot(event.x - downX, event.y - downY) > slop) cancelPress()
            else -> cancelPress() // up, cancel, a second finger
        }
        return true
    }

    fun cancelPress() = handler.removeCallbacks(fire)

    override fun onDetachedFromWindow() {
        cancelPress()
        super.onDetachedFromWindow()
    }

    companion object {
        const val LONG_PRESS_MILLIS = 3_000L
        const val GAP = 6
    }
}
