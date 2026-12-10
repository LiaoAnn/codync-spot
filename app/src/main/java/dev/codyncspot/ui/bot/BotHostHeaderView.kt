package dev.codyncspot.ui.bot

import android.content.Context
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.ui.common.HostWarningView
import dev.codyncspot.ui.common.SpotType
import dev.codyncspot.ui.hostselector.selectorNeedsAttention
import dev.codyncspot.ui.overview.ComputerIconView

/** Display-only counterpart of the overview heading: no page number, selector or touch handler. */
internal class BotHostHeaderView(context: Context) : ViewGroup(context) {
    val warning = HostWarningView(context)
    val icon = ComputerIconView(context)
    val name = TextView(context).apply {
        setTextColor(context.getColor(R.color.spot_text))
        isSingleLine = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        SpotType.apply(this, SpotType.Role.COMPUTER_HEADER)
    }

    init {
        addView(icon)
        addView(name)
        addView(warning)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun bind(host: HostSnapshot) {
        icon.setDevice(host.host.device)
        warning.setWarning(selectorNeedsAttention(host))
        // Often the heading on screen (#72): an unchanged name is not set again (no relayout, no redraw).
        if (name.text.toString() != host.host.name) name.text = host.host.name
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        name.measure(free, free)
        warning.measure(free, free)
        icon.setSizePx(name.measuredHeight)
        icon.measure(free, free)
        val room = (
            MeasureSpec.getSize(widthMeasureSpec) - icon.measuredWidth - GAP - HostWarningView.SLOT_PX
            ).coerceAtLeast(0)
        name.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST), free)
        setMeasuredDimension(
            icon.measuredWidth + GAP + name.measuredWidth + HostWarningView.SLOT_PX,
            maxOf(icon.measuredHeight, name.measuredHeight),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        icon.layout(0, (height - icon.measuredHeight) / 2, icon.measuredWidth, (height + icon.measuredHeight) / 2)
        name.layout(icon.right + GAP, 0, width - HostWarningView.SLOT_PX, height)
        val top = (height - warning.measuredHeight) / 2
        warning.layout(name.right + HostWarningView.GAP_PX, top, width, top + warning.measuredHeight)
    }

    private companion object {
        const val GAP = 6
    }
}
