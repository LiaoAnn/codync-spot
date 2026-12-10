package dev.codyncspot.ui.common

import android.content.Context
import android.view.View
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSelectorState

/**
 * Selector overlay supplied by #49, hosted inside the shell's single burn-in container.
 * The shell owns placement/viewport and background accessibility/animation suspension; no independent translation.
 * Rows use HostSnapshot links for visible connection state, separate from selected scope.
 */
interface HostSelector {
    val view: View

    /** Select a scope and close. Selecting the current scope only closes; the shell preserves its page. */
    var onSelected: (HostFilter) -> Unit

    /** Outside tap, header toggle or system back closes without selecting; outside taps never pass through. */
    var onDismissed: () -> Unit

    /**
     * A host-row 3 s hold or named accessibility action requests confirmation, never direct deletion.
     * All has no forget action. Capture the stable HostId; scroll/cancel/rebind/detach cancels the hold.
     * A completed hold consumes the click and closes before requesting confirmation.
     */
    var onForgetRequested: (HostId) -> Unit

    /** Render all paired hosts, including empty/offline hosts; focus selected or the requested health-summary row. */
    fun render(state: HostSelectorState)

    /**
     * Circle coordinates in overlay pixels, supplied by the shell after its single burn-in translation.
     * Use only to constrain widths and row bounds; keep nominal content anchors and never translate this view.
     * Store changed values and request layout so the new constraints apply in the same layout pass.
     */
    fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    )

    /** Opening traps accessibility focus; closing restores the valid overview header. */
    fun setOpen(open: Boolean)

    /** Foreground gate for optional transitions; old factories remain compatible. */
    fun setAnimating(on: Boolean) {}
}

fun interface HostSelectorFactory {
    fun create(context: Context): HostSelector
}
