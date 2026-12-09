package dev.codyncspot.ui.avatar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AvatarScreenshotTest {
    private val context = RuntimeEnvironment.getApplication()
    private val base = SpotFixtures.mineBots.first().copy(lead = false)

    private fun frame(title: String): FrameLayout = FrameLayout(context).apply {
        setBackgroundColor(context.getColor(R.color.spot_background))
        addView(
            words(title),
            FrameLayout.LayoutParams(340, 40).apply {
                leftMargin = 70
                topMargin = 35
            },
        )
    }

    private fun words(value: String): TextView = TextView(context).apply {
        text = value
        textSize = 20f
        gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.spot_text))
    }

    private fun FrameLayout.put(view: View, x: Int, y: Int, w: Int, h: Int = w) {
        addView(
            view,
            FrameLayout.LayoutParams(w, h).apply {
                leftMargin = x
                topMargin = y
            },
        )
    }

    private fun avatar(bot: BotSummary, millis: Long = 400): BotAvatarView =
        BotAvatarView(context, Clock { millis }).apply {
            bind(bot)
            snapshotMillis = millis
        }

    private fun characterLabel(bot: BotSummary): TextView = words(bot.name)

    @Test
    fun characterCaptionUsesBotNameWithoutVisibleStatus() {
        val bot = base.copy(name = "部署小幫手", status = BotStatus.FAILED)
        assertEquals(bot.name, characterLabel(bot).text.toString())
    }

    private fun single(
        name: String,
        title: String,
        status: BotStatus,
        millis: Long = 400,
        dot: BotDot? = null,
    ): Bitmap {
        val bot = base.copy(status = status, dot = dot)
        val root = frame("").apply { tag = title }
        root.put(avatar(bot, millis), 120, 100, 240)
        val label = characterLabel(bot)
        root.put(label, 100, 365, 280, 55)
        if (dot != null) {
            // The dot comes from the model (BotSummary.dot); the view never derives it from status.
            val textLeft = 240 - label.paint.measureText(bot.name) / 2
            root.put(BotDotView(context, 24).apply { bind(bot.dot) }, (textLeft - 36).toInt(), 380, 24)
        }
        return BitmapFactory.decodeFile(RoundShot.capture(root, name).path)
    }

    @Test fun largeStatesAndFixedFrameDifferences() {
        val idle = single("avatar-idle", "閒置", BotStatus.IDLE)
        val working0 = single("avatar-working-t0", "正在工作 · 0.4 秒", BotStatus.WORKING)
        val working1 = single("avatar-working-t1", "正在工作 · 2.0 秒", BotStatus.WORKING, 2000)
        val blink = single("avatar-working-blink", "正在工作 · 眨眼", BotStatus.WORKING, 4750)
        val needs0 = single("avatar-needs-you-t0", "需要你 · 0.4 秒", BotStatus.NEEDS_YOU)
        val needs1 = single("avatar-needs-you-t1", "需要你 · 1.0 秒", BotStatus.NEEDS_YOU, 1000)
        val failed = single("avatar-failed", "失敗 · 臉維持閒置、靠點點", BotStatus.FAILED, dot = BotDot.FAILED)
        assertTrue(difference(working0, working1) > 500)
        assertTrue(difference(working1, blink) > 500)
        assertTrue(difference(needs0, needs1) > 500)
        // Compare only the character box; the name and any model dot sit below it.
        assertEquals(0, difference(idle, failed))
        // Official failed face stays idle; failure is carried by the model-supplied dot only.
        val coral = context.getColor(R.color.spot_dot_failed)
        assertTrue(count(failed, coral) > 100)
        assertEquals(0, count(idle, coral))
    }

    private fun count(bitmap: Bitmap, color: Int): Int {
        var found = 0
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) if (bitmap.getPixel(x, y) == color) found++
        return found
    }

    private fun difference(a: Bitmap, b: Bitmap): Int {
        var changed = 0
        for (y in 100 until 340) for (x in 120 until 360) if (a.getPixel(x, y) != b.getPixel(x, y)) changed++
        return changed
    }

    @Test fun eightShapes() {
        val root = frame("8 種形狀")
        val points = listOf(
            180 to 120,
            300 to 120,
            110 to 235,
            240 to 235,
            370 to 235,
            140 to 350,
            240 to 350,
            340 to 350,
        )
        AvatarShape.entries.forEachIndexed { i, shape ->
            val (x, y) = points[i]
            root.put(avatar(base.copy(shape = shape)), x - 40, y - 40, 80)
            root.put(words(shape.wire).apply { textSize = 16f }, x - 55, y + 42, 110, 30)
        }
        RoundShot.capture(root, "avatar-shapes")
    }

    @Test fun elevenColors() {
        val root = frame("11 種顏色")
        AvatarColor.entries.forEachIndexed { i, color ->
            val row = if (i < 3) 0 else if (i < 7) 1 else 2
            val col = if (i < 3) i else if (i < 7) i - 3 else i - 7
            val x = if (row == 0) 140 + col * 100 else 90 + col * 100
            val y = 125 + row * 110
            root.put(avatar(base.copy(color = color)), x - 32, y - 32, 64)
            root.put(words(color.wire).apply { textSize = 16f }, x - 45, y + 32, 90, 30)
        }
        RoundShot.capture(root, "avatar-colors")
    }

    @Test fun smallAllStates() {
        val root = frame("100 px · 全部狀態")
        listOf(BotStatus.IDLE, BotStatus.WORKING, BotStatus.NEEDS_YOU, BotStatus.FAILED).forEachIndexed { i, status ->
            val x = 100 + i % 2 * 180
            val y = 100 + i / 2 * 170
            // Failed keeps the idle face (official); the model-supplied failed dot carries it.
            val bot = base.copy(status = status, dot = if (status == BotStatus.FAILED) BotDot.FAILED else null)
            root.put(avatar(bot), x, y, 100)
            val label = characterLabel(bot)
            root.put(label, x - 30, y + 105, 160, 40)
            if (bot.dot != null) {
                val textLeft = x + 50 - label.paint.measureText(bot.name) / 2
                root.put(BotDotView(context).apply { bind(bot.dot) }, (textLeft - 26).toInt(), y + 117, 16)
            }
        }
        val shot = BitmapFactory.decodeFile(RoundShot.capture(root, "avatar-small-all-states").path)
        assertTrue(count(shot, context.getColor(R.color.spot_dot_failed)) > 40)
    }

    @Test fun dots() {
        val root = frame("點點 · 16 / 24 px")
        val values = listOf(BotDot.NEEDS_YOU, BotDot.FAILED, BotDot.UNREAD, null)
        values.forEachIndexed { i, dot ->
            val y = 115 + i * 65
            root.put(BotDotView(context).apply { bind(dot) }, 145, y + 5, 16)
            root.put(BotDotView(context, 24).apply { bind(dot) }, 185, y, 24)
            root.put(words(context.dotText(dot)), 225, y - 5, 120, 35)
        }
        RoundShot.capture(root, "avatar-dots")
    }

    @Test fun twoThreeFourFiveMemberGroups() {
        val root = frame("群組 · 2 / 3 / 4 / 5 人")
        for (count in 2..5) {
            val members = SpotFixtures.mineBots.take(count)
            val group = base.copy(
                isGroup = true,
                members = members.map { it.key.botId },
                name = "群組",
                status = BotStatus.IDLE,
            )
            val groupView = GroupAvatarView(context, Clock { 400 }).apply {
                bind(group, members)
                snapshotMillis = 400
            }
            // Do not include the group's own id among its member ids.
            groupView.bind(group.copy(key = group.key.copy(botId = "group-$count")), members)
            val index = count - 2
            val x = 100 + index % 2 * 180
            val y = 95 + index / 2 * 170
            root.put(groupView, x - 15, y, 130)
            root.put(words("$count 人"), x - 20, y + 132, 140, 35)
        }
        RoundShot.capture(root, "avatar-group")
    }

    @Test fun unknownValuesAndFallback() {
        val root = frame("未知值 · 安全預設")
        val unknown = base.copy(
            shape = AvatarShape.fromWire("star"),
            color = AvatarColor.fromWire("pink"),
            status = BotStatus.fromWire("future-status", null),
        )
        root.put(avatar(unknown), 100, 120, 130)
        root.put(characterLabel(unknown), 85, 265, 180, 55)
        root.put(avatar(base.copy(isGroup = true, members = listOf("missing"))), 270, 145, 100)
        root.put(words("群組缺資料"), 250, 270, 160, 40)
        root.put(words("BLOB / BLUE"), 120, 340, 240, 40)
        RoundShot.capture(root, "avatar-unknown-values")
    }

    @Test fun labelsAtFontScaleOnePointThree() {
        RuntimeEnvironment.setFontScale(1.3f)
        val root = frame("機器人名稱 · 1.3 倍")
        SpotFixtures.mineBots.forEachIndexed { i, bot ->
            root.put(
                characterLabel(bot),
                90,
                100 + i * 55,
                300,
                50,
            )
        }
        RoundShot.capture(root, "avatar-labels-font-1.3")
    }
}
