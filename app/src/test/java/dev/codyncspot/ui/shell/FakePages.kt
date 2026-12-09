package dev.codyncspot.ui.shell

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.codyncspot.R
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewPage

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
    private val painter = FakePainter(context)

    init {
        setWillNotDraw(false)
    }

    override fun bind(page: OverviewPage) {
        this.page = page
        name = "o:${page.host.host.name}:${page.pageInHost}"
        binds++
        contentDescription = page.host.host.name
        invalidate()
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
        page?.let { onHostLongPressed(it.host.host.id) }
    }

    override fun onDraw(canvas: Canvas) {
        val page = page ?: return
        val v = viewport
        val cx = width / 2f
        val cy = height / 2f
        painter.title(canvas, page.host.host.name, cx, cy - TITLE_Y)
        if (page.bots.isEmpty()) painter.label(canvas, "（沒有 bot）", cx, cy)
        page.bots.forEachIndexed { i, bot ->
            val (cx, cy) = cellCenter(i)
            painter.bot(canvas, bot, cx, cy - NAME_GAP, AVATAR_R)
            painter.label(canvas, bot.name, cx, cy + AVATAR_R + NAME_GAP)
        }
        painter.stand(canvas, "替身總覽頁", cx, v.contentBottom - STAND_GAP)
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
        val cx = width / 2f
        val cy = height / 2f
        painter.bot(canvas, bot, cx, cy - BOT_UP, BOT_R)
        painter.title(canvas, bot.name, cx, cy + BOT_R)
        painter.label(canvas, host?.host?.name.orEmpty(), cx, cy + BOT_R + HOST_GAP)
        painter.stand(canvas, "替身 bot 頁", cx, viewport.contentBottom - STAND_GAP)
    }

    private companion object {
        const val BOT_UP = 40f
        const val BOT_R = 110f
        const val HOST_GAP = 44f
        const val STAND_GAP = 8f
    }
}

/** Plain shapes and words, so a stand-in can't be mistaken for #16's characters. */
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
    ) = draw(canvas, value.take(TITLE_CHARS), cx, baseline, TITLE_SP, ink)

    fun label(
        canvas: Canvas,
        value: String,
        cx: Float,
        baseline: Float,
    ) = draw(canvas, value.take(LABEL_CHARS), cx, baseline, LABEL_SP, ink)

    fun stand(
        canvas: Canvas,
        value: String,
        cx: Float,
        baseline: Float,
    ) = draw(canvas, value, cx, baseline, STAND_SP, dim)

    @Suppress("LongParameterList") // One drawing call: canvas, words, place, size, colour.
    private fun draw(
        canvas: Canvas,
        value: String,
        cx: Float,
        baseline: Float,
        sp: Float,
        color: Int,
    ) {
        text.color = color
        text.textSize = sp * scaled
        canvas.drawText(value, cx, baseline, text)
    }

    private companion object {
        const val TITLE_SP = 24f
        const val LABEL_SP = 20f
        const val STAND_SP = 14f
        const val TITLE_CHARS = 10
        const val LABEL_CHARS = 6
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
