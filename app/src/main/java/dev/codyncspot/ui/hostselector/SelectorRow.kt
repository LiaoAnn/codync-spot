package dev.codyncspot.ui.hostselector

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import dev.codyncspot.model.HostId
import kotlin.math.abs

/** A stable-id, 3 second hold; interrupted holds cannot fall through to a click. */
@SuppressLint("ViewConstructor")
@Suppress("MagicNumber") // Coordinates of the original small Canvas check and rounded selection surface, in px.
internal class SelectorRow(context: Context, private val hostId: HostId?) : LinearLayout(context) {
    private val surface = GradientDrawable().apply { cornerRadius = 24f }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
    }
    private var checkX = 0f
    private var checkY = 0f
    var forget: () -> Unit = {}
    var forgetLabel: CharSequence = ""
    private val handler = Handler(Looper.getMainLooper())
    private var consumed = false
    private var x = 0f
    private var y = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val fire = Runnable {
        consumed = true
        isPressed = false
        forget()
    }

    init {
        background = surface
        setWillNotDraw(false)
        orientation = VERTICAL
        gravity = Gravity.CENTER
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        setPadding(HORIZONTAL_PAD, VERTICAL_PAD, HORIZONTAL_PAD, VERTICAL_PAD)
    }

    fun showSelected(selected: Boolean) {
        isSelected = selected
        surface.setColor(if (selected) Color.parseColor("#2A3444") else Color.TRANSPARENT)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawSelectionCheck(canvas)
    }

    internal fun drawSelectionCheck(canvas: Canvas) {
        if (!isSelected) return
        canvas.drawLine(checkX, checkY, checkX + 4f, checkY + 4f, checkPaint)
        canvas.drawLine(checkX + 4f, checkY + 4f, checkX + 12f, checkY - 5f, checkPaint)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val title = getChildAt(0) as? TextView ?: return
        val room = title.width - title.paddingLeft - title.paddingRight
        val shown = title.paint.measureText(title.text, 0, title.length()).coerceAtMost(room.toFloat())
        // Single-line TextView may use a VERY_WIDE internal layout. Measure its visible centered span instead.
        checkX = maxOf(paddingLeft + 2f, title.left + title.paddingLeft + (room - shown) / 2f - 20f)
        checkY = title.top + title.height / 2f
    }

    fun cancelHold() {
        handler.removeCallbacks(fire)
        consumed = true
        isPressed = false
    }

    @SuppressLint("ClickableViewAccessibility") // Explicit 3s hold, unconsumed click and named a11y action.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelHold()
                consumed = false
                x = event.x
                y = event.y
                isPressed = true
                if (hostId != null) handler.postDelayed(fire, HOLD_MILLIS)
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.x - x) > slop || abs(event.y - y) > slop) cancelHold()
            MotionEvent.ACTION_UP -> {
                val click = !consumed
                cancelHold()
                if (click) performClick()
            }
            else -> cancelHold()
        }
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isSelected = isSelected
        if (hostId != null) {
            info.addAction(
                AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, forgetLabel),
            )
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action != AccessibilityNodeInfo.ACTION_LONG_CLICK || hostId == null) {
            return super.performAccessibilityAction(action, arguments)
        }
        cancelHold()
        forget()
        return true
    }

    private companion object {
        const val HORIZONTAL_PAD = 12
        const val VERTICAL_PAD = 4
        const val HOLD_MILLIS = 3_000L
    }

    override fun onDetachedFromWindow() {
        cancelHold()
        super.onDetachedFromWindow()
    }
}
