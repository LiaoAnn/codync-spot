package dev.codyncspot.ui.hostselector

import android.graphics.Canvas
import android.view.ViewGroup

/** Real unmasked group content; backgrounds stay structural, and unknown custom groups still fail closed. */
internal fun selectorGroupInk(group: ViewGroup): ((Canvas) -> Unit)? = when (group) {
    is HostSelectorView -> ({ canvas -> group.drawPanel(canvas) })
    is SelectorRow -> ({ canvas -> group.drawSelectionCheck(canvas) })
    else -> null
}
