package dev.codyncspot.ui.shell

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.data.HostFilterStore
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.common.HostSelectorFactory
import dev.codyncspot.ui.hostselector.HostSelectorView
import kotlin.math.min
import kotlin.math.sqrt

/** Shared with deterministic screenshot timing; Android still applies the system duration scale. */
internal const val ROUTE_TRANSITION_MS = 180L

internal class HostSelectionComponents(
    val factory: HostSelectorFactory = HostSelectorFactory { HostSelectorView(it) },
    val store: HostFilterStore = TransientHostFilterStore(),
)

/**
 * The app's whole screen: the overview pages and the single-bot pages in [SwipePager]s, the page indicator, and the
 * full screens (not paired, pairing, forget confirmation) on top. #18 builds it with the real pages' factories, feeds
 * it [bind] and connects [onCancelPairing] / [onForgetHost] to the repository, system back to [handleBack] and the
 * activity's started/stopped state to [setForeground]. It never writes anything itself.
 *
 * Burn-in: every 5 minutes the whole screen moves to another pose within ±4 px. The shell alone moves it: one
 * translation of the common container, set in the same layout pass that gave every page, the indicator and the full
 * screen the circle they now sit in ([ShellPage.setRoundViewport]), so no frame draws new layout at the old place or
 * the other way round.
 */
