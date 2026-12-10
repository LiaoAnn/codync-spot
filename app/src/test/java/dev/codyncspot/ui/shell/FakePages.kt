package dev.codyncspot.ui.shell

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import dev.codyncspot.R
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.model.OverviewPage
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Stand-in pages for #22's tests and screenshots (#20 and #21 build the real ones; #18 wires them in and reshoots).
 * They follow the viewport the shell gives them, show only names (no status words), and say they are stand-ins.
 */
internal class FakeOverviewPage(
    context: Context,
    log: MutableList<String> = mutableListOf(),
) : RecordingPage(context, log),
    ShellOverviewPage {
    var page: OverviewPage? = null
        private set
    var binds = 0
        private set
    var hostActionLabel: CharSequence? = null
        private set
    var hostAction: (() -> Unit)? = null
        private set
    override var onBotTapped: (BotKey) -> Unit = {}
    override var onHostLongPressed: (HostId) -> Unit = {}
    private var gridPage: OverviewGridPage? = null
    private var scopeTitle: String? = null
    override var onHostSelectorRequested: (HostId?) -> Unit = {}
    private val painter = FakePainter(context)

    init {
        setWillNotDraw(false)
    }

    override fun bind(page: OverviewPage) {
        gridPage = null
        scopeTitle = null
        this.page = page
        name = "o:${page.host.host.name}:${page.pageInHost}"
        binds++
        contentDescription = page.host.host.name
        invalidate()
    }

    override fun bind(page: OverviewGridPage, health: HostHealthSummary) {
        val host = health.hosts.firstOrNull() ?: return
        bind(OverviewPage(host, page.slots.filterNotNull().map { it.bot }, 0, 1))
        gridPage = page
        scopeTitle = when (val scope = page.scope) {
            HostFilter.All -> context.getString(R.string.selector_all)
            is HostFilter.Single -> health.hosts.first { it.host.id == scope.hostId }.host.name
        }
        contentDescription = scopeTitle
    }

    override fun setHostAccessibilityAction(
        label: CharSequence,
        action: (() -> Unit)?,
    ) {
        hostActionLabel = label
        hostAction = action
    }

    /** Bot [i] (0..3) sits in a 2x2 grid around the page's own centre (its nominal anchor; the shell moves it). */
    fun cellCenter(i: Int): Pair<Float, Float> {
        val cx = width / 2f
        val cy = height / 2f
        return (cx + if (i % 2 == 0) -CELL_X else CELL_X) to (cy + if (i < 2) -CELL_Y_UP else CELL_Y_DOWN)
    }

    override fun onTap(
        x: Float,
        y: Float,
    ) {
        super.onTap(x, y)
        if (gridPage != null && y < 100f) {
            onHostSelectorRequested(null)
            return
        }
        val bots = page?.bots ?: return
        bots.indices.firstOrNull { i ->
            val (cx, cy) = cellCenter(i)
            x in cx - CELL_X..cx + CELL_X && y in cy - CELL_Y_UP..cy + CELL_Y_UP
        }?.let { onBotTapped(bots[it].key) }
    }

    override fun onHold(
        x: Float,
        y: Float,
    ) {
        super.onHold(x, y)
        if (gridPage != null) return
        page?.let { onHostLongPressed(it.host.host.id) }
    }

    override fun onDraw(canvas: Canvas) {
        val page = page ?: return
        val v = burnInSafe(viewport)
        val cx = width / 2f
        val cy = height / 2f
        painter.title(canvas, scopeTitle ?: page.host.host.name, cx, cy - TITLE_Y, v)
        if (page.bots.isEmpty()) painter.label(canvas, "（沒有 bot）", cx, cy, v)
        page.bots.forEachIndexed { i, bot ->
            val (cx, cy) = cellCenter(i)
            painter.bot(canvas, bot, cx, cy - NAME_GAP, AVATAR_R)
            painter.label(canvas, bot.name, cx, cy + AVATAR_R + NAME_GAP, v)
        }
        painter.stand(canvas, "替身總覽頁", cx, v.contentBottom - STAND_GAP, v)
    }

    companion object {
        const val CELL_X = 85f
        const val CELL_Y_UP = 70f
        const val CELL_Y_DOWN = 85f
        const val TITLE_Y = 175f
        const val AVATAR_R = 40f
        const val NAME_GAP = 12f
        const val STAND_GAP = 8f
    }
}

internal class FakeBotPage(
    context: Context,
    log: MutableList<String> = mutableListOf(),
) : RecordingPage(context, log),
    ShellBotPage {
    var bot: BotSummary? = null
        private set
    var host: HostSnapshot? = null
        private set
    private val painter = FakePainter(context)

    init {
        setWillNotDraw(false)
    }

    override fun bind(
        bot: BotSummary,
        host: HostSnapshot,
    ) {
        this.bot = bot
        this.host = host
        name = "b:${bot.key.botId}"
        contentDescription = bot.name
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bot = bot ?: return
        val v = burnInSafe(viewport)
        val cx = width / 2f
        val cy = height / 2f
        painter.bot(canvas, bot, cx, cy - BOT_UP, BOT_R)
        painter.title(canvas, bot.name, cx, cy + BOT_R, v)
        painter.label(canvas, host?.host?.name.orEmpty(), cx, cy + BOT_R + HOST_GAP, v)
        painter.stand(canvas, "替身 bot 頁", cx, v.contentBottom - STAND_GAP, v)
    }

    private companion object {
        const val BOT_UP = 40f
        const val BOT_R = 110f
        const val HOST_GAP = 44f
        const val STAND_GAP = 8f
    }
}

