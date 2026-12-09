package dev.codyncspot.ui.avatar

import android.content.Context
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.data.SystemClock
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.ui.common.BotAvatar
import kotlin.math.min

/** Drawable bot/group with a single, visibility-gated 20 fps loop; off by default. */
@Suppress("TooManyFunctions") // View lifecycle overrides plus the three shared BotAvatar operations.
open class BotAvatarView(
    context: Context,
    private val clock: Clock = SystemClock,
    private val memberResolver: MemberResolver = MemberResolver { null },
) : View(context), BotAvatar {
    override val view: View get() = this
    private val renderer = AvatarRenderer(context)
    private val motion = AvatarMotion()
    private val visibleRect = Rect()
    private var sizePx = 100
    private var ready = false
    private var frameSeconds = 0.0
    internal var snapshotMillis: Long? = null
    internal var framePending = false
        private set
    internal var resolvedMemberCount = 0
        private set
    internal var displayShape = AvatarShape.BLOB
        private set

    private val frame = Runnable {
        framePending = false
        refreshPolicy()
        if (motion.allowed) {
            if (motion.due(android.os.SystemClock.uptimeMillis())) {
                frameSeconds = clock.nowMillis().mod(HOUR_MILLIS) / MILLIS_PER_SECOND
                invalidate()
            }
            schedule()
        }
    }
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        reconcile()
        true
    }
    private val scaleObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshScale()
            reconcile()
            invalidate()
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        refreshScale()
        ready = true
    }

    override fun bind(bot: BotSummary) {
        val members = if (bot.isGroup) {
            bot.members.distinct().filter { it != bot.key.botId }.map { id ->
                val key = BotKey(bot.key.host, id)
                memberResolver.resolve(key)?.takeIf { it.key == key }
            }
        } else {
            emptyList()
        }
        resolvedMemberCount = members.count { it != null }
        val roster = if (resolvedMemberCount == 0) emptyList() else members.map { it ?: bot.copy(isGroup = false) }
        renderer.bind(bot, roster)
        displayShape = bot.shape
        motion.mood = if (renderer.moving) AvatarMood.WORKING else AvatarMood.IDLE
        contentDescription = context.getString(
            R.string.avatar_description, bot.name, context.statusText(bot.status), context.dotText(bot.dot),
        )
        reconcile()
        invalidate()
    }

    /** Shell-only opt-in; no shared BotAvatar API or status change. */
    internal fun setWaiting(waiting: Boolean) {
        renderer.waiting = waiting
        motion.mood = if (renderer.moving) AvatarMood.WORKING else AvatarMood.IDLE
        reconcile()
        invalidate()
    }

    override fun setAnimating(on: Boolean) {
        motion.active = on
        reconcile()
        invalidate()
    }

    override fun setSizePx(px: Int) {
        require(px > 0)
        sizePx = px
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(resolveSize(sizePx, widthMeasureSpec), resolveSize(sizePx, heightMeasureSpec))

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val save = canvas.save()
        canvas.translate((width - size) / 2, (height - size) / 2)
        val fixed = snapshotMillis
        val seconds = if (fixed == null) frameSeconds else fixed.mod(HOUR_MILLIS) / MILLIS_PER_SECOND
        renderer.draw(canvas, size, seconds, fixed != null || motion.allowed)
        canvas.restoreToCount(save)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        motion.attached = true
        refreshScale()
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            scaleObserver,
        )
        viewTreeObserver.addOnPreDrawListener(preDraw)
        reconcile()
    }

    override fun onDetachedFromWindow() {
        motion.attached = false
        cancelFrame()
        context.contentResolver.unregisterContentObserver(scaleObserver)
        if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(preDraw)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (ready) reconcile()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (ready) reconcile()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (ready) reconcile()
    }

    private fun refreshPolicy() {
        motion.visible = isShown && width > 0 && height > 0 && getGlobalVisibleRect(visibleRect)
        motion.foreground = windowVisibility == VISIBLE && hasWindowFocus()
    }

    private fun refreshScale() {
        motion.scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    private fun reconcile() {
        refreshPolicy()
        if (motion.allowed) schedule() else cancelFrame()
    }

    private fun schedule() {
        if (!framePending) {
            framePending = true
            postDelayed(frame, AvatarMotion.FRAME_MILLIS)
        }
    }

    private fun cancelFrame() {
        removeCallbacks(frame)
        framePending = false
    }

    private companion object {
        const val HOUR_MILLIS = 3_600_000L
        const val MILLIS_PER_SECOND = 1000.0
    }
}
