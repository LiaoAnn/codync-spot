package dev.codyncspot.ui.shell

import android.content.Context
import android.view.View
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.model.OverviewPage

/**
 * A page the shell's [SwipePager] holds. The shell only needs these calls, so #18 wraps the real pages (#20's
 * `OverviewPageView`, #21's `BotPageView`) in small adapters that forward each call; the pages don't depend on the
 * shell.
 */
interface ShellPage {
    val view: View

    /**
     * Optional fixed header, extracted from the page by SwipePager. One header is on screen ([FixedChromeSlot]):
     * it stays while paging between pages with the same [SwipePager.Adapter.chromeKey] and crossfades otherwise.
     * The page still owns binding, measurement and layout in nominal page coordinates; the pager shows that header
     * as its own child above the scrolling page strip, never moved by paging (#77). The common shell burn-in
     * transform still applies unchanged.
     * Existing adapters may omit this property until they expose a header.
     */
    val fixedChrome: View? get() = null

    /** Only the page the user looks at is active (its characters animate); every other page is inactive. */
    fun setActive(active: Boolean)

    /**
     * Where the visible circle is, in this page's own pixels: centre, radius, and the bottom of the page's content
     * (the page indicator sits below it). The shell moves the whole screen a few px against burn-in, so the centre
     * is `(240 - dx, 240 - dy)` for a 480 px page.
     *
     * Contract: store the values and call `requestLayout()` when they change (the shell relies on it to get the page
     * measured again in the same pass). Keep the content anchored where it always is in the page (its nominal place,
     * which the shell's shift moves on screen); use the circle only to limit widths and how far up or down rows may
     * go. Never re-centre content on the passed centre (that would cancel the shift) and never translate the page.
     */
    fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    )
}

/** Production overview boundary: the shell dispatches only mixed grids with selected-range health. */
interface ShellOverviewPage : ShellPage {
    /**
     * Historical single-host seam for explicit legacy adapters/tests only. Production adapters do not implement it.
     * Retained for source callers; neither binding overload is a fallback for the other.
     */
    fun bind(page: OverviewPage): Unit =
        throw UnsupportedOperationException("Legacy overview binding is not supported by this adapter")

    /**
     * Mixed page, selected scope (page.scope) and health of the entire selected range, including empty hosts.
     * Resolve a Single header name from health.hosts; All always names the scope, never a current host.
     * Each slot owns its host and freshness. Do not invoke legacy host-long-press or host accessibility actions
     * in this mode: forgetting belongs to a specific selector row and its confirmation.
     * Adapters must implement this to be used by SpotScreenView; the default deliberately fails without fallback.
     */
    fun bind(page: OverviewGridPage, health: HostHealthSummary): Unit =
        throw UnsupportedOperationException("Mixed overview binding is not implemented")

    /** Header requests null focus; a range-health action may focus a specific host. Never a forget request. */
    var onHostSelectorRequested: (focusHostId: HostId?) -> Unit
        get() = throw UnsupportedOperationException("Host selector callback is not implemented")
        set(_) {
            throw UnsupportedOperationException("Host selector callback is not implemented")
        }

    /** Zero-based position within the selected range; legacy adapters may omit the fixed counter. */
    fun setPagePosition(index: Int, count: Int) {}

    var onBotTapped: (BotKey) -> Unit

    /** Legacy single-host mode only; mixed-mode adapters must not emit this event. */
    var onHostLongPressed: (HostId) -> Unit

    /**
     * Legacy single-host mode only. A named accessibility action on the page's host (the 3 s long press is hard
     * with a screen reader); null removes it. The shell opens the forget confirmation from it, never forgets directly.
     */
    fun setHostAccessibilityAction(
        label: CharSequence,
        action: (() -> Unit)?,
    )
}

/** One single-bot page (#21). */
interface ShellBotPage : ShellPage {
    fun bind(
        bot: BotSummary,
        host: HostSnapshot,
    )
}

fun interface OverviewPageFactory {
    fun create(context: Context): ShellOverviewPage
}

fun interface BotPageFactory {
    fun create(context: Context): ShellBotPage
}

/** [ShellPage.setRoundViewport]'s values, kept together. */
internal data class RoundViewport(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val contentBottom: Float,
) {
    fun applyTo(page: ShellPage) = page.setRoundViewport(centerX, centerY, radius, contentBottom)

    companion object {
        /** The unmoved 480 px circle with nothing below the content. */
        val DEFAULT = RoundViewport(240f, 240f, 240f, 480f)
    }
}