/**
 * The circle a stand-in's words fit at every burn-in offset (#56): the page's own centre (its nominal anchor, which the
 * shell's shift moves on screen) with the radius less the largest diagonal shift. Fitting against it rather than the
 * moved circle keeps the words, and how far a name is cut, the same at every offset, so the shift really moves them.
 */
private fun View.burnInSafe(viewport: RoundViewport) =
    RoundViewport(
        width / 2f,
        height / 2f,
        viewport.radius - BurnIn.MAX_PX * sqrt(2f),
        viewport.contentBottom,
    )

/**
 * Plain shapes and words, so a stand-in can't be mistaken for #16's characters. Words stay at their nominal place and
 * keep their whole box inside the given circle: names too wide for their chord end in an ellipsis, and the stand-in
 * label rises only as far as it must.
 */
private class FakePainter(
    context: Context,
) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getColor(R.color.spot_text)
            textAlign = Paint.Align.CENTER
        }
    private val dim = context.getColor(R.color.spot_text_secondary)
    private val ink = context.getColor(R.color.spot_text)
    private val scaled = context.resources.displayMetrics.scaledDensity

    fun bot(
        canvas: Canvas,
        bot: BotSummary,
        cx: Float,
        cy: Float,
        r: Float,
    ) {
        val level = 0x50 + bot.color.ordinal * 0x0C
        fill.color = Color.rgb(level, level, level)
        canvas.drawCircle(cx, cy, r, fill)
        text.color = ink
        text.textSize = r
        canvas.drawText(bot.name.take(1), cx, cy - (text.descent() + text.ascent()) / 2, text)
    }

    fun title(
        canvas: Canvas,
        value: String,
        cx: Float,
        baseline: Float,
        circle: RoundViewport,
    ) {
        style(TITLE_SP, ink)
        canvas.drawText(shorten(value.take(TITLE_CHARS), cx, baseline, circle), cx, baseline, text)
    }

    fun label(
        canvas: Canvas,
        value: String,
        cx: Float,
        baseline: Float,
        circle: RoundViewport,
    ) {
        style(LABEL_SP, ink)
        canvas.drawText(shorten(value.take(LABEL_CHARS), cx, baseline, circle), cx, baseline, text)
    }

    fun stand(
        canvas: Canvas,
        value: String,
        cx: Float,
        baseline: Float,
        circle: RoundViewport,
    ) {
        style(STAND_SP, dim)
        val width = text.measureText(value)
        var y = baseline
        while (y > circle.centerY && !fits(width, cx, y, circle)) y--
        canvas.drawText(value, cx, y, text)
    }

    private fun style(
        sp: Float,
        color: Int,
    ) {
        text.color = color
        text.textSize = sp * scaled
    }

    /** [value], or its longest prefix plus an ellipsis, whose box fits; an ellipsis alone if nothing does. */
    private fun shorten(
        value: String,
        cx: Float,
        baseline: Float,
        circle: RoundViewport,
    ): String =
        if (value.isEmpty()) {
            value
        } else {
            (value.length downTo 1)
                .asSequence()
                .map { if (it == value.length) value else value.take(it) + ELLIPSIS }
                .firstOrNull { fits(text.measureText(it), cx, baseline, circle) }
                ?: ELLIPSIS
        }

    /** The text box (advance width × the font's top..bottom) has all four corners inside [circle], less [AA_PX]. */
    private fun fits(
        width: Float,
        cx: Float,
        baseline: Float,
        circle: RoundViewport,
    ): Boolean {
        val metrics = text.fontMetrics
        val r = circle.radius - AA_PX
        val dx = abs(cx - circle.centerX) + width / 2
        return listOf(baseline + metrics.top, baseline + metrics.bottom).all { y ->
            val dy = y - circle.centerY
            dx * dx + dy * dy <= r * r
        }
    }

    private companion object {
        const val TITLE_SP = 24f
        const val LABEL_SP = 20f
        const val STAND_SP = 14f
        const val TITLE_CHARS = 10
        const val LABEL_CHARS = 6
        const val ELLIPSIS = "…"

        /** Antialiased edge pixels can have their centre about half a pixel past the box; one pixel is conservative. */
        const val AA_PX = 1f
    }
}

/** A fake [ShellScheduler]: time moves only when the test says. */
internal class FakeScheduler(
    var now: Long = 1_000_000L,
) : ShellScheduler {
    private val tasks = mutableListOf<Pair<Long, Runnable>>()
    val pending: Int get() = tasks.size

    override fun nowMonotonicMillis(): Long = now

    override fun postDelayed(
        delayMillis: Long,
        task: Runnable,
    ) {
        tasks += (now + delayMillis) to task
    }

    override fun remove(task: Runnable) {
        tasks.removeAll { it.second === task }
    }

    fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            val next = tasks.minByOrNull { it.first }?.takeIf { it.first <= end } ?: break
            tasks.remove(next)
            now = next.first
            next.second.run()
        }
        now = end
    }
}
