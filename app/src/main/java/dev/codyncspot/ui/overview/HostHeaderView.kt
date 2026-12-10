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
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import dev.codyncspot.R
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
            field = value
            arrow.visibility = if (value) VISIBLE else GONE
            isClickable = value
            if (value) {
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, SELECTOR_TITLE_SP)
            } else {
                SpotType.apply(name, SpotType.Role.HOST)
            }
        }
    internal val arrow = text(R.color.spot_text).apply {
        text = " ▾"
        typeface = Typeface.DEFAULT // A control, not text: Noto Sans CJK's ▾ is far smaller than the symbol font's.
        visibility = GONE
    }
    val icon = ComputerIconView(context)
    val name = text(R.color.spot_text)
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
        val slot = pageSlotWidth()
        if (slot > page.measuredWidth) page.measure(MeasureSpec.makeMeasureSpec(slot, MeasureSpec.EXACTLY), free)
        arrow.measure(free, free)
        name.measure(free, free)
        rowHeight = maxOf(name.measuredHeight, page.measuredHeight)
        icon.setSizePx(rowHeight)
        icon.measure(free, free)
        return rowHeight
    }

    /**
     * The page number keeps the width of its widest digits ('・8/8' for '・1/8', '・88/88' for '・9/10'), so a new
     * number never moves the name, icon or arrow (#72); the digits sit at the start of that slot.
     */
    private fun pageSlotWidth(): Int {
        val text = page.text.toString()
        if (text.isEmpty()) return 0
        val paint = page.paint
        val widest = ('0'..'9').maxBy { paint.measureText(it.toString()) }
        // Every number as long as the longest one ('・9/10' and '・10/10' both reserve '・88/88').
        val digits = Regex("\\d+")
        val longest = digits.findAll(text).maxOfOrNull { it.value.length } ?: 0
        val widestText = text.replace(digits, widest.toString().repeat(longest))
        return ceil(paint.measureText(widestText)).toInt() + page.totalPaddingLeft + page.totalPaddingRight
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val suffixWidth = page.measuredWidth + if (selectorMode) arrow.measuredWidth else 0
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
        val total = icon.measuredWidth + GAP + name.measuredWidth + page.measuredWidth +
            if (selectorMode) arrow.measuredWidth else 0
        var x = (rowCenterX - total / 2f).toInt()
        val top = rowTop.toInt()
        for (child in listOf(icon, name, page, arrow)) {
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
        const val SELECTOR_TITLE_SP = 28f
    }
}