@Suppress("TooManyFunctions", "LargeClass") // The shell's one view: binding, navigation, gates, timers, layout, a11y.
class SpotScreenView internal constructor(
    context: Context,
    private val overviewPageFactory: OverviewPageFactory,
    private val botPageFactory: BotPageFactory,
    clock: Clock,
    private val scheduler: ShellScheduler,
    hostSelection: HostSelectionComponents = HostSelectionComponents(),
) : ViewGroup(context) {
    constructor(
        context: Context,
        overviewPageFactory: OverviewPageFactory,
        botPageFactory: BotPageFactory,
        clock: Clock,
    ) : this(context, overviewPageFactory, botPageFactory, clock, MainThreadScheduler())

    constructor(
        context: Context,
        overviewPageFactory: OverviewPageFactory,
        botPageFactory: BotPageFactory,
        clock: Clock,
        filterStore: HostFilterStore,
        selectorFactory: HostSelectorFactory,
    ) : this(
        context,
        overviewPageFactory,
        botPageFactory,
        clock,
        MainThreadScheduler(),
        HostSelectionComponents(selectorFactory, filterStore),
    )

    /** The user cancelled or closed the pairing screen. */
    var onCancelPairing: () -> Unit = {}

    /** The user confirmed forgetting this host (only this Spot's data; the computer is untouched). */
    var onForgetHost: (HostId) -> Unit = {}

    private val content = FrameLayout(context)
    private val base = FrameLayout(context)
    internal val overviewPager = SwipePager(context)
    internal val botPager = SwipePager(context)
    internal val indicator = PageIndicatorView(context)
    internal val overlay = FullScreenStateView(context, clock)
    internal val selector = hostSelection.factory.create(context)
    internal val selection = HostFilterSession(hostSelection.store)
    val preferenceError: Throwable? get() = selection.preferenceError
    var onPreferenceFailure: (Throwable) -> Unit
        get() = selection.onPreferenceFailure
        set(value) { selection.onPreferenceFailure = value }

    private var state: SpotState? = null
    internal val route: ShellRoute get() = selection.route
    private val overviewPages: List<OverviewGridPage> get() = selection.projection.pages
    private var pendingState: Pair<SpotState, Boolean>? = null
    internal var selectorOpen = false
        private set
    private var selectorRequested = false
    private var selectorFocus: HostId? = null
    private var updating = false
    private var draining = false
    private var dispatchingTouch = false
    private val pendingRender = Runnable { drainPending() }
    private var forgetting: HostId? = null

    private var lastPairing: PairingState = PairingState.Idle
    private var dismissedPairing: PairingState? = null
    private var pairedDeadline: Long? = null
    private var pairedDone = false
    private val pairedTimeout = Runnable { pairedTick() }

    private var foreground = true
    internal var gateOpen = false
        private set

    private val seed = BurnIn.seed(clock.nowMillis())
    private val burnStart = scheduler.nowMonotonicMillis()
    private var burnDeferred = false
    private val burnTick = Runnable { burnInTick() }

    /** The burn-in offset the next layout pass applies, and the one the container shows. */
    internal var targetOffset: Pair<Int, Int> = BurnIn.pose(seed, 0)
        private set
    internal var committedOffset: Pair<Int, Int> = 0 to 0
        private set
    internal var layoutPasses = 0
        private set

    private var stealGesture = false
    private var ready = false
    private var attached = false
    private var fingerDown = false
    private var displayedBot = false
    private var transition: ValueAnimator? = null

    // #73: how far the bot page is dragged down, where a caught spring-back left it, and the spring-back itself.
    private var dragOffset = 0f
    private var dragBase = 0f
    private var dragging = false
    private var dragAnim: ValueAnimator? = null
    private var holdingDrag = false

    init {
        setBackgroundColor(context.getColor(R.color.spot_background))
        base.addView(overviewPager, FrameLayout.LayoutParams(MATCH, MATCH))
        base.addView(botPager, FrameLayout.LayoutParams(MATCH, MATCH))
        base.addView(indicator, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START))
        content.addView(base, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(selector.view, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        addView(content)
        botPager.visibility = GONE
        overviewPager.adapter = overviewAdapter()
        botPager.adapter = botAdapter()
        overviewPager.onPageSelected = { index ->
            selection.showOverview(index)
            updateIndicator()
        }
        botPager.onPageSelected = { index ->
            selection.selectBotIndex(index)
            updateIndicator()
        }
        botPager.onSwipeDown = { backToOverview(fromDrag = true) }
        botPager.onDownDrag = { dy -> followDrag(dragBase + dy) }
        botPager.onDownDragCancelled = { springBack() }
        botPager.downDragBase = { dragBase }
        botPager.setAccessibilityAction(
            R.id.shell_action_back_to_overview,
            context.getString(R.string.shell_action_back_to_overview),
        ) { backToOverview() }
        overviewPager.onSettled = { burnInSettled() }
        botPager.onSettled = { burnInSettled() }
        selector.onSelected = { filter -> chooseScope(filter) }
        selector.onDismissed = { closeSelector() }
        selector.onForgetRequested = { host ->
            if (selectorOpen) {
                hideSelector()
                openForget(host)
            }
        }
        overlay.onCancel = { cancelPairing() }
        overlay.onCancelForget = { closeForget() }
        overlay.onConfirmForget = { confirmForget() }
        ready = true
    }

    /** Shows [state]: pages, where the user is, and any full screen. */
    fun bind(state: SpotState, hostsInitialized: Boolean = true) {
        trackPairing(state.pairing)
        val removedHost = this.state?.hosts.orEmpty().any { old -> state.hosts.none { it.host.id == old.host.id } }
        val key = (route as? ShellRoute.Bot)?.key
        val removedBot = key != null && state.hosts.none { host -> host.bots.any { it.key == key } }
        val interrupt = removedHost || removedBot || state.isUnpaired || pairingVisible()
        if (interrupt) hideSelector()
        if (forgetting != null && state.hosts.none { it.host.id == forgetting }) forgetting = null
        if (!interrupt && dataBusy()) {
            pendingState = state to hostsInitialized
        } else {
            applyState(state, hostsInitialized, interrupt)
        }
    }

    private fun applyState(state: SpotState, initialized: Boolean, interrupt: Boolean = false) {
        val previous = updating
        updating = true
        try {
            pendingState = null
            if (interrupt) {
                if (fingerDown) stealGesture = true
                overviewPager.setPagesShown(false)
                botPager.setPagesShown(false)
            }
            this.state = state
            selection.bind(state, initialized)
            render()
        } finally {
            updating = previous
        }
        drainPending()
    }

    private fun dataBusy() = selectorOpen || dispatchingTouch || !touchIdle()

    private fun drainPending() {
        if (!gateOpen || updating || draining) return
        if (dispatchingTouch) {
            removeCallbacks(pendingRender)
            post(pendingRender)
            return
        }
        if (!dataBusy()) {
            draining = true
            try {
                pendingState?.let { applyState(it.first, it.second) }
                if (selectorRequested && gateOpen) openSelectorNow()
            } finally {
                draining = false
            }
        }
    }

    internal fun requestSelector(focusHost: HostId? = null) {
        if (route !is ShellRoute.Overview || screen() != null || transition != null) return
        if (selectorOpen) {
            closeSelector()
            return
        }
        selectorRequested = true
        selectorFocus = focusHost
        drainPending()
    }

    private fun openSelectorNow() {
        selectorRequested = false
        if (screen() != null || route !is ShellRoute.Overview) return
        selector.render(HostSelectorState(selection.filter, currentState().hosts, selectorFocus))
        selectorOpen = true
        selector.setOpen(true)
        setBaseInteraction(false)
        updateGate()
    }

    private fun hideSelector() {
        selectorOpen = false
        selectorRequested = false
        selectorFocus = null
        selector.setOpen(false)
    }

    private fun closeSelector() {
        hideSelector()
        setBaseInteraction(screen() == null && transition == null)
        updateGate()
        drainPending()
        restoreHeaderFocus()
    }

    private fun chooseScope(filter: HostFilter) {
        if (!selectorOpen) return
        hideSelector()
        pendingState?.let { applyState(it.first, it.second) }
        selection.select(filter)
        render()
        restoreHeaderFocus()
    }

    private fun restoreHeaderFocus() {
        overviewPager.shownChrome?.let {
            it.requestFocus()
            it.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
                null,
            )
        }
    }

    /** System back: closes a full screen, or goes from a bot to its overview page; false when nothing to do. */
    fun handleBack(): Boolean =
        when {
            selectorOpen -> {
                closeSelector()
                true
            }
            transition != null -> true
            forgetting != null && !pairingVisible() -> {
                closeForget()
                true
            }
            pairingVisible() -> {
                if (lastPairing is PairingState.Paired) finishPaired() else cancelPairing()
                true
            }
            route is ShellRoute.Bot -> {
                backToOverview()
                true
            }
            else -> false
        }

    /** Whether the app is in the foreground (#18 calls it from the activity); nothing runs or moves while it isn't. */
    fun setForeground(foreground: Boolean) {
        this.foreground = foreground
        selector.setAnimating(foreground)
        if (!foreground) hideSelector()
        updateGate()
    }

    private fun currentState() = state ?: SpotState(emptyList(), PairingState.Idle)

    private fun overviewAdapter() =
        object : SwipePager.Adapter {
            override val count: Int get() = overviewPages.size

            override fun create(context: Context): ShellPage =
                overviewPageFactory.create(context).also { page ->
                    page.onBotTapped = { key -> openBot(key) }
                    page.onHostLongPressed = {}
                    page.onHostSelectorRequested = { host -> requestSelector(host) }
                }

            override fun bind(
                page: ShellPage,
                index: Int,
            ) {
                val overview = page as ShellOverviewPage
                val data = overviewPages[index]
                overview.bind(data, selection.projection.health)
                // The heading on screen shows the current page number (bindChrome); never rewrite it from another page.
                if (!overviewPager.ownsChrome(page)) overview.setPagePosition(index, overviewPages.size)
            }

            // Every overview page of one scope shows the same heading: only its page number differs.
            override fun chromeKey(index: Int): Any? = overviewPages.getOrNull(index)?.scope

            override fun bindChrome(
                page: ShellPage,
                index: Int,
            ) = (page as ShellOverviewPage).setPagePosition(index, overviewPages.size)
        }

    private fun botAdapter() =
        object : SwipePager.Adapter {
            override val count: Int get() = selection.bots.size

            override fun create(context: Context): ShellPage = botPageFactory.create(context)

            override fun bind(
                page: ShellPage,
                index: Int,
            ) {
                val bot = selection.bots[index].bot
                val host = selection.bots[index].host
                (page as ShellBotPage).bind(bot, host)
            }

            // Bots of one computer share the heading: paging between them keeps it still.
            override fun chromeKey(index: Int): Any? =
                selection.bots.getOrNull(index)?.host?.host?.let { Triple(it.id, it.name, it.device) }
        }

    internal fun openBot(key: BotKey) {
        val blocked = selectorOpen || transition != null || screen() != null
        if (blocked || !selection.openBot(key)) return
        selectorRequested = false
        selectorFocus = null
        render(animateRoute = true)
    }

    internal fun showOverviewPage(index: Int) {
        hideSelector()
        selection.showOverview(index)
        render()
    }

    private fun backToOverview(fromDrag: Boolean = false) {
        if (route !is ShellRoute.Bot) {
            if (fromDrag) springBack()
            return
        }
        dragging = false
        dragBase = 0f
        holdingDrag = fromDrag // fresh data first, without snapping the dragged page back
        try {
            pendingState?.let { applyState(it.first, it.second) }
        } finally {
            holdingDrag = false
        }
        selection.back()
        render(animateRoute = true, dragExit = fromDrag)
    }

    private fun openForget(host: HostId) {
        if (transition != null || screen() != null || currentState().hosts.none { it.host.id == host }) return
        forgetting = host
        render()
    }

    private fun closeForget() {
        forgetting = null
        render()
    }

    private fun confirmForget() {
        val host = forgetting ?: return
        forgetting = null
        if (selection.filter == HostFilter.Single(host)) selection.select(HostFilter.All)
        onForgetHost(host)
        render()
    }

    private fun cancelPairing() {
        dismissedPairing = lastPairing
        onCancelPairing()
        render()
    }

    // Pairing: a new Paired starts a 2 s monotonic deadline that survives re-binds and hidden time.
    private fun trackPairing(pairing: PairingState) {
        if (pairing == lastPairing) return
        lastPairing = pairing
        if (pairing == PairingState.Idle) dismissedPairing = null
        scheduler.remove(pairedTimeout)
        pairedDone = false
        pairedDeadline = if (pairing is PairingState.Paired) scheduler.nowMonotonicMillis() + PAIRED_MS else null
    }

    private fun pairedTick() {
        val deadline = pairedDeadline ?: return
        if (scheduler.nowMonotonicMillis() >= deadline) finishPaired() else schedulePaired()
    }

    /** The success screen is done (2 s or back): tell the repository too, so a new view doesn't show it again. */
    private fun finishPaired() {
        scheduler.remove(pairedTimeout)
        pairedDone = true
        onCancelPairing()
        render()
    }

    private fun schedulePaired() {
        scheduler.remove(pairedTimeout)
        val deadline = pairedDeadline ?: return
        if (pairedDone || !gateOpen) return
        val left = deadline - scheduler.nowMonotonicMillis()
        if (left <= 0) finishPaired() else scheduler.postDelayed(left, pairedTimeout)
    }

    private fun pairingVisible(): Boolean {
        val pairing = lastPairing
        val expired = pairing is PairingState.Paired && pairedDone
        return pairing != PairingState.Idle && pairing != dismissedPairing && !expired
    }

    private fun screen(): ShellScreen? {
        val s = currentState()
        val forgetHost = forgetting?.let { id -> s.hosts.firstOrNull { it.host.id == id }?.host }
        return when {
            pairingVisible() -> ShellScreen.Pairing(lastPairing)
            forgetHost != null -> ShellScreen.Forget(forgetHost)
            s.isUnpaired -> ShellScreen.Unpaired
            else -> null
        }
    }

    private fun render(
        animateRoute: Boolean = false,
        dragExit: Boolean = false,
    ) {
        val previous = updating
        updating = true
        try {
            transition?.cancel()
            val screen = screen()
            val nextBot = route is ShellRoute.Bot
            val animate = animateRoute && nextBot != displayedBot && canAnimateRoute()
            val incoming = if (nextBot) botPager else overviewPager
            val outgoing = if (nextBot) overviewPager else botPager
            if (screen != overlay.screen) overlay.show(screen)
            if (screen != null && fingerDown) stealGesture = true
            setBaseInteraction(screen == null && !animate && !selectorOpen)
            val index = routeIndex()
            settleDrag(exiting = animate && dragExit)
            if (!animate) {
                outgoing.clear()
                outgoing.visibility = GONE
            }
            incoming.visibility = VISIBLE
            incoming.refresh(index)
            displayedBot = nextBot
            if (animate) fadePage(incoming, outgoing, dragExit)
            updateIndicator()
            updateGate()
        } finally {
            updating = previous
        }
        drainPending()
    }

    /** Only the exit from a downward drag (or fresh data applied on its way) keeps the dragged page where it is. */
    private fun settleDrag(exiting: Boolean) {
        if (!holdingDrag && !exiting) resetDrag()
    }

    private fun routeIndex(): Int =
        when (val r = route) {
            is ShellRoute.Bot -> selection.bots.indexOfFirst { it.key == r.key }
            is ShellRoute.Overview -> r.pageIndex
        }

    private fun canAnimateRoute() = gateOpen && screen() == null && ValueAnimator.areAnimatorsEnabled()

    private fun setBaseInteraction(enabled: Boolean) {
        base.importantForAccessibility =
            if (enabled) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        base.descendantFocusability = if (enabled) FOCUS_AFTER_DESCENDANTS else FOCUS_BLOCK_DESCENDANTS
    }

    /**
     * The route change: the incoming pager fades in over [ROUTE_TRANSITION_MS]. Back from a downward drag
     * ([dragExit], #73), the bot page instead goes on from where the finger left it, further down and out, above the
     * overview fading in beneath it.
     */
    private fun fadePage(
        incoming: SwipePager,
        outgoing: SwipePager,
        dragExit: Boolean = false,
    ) {
        if (dragExit) outgoing.bringToFront() else incoming.bringToFront()
        indicator.bringToFront()
        incoming.alpha = 0f
        val fromOffset = dragOffset
        val fromAlpha = outgoing.alpha
        // Decelerating from the finger's speed: a decelerate curve starts at twice its average speed.
        val exit = (botPager.releaseVelocityY * ROUTE_TRANSITION_MS / MILLIS_PER_SECOND / 2f)
            .coerceIn(height / DRAG_EXIT_MIN_FRACTION, height / DRAG_EXIT_FRACTION)
        val animation = ValueAnimator.ofFloat(0f, 1f)
        animation.duration = ROUTE_TRANSITION_MS
        if (dragExit) animation.interpolator = DecelerateInterpolator()
        animation.addUpdateListener {
            val f = it.animatedValue as Float
            incoming.alpha = f
            if (dragExit) {
                applyDrag(fromOffset + exit * f)
                // Out faster than the overview comes in, so the two never read as one busy screen.
                outgoing.alpha = fromAlpha * (1f - f) * (1f - f)
                // Keep the fixed dots out until the outgoing bot content is gone (#91).
                indicator.alpha = 0f
            }
        }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (transition !== animation) return
                setBaseInteraction(screen() == null && !selectorOpen)
                transition = null
                incoming.alpha = 1f
                outgoing.visibility = GONE
                outgoing.clear()
                resetDrag()
                updateGate()
                burnInSettled()
            }
        })
        transition = animation
        animation.start()
    }

    /** The bot page [offset] px below its place, a little smaller and fainter the further it goes (#73). */
    private fun applyDrag(offset: Float) {
        dragOffset = offset.coerceAtLeast(0f)
        val progress = if (height > 0) (dragOffset / height).coerceIn(0f, 1f) else 0f
        botPager.translationY = dragOffset
        botPager.scaleX = 1f - DRAG_SHRINK * progress
        botPager.scaleY = botPager.scaleX
        botPager.alpha = 1f - DRAG_FADE * progress
        // Navigation chrome yields for the whole vertical phase, including a caught or reversed drag.
        // Restoring only at rest avoids depending on name height, font scale or a distance threshold.
        indicator.alpha = if (dragging || dragOffset > 0f) 0f else 1f
    }

    private fun followDrag(offset: Float) {
        val routeIdle = transition == null && screen() == null
        if (route !is ShellRoute.Bot || !routeIdle || !gateOpen) return
        stopSpring()
        dragging = true
        applyDrag(offset)
    }

    /** The drag ended short: back to its place, quicker the closer it is; a finger may catch it on the way. */
    private fun springBack() {
        dragging = false
        dragBase = 0f
        stopSpring()
        val from = dragOffset
        if (from == 0f) {
            applyDrag(0f)
            return
        }
        if (!gateOpen || transition != null || !ValueAnimator.areAnimatorsEnabled()) {
            resetDrag()
            return
        }
        val reach = height / DOWN_FRACTION_OF_SCREEN
        val animation = ValueAnimator.ofFloat(1f, 0f)
        animation.duration = (ROUTE_TRANSITION_MS * from / reach).toLong().coerceIn(SPRING_MIN_MS, ROUTE_TRANSITION_MS)
        animation.interpolator = DecelerateInterpolator()
        animation.addUpdateListener { applyDrag(from * it.animatedValue as Float) }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (dragAnim !== animation) return
                dragAnim = null
                applyDrag(0f)
                burnInSettled()
            }
        })
        dragAnim = animation
        animation.start()
    }

    /** Stops a spring-back where it is (a finger caught it). */
    private fun stopSpring() {
        val running = dragAnim ?: return
        dragAnim = null
        running.cancel()
    }

    /** Drag state gone, the bot page exactly in place. */
    private fun resetDrag() {
        stopSpring()
        dragging = false
        dragBase = 0f
        applyDrag(0f) // View setters skip unchanged values
    }

    private fun updateIndicator() {
        when (val r = route) {
            is ShellRoute.Bot -> indicator.setPages(
                selection.bots.size,
                selection.bots.indexOfFirst {
                    it.key == r.key
                },
                numbersOnly = false,
            )
            is ShellRoute.Overview -> indicator.setPages(overviewPages.size, r.pageIndex, numbersOnly = false)
        }
    }

    // The gate: attached, shown, window visible and app in the foreground. Closed, nothing is active or scheduled.
    private fun updateGate() {
        val open = attached && isShown && windowVisibility == VISIBLE && foreground
        val opened = open && !gateOpen
        gateOpen = open
        if (!open) {
            transition?.cancel()
            hideSelector()
            fingerDown = false
            stealGesture = false
            overviewPager.cancelInteraction()
            botPager.cancelInteraction()
            resetDrag()
            removeCallbacks(pendingRender)
        }
        val pages = open && screen() == null && transition == null && !selectorOpen
        setBaseInteraction(pages)
        setPagerGates(pages)
        overlay.setAnimating(open && overlay.screen != null)
        if (open) {
            schedulePaired()
            if (opened) burnInResume()
        } else {
            scheduler.remove(pairedTimeout)
            scheduler.remove(burnTick)
        }
        if (opened) drainPending()
    }

    private fun setPagerGates(pages: Boolean) {
        val overview = pages && route is ShellRoute.Overview
        val bot = pages && route is ShellRoute.Bot
        overviewPager.navigationEnabled = overview
        botPager.navigationEnabled = bot
        overviewPager.setPagesShown(overview)
        botPager.setPagesShown(bot)
    }

    private fun burnInResume() {
        burnInApply(currentCycle())
        scheduleBurnIn()
    }

    private fun currentCycle() = (scheduler.nowMonotonicMillis() - burnStart) / BurnIn.PERIOD_MS

    private fun scheduleBurnIn() {
        scheduler.remove(burnTick)
        val next = burnStart + (currentCycle() + 1) * BurnIn.PERIOD_MS
        scheduler.postDelayed(next - scheduler.nowMonotonicMillis(), burnTick)
    }

    private fun burnInTick() {
        if (!gateOpen) return
        if (touchIdle()) burnInApply(currentCycle()) else burnDeferred = true
        scheduleBurnIn()
    }

    /** Moving the screen under a finger shifts its touch points past the slop: wait until it lifts. */
    private fun touchIdle() =
        transition == null && dragAnim == null && !fingerDown && overviewPager.isIdle && botPager.isIdle

    private fun burnInSettled() {
        drainPending()
        if (burnDeferred && gateOpen && touchIdle()) burnInApply(currentCycle())
    }

    private fun burnInApply(cycle: Long) {
        burnDeferred = false
        val (dx, dy) = BurnIn.pose(seed, cycle)
        applyBurnIn(dx, dy)
    }

    /** Stages a burn-in offset; the next layout pass lays everything out for it and moves the container. */
    internal fun applyBurnIn(
        dx: Int,
        dy: Int,
    ) {
        val next = dx.coerceIn(-BurnIn.MAX_PX, BurnIn.MAX_PX) to dy.coerceIn(-BurnIn.MAX_PX, BurnIn.MAX_PX)
        if (next == targetOffset && next == committedOffset) return
        targetOffset = next
        requestLayout()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val (dx, dy) = targetOffset
        val cx = w / 2f - dx
        val cy = h / 2f - dy
        val r = min(w, h) / 2f
        val contentBottom = placeIndicator(w, h, r)
        val viewport = RoundViewport(cx, cy, r, contentBottom)
        overviewPager.setViewport(viewport)
        botPager.setViewport(viewport)
        overlay.setCircle(cx, cy, r)
        selector.setRoundViewport(cx, cy, r, contentBottom)
        content.measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
    }

    /** Puts the indicator as low as its whole box fits in the circle; returns where page content has to end. */
    /**
     * Puts the indicator at its nominal place: centred, as low as its whole box fits with [BURN_IN_ROOM] left for the
     * burn-in shift, so the shift really moves it on screen and its corners stay inside the circle at any offset.
     * Returns where page content has to end (the indicator's measured top, not a fixed band).
     */
    private fun placeIndicator(
        w: Int,
        h: Int,
        r: Float,
    ): Float {
        if (indicator.visibility == GONE) return h / 2f + r
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        indicator.measure(unspecified, unspecified)
        val half = indicator.measuredWidth / 2f
        val reach = r - INDICATOR_EDGE - BURN_IN_ROOM
        val top = (h / 2f + sqrt(reach * reach - half * half) - indicator.measuredHeight).toInt()
        val lp = indicator.layoutParams as FrameLayout.LayoutParams
        val left = (w / 2f - half).toInt()
        if (lp.leftMargin != left || lp.topMargin != top) {
            lp.leftMargin = left
            lp.topMargin = top
            base.forceLayout()
            content.forceLayout()
        }
        return top - INDICATOR_GAP
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        content.layout(0, 0, r - l, b - t)
        // Same pass as the measure that used targetOffset: the translation and the new layout reach the same frame.
        content.translationX = targetOffset.first.toFloat()
        content.translationY = targetOffset.second.toFloat()
        committedOffset = targetOffset
        layoutPasses++
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        dispatchingTouch = true
        try {
            if (transition != null) {
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    fingerDown = false
                    stealGesture = false
                }
                return true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fingerDown = true
                    stealGesture = false
                    // A finger catches a spring-back where it is; a drag carries on from there (#73).
                    if (dragAnim != null) {
                        stopSpring()
                        dragBase = dragOffset
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fingerDown = false
            }
            val handled = super.dispatchTouchEvent(event)
            if (!fingerDown) {
                stealGesture = false
                // Caught but not dragged (a tap, a sideways swipe): it goes on back to its place.
                val moving = transition != null || dragAnim != null
                if (!dragging && dragOffset > 0f && !moving) springBack()
                burnInSettled()
            }
            return handled
        } finally {
            dispatchingTouch = false
            if (gateOpen && !fingerDown) {
                removeCallbacks(pendingRender)
                post(pendingRender)
            }
        }
    }

    /** A full screen that opened mid-gesture takes the rest of it, so the page beneath gets a CANCEL, never a click. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = stealGesture

    override fun onTouchEvent(event: MotionEvent): Boolean = stealGesture

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        updateGate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        attached = false
        updateGate()
    }

    override fun onVisibilityChanged(
        changedView: View,
        visibility: Int,
    ) {
        super.onVisibilityChanged(changedView, visibility)
        if (ready) updateGate()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (ready) updateGate()
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val PAIRED_MS = 2_000L
        const val INDICATOR_EDGE = 6f
        const val INDICATOR_GAP = 4f

        // #73: at a full screen down the page is 10 % smaller and 40 % fainter; it leaves by another 1/8 to 1/4 screen.
        // Page dots stay hidden during a vertical drag, spring-back and completed exit (#91).
        const val DRAG_SHRINK = 0.1f
        const val DRAG_FADE = 0.4f
        const val DRAG_EXIT_FRACTION = 4f
        const val DRAG_EXIT_MIN_FRACTION = 8f
        const val MILLIS_PER_SECOND = 1000f
        const val DOWN_FRACTION_OF_SCREEN = 4f
        const val SPRING_MIN_MS = 80L

        /** The indicator's corner may move this far (±4 px both ways), so its nominal place leaves the room. */
        const val BURN_IN_ROOM = 6f
    }
}
