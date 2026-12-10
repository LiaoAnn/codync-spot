package dev.codyncspot.ui.shell

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import dev.codyncspot.R
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A horizontal pager made of plain Views (no androidx): the page follows the finger, and on release it moves on when
 * dragged past a third of the width or flung fast enough, else springs back, in at most 250 ms. The ends resist and
 * never wrap. Only the current page and one on each side exist as views (plus, while it is on screen, the page whose
 * fixed heading is shown: [FixedChromeSlot]); only the current page is active.
 *
 * Touches: below the touch slop everything goes to the page (taps, its own 3 s long press). Past the slop in any
 * direction the pager takes the gesture, so the page gets one ACTION_CANCEL and never a click or long press: sideways
 * drags pages, a downward swipe reports its distance to [onDownDrag] and ends in [onSwipeDown] or
 * [onDownDragCancelled] (when set), anything else is dropped. A second finger ends the
 * gesture the same way. It knows nothing about bots: an [Adapter] makes and binds pages.
 */
@Suppress("TooManyFunctions") // View overrides for touch, layout and accessibility plus the small paging API.
class SwipePager(
    context: Context,
) : ViewGroup(context) {
    interface Adapter {
        val count: Int

        fun create(context: Context): ShellPage

        fun bind(
            page: ShellPage,
            index: Int,
        )

        /**
         * What page [index]'s fixed chrome shows apart from its position (e.g. the computer). Pages with the same
         * non-null key share the heading on screen: paging between them keeps the very same view still.
         * Null: never shared.
         */
        fun chromeKey(index: Int): Any? = null

        /** The heading [page] owns stands for page [index] now: show that position on it (only what differs). */
        fun bindChrome(
            page: ShellPage,
            index: Int,
        ) = Unit
    }

    var adapter: Adapter? = null
    var currentIndex: Int = 0
        private set

    /** The user moved to another page (gesture or accessibility), not called for [setCurrentIndex] or [refresh]. */
    var onPageSelected: (Int) -> Unit = {}

    /**
     * A downward swipe far or fast enough (its end); null leaves vertical gestures alone (the page still loses the
     * touch past the slop).
     */
    var onSwipeDown: (() -> Unit)? = null

    /**
     * While a downward swipe is under way: how far the finger is below where the swipe began, never below 0, in screen
     * px (raw coordinates, so moving this pager with it does not feed back). #73: the page follows the finger.
     */
    var onDownDrag: ((Float) -> Unit)? = null

    /** The finger's downward speed (px/s, screen) when the last downward swipe ended: the exit carries it on. */
    internal var releaseVelocityY = 0f
        private set

    /** Where the dragged content already was when this swipe began (a caught spring-back): counts toward the end. */
    var downDragBase: () -> Float = { 0f }

    /** A downward swipe ended without [onSwipeDown]: not far or fast enough, flung back up, or interrupted. */
    var onDownDragCancelled: () -> Unit = {}

    /** No finger down and no settle animation any more. */
    var onSettled: () -> Unit = {}
    val isIdle: Boolean get() = mode == Mode.NONE && settle == null

    private val arrows = PagerArrows()

    /**
     * How far the pages are scrolled. The pager itself never scrolls (#77): each page is offset instead, so the fixed
     * heading, a direct child, has nothing to cancel. On the device a heading inside a scrolled view and pushed back by
     * its own translation lags a frame, because an animator's scroll re-records the pages only on the next frame while
     * a translation applies at once.
     */
    internal var pageScroll = 0
        private set
    private val chrome = FixedChromeSlot(this)
    internal var navigationEnabled = true
    private var arrowGesture = false
    private var arrowDirection = 0
    private var cancelingChild = false
    private val pages = LinkedHashMap<Int, ShellPage>()
    private var viewport = RoundViewport.DEFAULT
    private var shown = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = maxOf(ViewConfiguration.get(context).scaledMinimumFlingVelocity, MIN_FLING_PX_PER_S)
    private var velocity: VelocityTracker? = null
    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var downRawY = 0f
    private var verticalRawY = 0f
    private var dragStartScroll = 0
    private var touching = false
    private var caught = false
    private var settle: ValueAnimator? = null

    private enum class Mode { NONE, HORIZONTAL, VERTICAL, DROPPED }

    private var extraAction: AccessibilityNodeInfo.AccessibilityAction? = null
    private var extraRun: (() -> Unit)? = null

    init {
        // Like androidx's ViewPager: services that skip "not important" views still get the scroll actions.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /** One more named accessibility action on the pager (the bot pages' "回到總覽"); null [run] removes it. */
    fun setAccessibilityAction(
        id: Int,
        label: CharSequence,
        run: (() -> Unit)?,
    ) {
        extraAction = run?.let { AccessibilityNodeInfo.AccessibilityAction(id, label) }
        extraRun = run
    }

    private val count: Int get() = adapter?.count ?: 0
    private val pageWidth: Int get() = if (width > 0) width else SIZE_FALLBACK

    internal val livePages: List<ShellPage> get() = pages.values.toList()

    internal fun pageAt(index: Int): ShellPage? = pages[index]

    /** The fixed heading on screen: one page's own heading, kept while paging between pages that show the same. */
    internal val shownChrome: View? get() = chrome.view

    internal fun ownsChrome(page: ShellPage): Boolean = chrome.owner === page

    /** Jumps to [index] (clamped) without animation. */
    fun setCurrentIndex(index: Int) {
        jumpTo(index, animateChrome = false)
    }

    private fun jumpTo(
        index: Int,
        animateChrome: Boolean,
    ) {
        finishSettle()
        currentIndex = index.coerceIn(0, maxOf(count - 1, 0))
        populate()
        scrollPages(currentIndex * pageWidth)
        updateActive(animateChrome)
    }

    /**
     * Rebinds the live pages after the adapter's data changed and shows [index] (clamped). A drag or settle on the same
     * page carries on: a roster push mid-gesture must not snap the page back.
     */
    fun refresh(index: Int = currentIndex) {
        val target = index.coerceIn(0, maxOf(count - 1, 0))
        val shift = (target - currentIndex) * pageWidth
        val dragging = mode == Mode.HORIZONTAL && settle == null
        if (dragging || (settle != null && shift == 0)) {
            // The same page moved to [target] (e.g. a bot pinned before it): keep it under the finger.
            currentIndex = target
            populate(rebind = true)
            if (shift != 0) {
                dragStartScroll += shift
                scrollPages(pageScroll + shift)
            }
            updateActive()
            return
        }
        finishSettle()
        currentIndex = index.coerceIn(0, maxOf(count - 1, 0))
        populate(rebind = true)
        scrollPages(currentIndex * pageWidth)
        updateActive()
    }

    /** Whether the pages are on screen for the user; false makes every page inactive. */
    fun setPagesShown(shown: Boolean) {
        if (this.shown == shown) return
        this.shown = shown
        if (!shown) {
            finishSettle()
            chrome.finishFade()
            cancelChildTouch()
            abortGesture()
        }
        updateActive()
    }

    /** Abandons a window's touch stream; a resumed window starts with a fresh DOWN. */
    internal fun cancelInteraction() {
        cancelChildTouch()
        touching = false
        finishSettle()
        abortGesture()
    }

    /** Drops every page view (when the pager is out of use). */
    fun clear() {
        finishSettle()
        abortGesture()
        pages.values.forEach {
            it.setActive(false)
            removeView(it.view)
        }
        pages.clear()
        chrome.release()
    }

    internal fun setViewport(viewport: RoundViewport) {
        this.viewport = viewport
        pages.values.forEach { viewport.applyTo(it) }
    }

    private fun window(): Set<Int> =
        if (count == 0 || adapter == null) {
            emptySet()
        } else {
            (currentIndex - 1..currentIndex + 1).filter { it in 0 until count }.toSet()
        }

    /** The live window, plus the page whose heading is on screen while it still shows the current page's heading. */
    private fun wantedIndices(rebind: Boolean): Set<Int> {
        val window = window()
        val ownerIndex = indexOf(chrome.owner) ?: return window
        // Data moved another heading under the shown one (not the current page): take it down before the rebind
        // changes it on screen; updateActive puts up the current page's own.
        if (rebind && ownerIndex != currentIndex && keyAt(ownerIndex) != chrome.key) chrome.release()
        return if (ownerIndex !in window && sharesHeading(ownerIndex)) window + ownerIndex else window
    }

    private fun retire(
        index: Int,
        spare: ArrayDeque<ShellPage>,
    ) {
        val page = pages.remove(index)!!
        page.setActive(false)
        removeView(page.view)
        // A heading still on screen (or fading out) must not be rebound for another page.
        if (!chrome.isShowing(page)) spare += page
    }

    private fun populate(rebind: Boolean = false) {
        val adapter = adapter
        val wanted = wantedIndices(rebind)
        val spare = ArrayDeque<ShellPage>()
        pages.keys.filter { it !in wanted }.forEach { retire(it, spare) }
        for (index in wanted) {
            val existing = pages[index]
            if (existing != null) {
                if (rebind) adapter!!.bind(existing, index)
                continue
            }
            val page = spare.removeFirstOrNull() ?: adapter!!.create(context)
            page.fixedChrome?.let { if (it.parent === page.view) (page.view as ViewGroup).removeView(it) }
            viewport.applyTo(page)
            adapter!!.bind(page, index)
            pages[index] = page
            addView(page.view, 0) // under the fixed heading, which stays the last child
            // At its place right away (a reused page still sits where it was); the next layout sizes it.
            page.view.offsetLeftAndRight(index * pageWidth - pageScroll - page.view.left)
        }
    }

    private fun indexOf(page: ShellPage?): Int? = page?.let { p -> pages.entries.firstOrNull { it.value === p }?.key }

    private fun keyAt(index: Int): Any? = adapter?.takeIf { index in 0 until it.count }?.chromeKey(index)

    private fun sharesHeading(index: Int): Boolean {
        val key = keyAt(index)
        return chrome.view != null && key != null && key == keyAt(currentIndex) && key == chrome.key
    }

    private fun updateActive(animateChrome: Boolean = false) {
        updateChrome(animateChrome)
        invalidate()
        pages.forEach { (index, page) -> if (!(shown && index == currentIndex)) page.setActive(false) }
        if (shown) pages[currentIndex]?.setActive(true)
    }

    /**
     * Same heading as on screen: the shown view stays exactly as it is (not swapped, rebound or faded); only its
     * position text follows ([Adapter.bindChrome]). Otherwise the current page's own heading goes up: crossfaded in
     * place when the user paged to another computer, at once for data changes or without animations.
     */
    private fun updateChrome(animate: Boolean) {
        val adapter = adapter
        val page = pages[currentIndex]
        val key = page?.let { keyAt(currentIndex) }
        val owner = chrome.owner
        val ownerIndex = indexOf(owner)
        if (ownerIndex != null && chrome.showsOwn() && sharesHeading(ownerIndex)) {
            chrome.keep(key)
            owner?.let { adapter?.bindChrome(it, currentIndex) }
            return
        }
        page?.let { adapter?.bindChrome(it, currentIndex) }
        val changed = key != null && chrome.key != null && key != chrome.key
        val crossfade = animate && changed && shown && ValueAnimator.areAnimatorsEnabled()
        chrome.show(page, key, crossfade)
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val childW = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val childH = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        pages.values.forEach { it.view.measure(childW, childH) }
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        val w = r - l
        pages.forEach { (index, page) ->
            val left = index * w - pageScroll
            page.view.layout(left, 0, left + w, b - t)
        }
        if (changed && settle == null && mode != Mode.HORIZONTAL) scrollPages(currentIndex * w)
    }

    /** Moves every page by the change; the pager and its heading stay put. */
    private fun scrollPages(x: Int) {
        val delta = x - pageScroll
        if (delta == 0) return
        pageScroll = x
        pages.values.forEach { it.view.offsetLeftAndRight(-delta) }
        invalidate() // the arrows fade with the scroll
        // What a real scroll reports: accessibility's TYPE_VIEW_SCROLLED and scroll listeners (the view stays at 0).
        onScrollChanged(x, 0, x - delta, 0)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        arrows.draw(canvas, this, count)
    }

    /** Sees every event, also when a page disallowed intercepting: the gesture's end always clears its state. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            arrowGesture = count > 1 && arrowHit(event.x, event.y) != 0 && isIdle
            arrowDirection = arrowHit(event.x, event.y)
        }
        if (arrowGesture) return handleArrow(event)
        val handled = super.dispatchTouchEvent(event)
        val end = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (end && touching) {
            touching = false
            if (mode == Mode.DROPPED) endTracking()
            notifyIfIdle()
        }
        return handled
    }

    private fun handleArrow(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP && mode == Mode.NONE) {
            val direction = arrowDirection
            val target = currentIndex + direction
            val tap = hypot(event.x - downX, event.y - downY) <= slop &&
                arrowHit(event.x, event.y) == direction
            touching = false
            endTracking()
            arrowGesture = false
            if (tap && target in 0 until count) {
                settleTo(target, userChange = true)
            } else {
                notifyIfIdle()
            }
            return true
        }
        onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            arrowGesture = false
        }
        return true
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (cancelingChild) return false
        track(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startGesture(event)
                // A finger landing during the settle catches the page where it is and drags it from there.
                val running = settle
                if (running != null) {
                    settle = null
                    mode = Mode.HORIZONTAL
                    caught = true
                    running.cancel()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> drop()
            MotionEvent.ACTION_MOVE -> if (mode == Mode.NONE) decide(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                endTracking()
            }
        }
        return mode != Mode.NONE
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (cancelingChild) return true
        if (event.actionMasked != MotionEvent.ACTION_DOWN) track(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                track(event)
                // Already caught from a settle by onInterceptTouchEvent: keep dragging from there.
                if (mode != Mode.HORIZONTAL) startGesture(event)
            }
            MotionEvent.ACTION_POINTER_DOWN -> drop()
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NONE) decide(event)
                if (mode == Mode.HORIZONTAL) drag(event.x)
                if (mode == Mode.VERTICAL) onDownDrag?.invoke((event.rawY - verticalRawY).coerceAtLeast(0f))
            }
            MotionEvent.ACTION_UP -> {
                touching = false
                release(event)
            }
            MotionEvent.ACTION_CANCEL -> {
                touching = false
                val wasHorizontal = mode == Mode.HORIZONTAL
                val wasVertical = mode == Mode.VERTICAL
                endTracking()
                if (wasVertical) onDownDragCancelled()
                if (wasHorizontal) settleTo(currentIndex, userChange = false) else notifyIfIdle()
            }
        }
        return true
    }

    private fun arrowHit(x: Float, y: Float): Int {
        if (abs(y - height / 2f) > ARROW_TARGET / 2) return 0
        return when {
            x >= ARROW_EDGE && x <= ARROW_EDGE + ARROW_TARGET -> -1
            x >= width - ARROW_EDGE - ARROW_TARGET && x <= width - ARROW_EDGE -> 1
            else -> 0
        }
    }

    private fun startGesture(event: MotionEvent) {
        downX = event.x
        downY = event.y
        downRawY = event.rawY
        dragStartScroll = pageScroll
        mode = Mode.NONE
        touching = true
        caught = false
    }

    private fun decide(event: MotionEvent) {
        val dx = event.x - downX
        val dy = event.y - downY
        if (hypot(dx, dy) <= slop) return
        mode =
            when {
                abs(dx) > abs(dy) -> Mode.HORIZONTAL
                dy > 0 && onSwipeDown != null -> Mode.VERTICAL
                else -> Mode.DROPPED
            }
        if (mode == Mode.VERTICAL) verticalRawY = event.rawY
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun drop() {
        if (mode == Mode.HORIZONTAL) settleTo(currentIndex, userChange = false)
        val wasVertical = mode == Mode.VERTICAL
        mode = Mode.DROPPED
        if (wasVertical) onDownDragCancelled()
    }

    private fun drag(x: Float) {
        val base = currentIndex * pageWidth
        var offset = dragStartScroll - base + (downX - x)
        val atStart = currentIndex == 0 && offset < 0
        val atEnd = currentIndex >= count - 1 && offset > 0
        if (atStart || atEnd) offset /= EDGE_RESISTANCE
        offset = offset.coerceIn(-pageWidth.toFloat(), pageWidth.toFloat())
        scrollPages(base + offset.roundToInt())
    }

    private fun release(event: MotionEvent) {
        val tracker = velocity
        tracker?.computeCurrentVelocity(MILLIS_PER_SECOND)
        val vx = tracker?.xVelocity ?: 0f
        val vy = tracker?.yVelocity ?: 0f
        when (mode) {
            Mode.HORIZONTAL -> {
                // A tap that only caught the settle finishes it, never reverts the swipe the user just made.
                val tapped = caught && hypot(event.x - downX, event.y - downY) <= slop
                val target = if (tapped) currentIndex else releaseTarget(vx)
                endTracking()
                settleTo(target, userChange = target != currentIndex)
            }
            Mode.VERTICAL -> {
                val dy = downDragBase() + event.rawY - downRawY
                releaseVelocityY = vy
                endTracking()
                // Far enough or flung down; a flick back up keeps the page.
                val done = vy > -minFling && (dy > height / DOWN_FRACTION || (vy > minFling && dy > slop))
                if (done) onSwipeDown?.invoke() else onDownDragCancelled()
                notifyIfIdle()
            }
            else -> {
                endTracking()
                notifyIfIdle()
            }
        }
    }

    /** Past a third of the width, or flung the same way fast enough: the next page that way; else this one. */
    private fun releaseTarget(vx: Float): Int {
        val offset = pageScroll - currentIndex * pageWidth
        val target =
            when {
                offset > pageWidth / PAGE_FRACTION || (vx < -minFling && offset > 0) -> currentIndex + 1
                offset < -pageWidth / PAGE_FRACTION || (vx > minFling && offset < 0) -> currentIndex - 1
                else -> currentIndex
            }
        return target.coerceIn(0, maxOf(count - 1, 0))
    }

    private fun settleTo(
        target: Int,
        userChange: Boolean,
    ) {
        finishSettle()
        if (target != currentIndex) {
            currentIndex = target
            populate()
            updateActive(animateChrome = userChange)
        }
        val to = currentIndex * pageWidth
        val from = pageScroll
        if (userChange) onPageSelected(currentIndex)
        if (from == to) {
            notifyIfIdle()
            return
        }
        val duration = (SETTLE_MAX_MS * abs(to - from) / pageWidth.toFloat()).toLong().coerceIn(
            SETTLE_MIN_MS,
            SETTLE_MAX_MS,
        )
        val animator = ValueAnimator.ofInt(from, to)
        animator.duration = duration
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener { scrollPages(it.animatedValue as Int) }
        animator.addListener(
            object : AnimatorListenerAdapter() {
                private var canceled = false

                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (settle !== animation) return
                    settle = null
                    if (!canceled) scrollPages(to)
                    notifyIfIdle()
                }
            },
        )
        settle = animator
        animator.start()
    }

    /** Ends a running settle at its target (hidden pager, programmatic jump). */
    private fun finishSettle() {
        val animator = settle ?: return
        animator.end()
        settle = null
    }

    /** Cancels a child target without letting the synthetic event replace the pager's own tracking. */
    private fun cancelChildTouch() {
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        cancelingChild = true
        try {
            super.dispatchTouchEvent(cancel)
        } finally {
            cancelingChild = false
            cancel.recycle()
        }
        arrowGesture = false
    }

    private fun abortGesture() {
        if (mode == Mode.HORIZONTAL) scrollPages(currentIndex * pageWidth)
        val wasVertical = mode == Mode.VERTICAL
        endTracking()
        if (touching) mode = Mode.DROPPED
        if (wasVertical) onDownDragCancelled()
    }

    private fun track(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            velocity?.clear()
        }
        val tracker = velocity ?: VelocityTracker.obtain().also { velocity = it }
        // Screen coordinates: a pager moved with the finger (#73) must not slow its own swipe down.
        val onScreen = MotionEvent.obtain(event)
        onScreen.setLocation(event.rawX, event.rawY)
        tracker.addMovement(onScreen)
        onScreen.recycle()
    }

    private fun endTracking() {
        mode = Mode.NONE
        velocity?.recycle()
        velocity = null
    }

    private fun notifyIfIdle() {
        if (isIdle) onSettled()
    }

    override fun onDetachedFromWindow() {
        finishSettle()
        chrome.finishFade()
        abortGesture()
        super.onDetachedFromWindow()
    }

    override fun getAccessibilityClassName(): CharSequence = SwipePager::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val hint = when {
            count <= 1 -> null
            currentIndex == 0 -> R.string.pager_has_next
            currentIndex == count - 1 -> R.string.pager_has_previous
            else -> R.string.pager_has_both
        }
        if (hint != null) {
            info.contentDescription = listOfNotNull(info.contentDescription, context.getString(hint)).joinToString("，")
        }
        info.isScrollable = count > 1
        if (currentIndex < count - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (currentIndex > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        extraAction?.let { info.addAction(it) }
    }

    override fun performAccessibilityAction(
        action: Int,
        arguments: Bundle?,
    ): Boolean = navigationEnabled && navigateAccessibility(action, arguments)

    private fun navigateAccessibility(action: Int, arguments: Bundle?): Boolean {
        val target =
            when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> currentIndex + 1
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> currentIndex - 1
                else -> null
            }
        if (target == null) return runExtra(action) || super.performAccessibilityAction(action, arguments)
        val possible = target in 0 until count
        if (possible) {
            jumpTo(target, animateChrome = true)
            onPageSelected(currentIndex)
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED)
        }
        return possible
    }

    private fun runExtra(action: Int): Boolean {
        val run = extraRun?.takeIf { action == extraAction?.id } ?: return false
        run()
        return true
    }

    private companion object {
        const val ARROW_EDGE = 8f
        const val ARROW_TARGET = 64f
        const val SIZE_FALLBACK = 480
        const val PAGE_FRACTION = 3
        const val DOWN_FRACTION = 4
        const val EDGE_RESISTANCE = 3f
        const val MIN_FLING_PX_PER_S = 400
        const val MILLIS_PER_SECOND = 1000
        const val SETTLE_MAX_MS = 250L
        const val SETTLE_MIN_MS = 80L
    }
}
