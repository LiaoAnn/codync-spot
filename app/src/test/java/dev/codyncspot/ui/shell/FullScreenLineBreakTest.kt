package dev.codyncspot.ui.shell

import android.view.View
import android.widget.TextView
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.PairingState
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #83: the full screens' titles and help never end on a lone character or two ("准。", "置。"), never split a word
 * ("電／腦") and keep a short clause ("再到電腦上核准。") on one line, at the normal and the 1.3 font scale and every
 * burn-in offset.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FullScreenLineBreakTest {
    @After fun normalFont() = RuntimeEnvironment.setFontScale(1f)

    private val screens: List<ShellScreen> =
        listOf(
            ShellScreen.Unpaired,
            ShellScreen.Forget(SpotFixtures.mine),
            ShellScreen.Forget(SpotFixtures.longHost),
            ShellScreen.Pairing(PairingState.Contacting(SpotFixtures.longHost.name)),
            ShellScreen.Pairing(PairingState.AwaitingApproval(SpotFixtures.longHost.name, "482913")),
            ShellScreen.Pairing(PairingState.Paired(SpotFixtures.longHost.name)),
        ) + SpotFixtures.pairingStates.filterNot { it == PairingState.Idle }.map { ShellScreen.Pairing(it) }

    private fun laidOut(
        screen: ShellScreen,
        dx: Int,
        dy: Int,
    ) = FullScreenStateView(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW }).apply {
        show(screen)
        setCircle(240f - dx, 240f - dy, 240f)
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        measure(spec, spec)
        layout(0, 0, 480, 480)
    }

    @Test fun noLoneLastLineAndNoSplitWordOnAnyFullScreen() {
        val texts = mutableListOf<Pair<String, List<String>>>()
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for ((screen, offset) in screens.flatMap { s -> OFFSETS.map { s to it } }) {
                val v = laidOut(screen, offset.first, offset.second)
                listOf(v.title, v.message).filter { it.visibility == View.VISIBLE }.forEach {
                    texts += "$screen font $scale $offset" to lines(it)
                }
            }
        }
        assertTrue("some text must wrap, or the check proves nothing", texts.any { it.second.size > 1 })
        val report =
            texts.flatMap { (where, lines) ->
                problemsIn(lines).map { "$it — $where: ${lines.joinToString("／")}" }
            }.distinct()
        assertTrue(report.joinToString("\n", "${report.size} problems:\n"), report.isEmpty())
    }

    @Test fun screenReadersGetTheWordsWithoutJoiners() {
        for (screen in screens) {
            val v = laidOut(screen, 0, 0)
            val pane = v.accessibilityPaneTitle.toString()
            assertTrue("$screen pane title '$pane'", WordKeeper.JOINER !in pane)
            assertTrue("$screen pane title is the title", pane == WordKeeper.plain(v.title.text))
            val description = v.title.contentDescription?.toString().orEmpty()
            assertTrue("$screen title description '$description'", WordKeeper.JOINER !in description)
        }
        val unpaired = laidOut(ShellScreen.Unpaired, 0, 0)
        assertTrue(WordKeeper.plain(unpaired.message.text).contains("codync-host\u00A0pair"))
    }

    /** The lines as the reader sees them: invisible format characters (word joiners) removed. */
    private fun lines(text: TextView): List<String> {
        val layout = checkNotNull(text.layout) { "'${text.text}' not laid out" }
        val all = text.text.toString()
        return (0 until layout.lineCount).map {
            visible(all.substring(layout.getLineStart(it), layout.getLineEnd(it)))
        }
    }

    private fun problemsIn(lines: List<String>): List<String> {
        if (lines.size < 2) return emptyList()
        val problems = mutableListOf<String>()
        val last = lines.last().count { !it.isWhitespace() }
        if (last < MIN_LAST_LINE) problems += "last line has $last characters"
        for ((above, below) in lines.zipWithNext()) {
            val joined = above + below
            val cut = above.length
            WORDS.filter { word -> occurrences(joined, word).any { it < cut && cut < it + word.length } }
                .forEach { problems += "'$it' split across lines" }
            shortClauseAround(joined, cut)?.let { problems += "short clause '$it' split across lines" }
        }
        return problems
    }

    /** A clause of at most [SHORT_CLAUSE] characters (its punctuation included) that [cut] falls inside, if any. */
    private fun shortClauseAround(
        text: String,
        cut: Int,
    ): String? {
        val outside = cut == 0 || cut >= text.length
        if (outside || text[cut - 1] in CLAUSE_ENDS || text[cut - 1].isWhitespace()) return null
        val start = (cut - 1 downTo 0).firstOrNull { text[it] in CLAUSE_ENDS }?.plus(1) ?: 0
        val end = (cut until text.length).firstOrNull { text[it] in CLAUSE_ENDS }?.plus(1) ?: text.length
        val clause = text.substring(start, end).trim()
        return clause.takeIf { it.count { c -> !c.isWhitespace() } <= SHORT_CLAUSE }
    }

    private fun occurrences(
        text: String,
        word: String,
    ) = generateSequence(text.indexOf(word).takeIf { it >= 0 }) { text.indexOf(word, it + 1).takeIf { i -> i >= 0 } }

    private fun visible(s: String) = s.filterNot { Character.getType(it) == Character.FORMAT.toInt() }

    private companion object {
        const val MIN_LAST_LINE = 4
        const val SHORT_CLAUSE = 8
        const val CLAUSE_ENDS = "，。、；：！？"
        val OFFSETS = listOf(-4, 0, 4).flatMap { dx -> listOf(-4, 0, 4).map { dx to it } }

        /** Words of the full screens' titles and help that must never be broken between two lines. */
        val WORDS =
            listOf(
                "電腦", "核准", "配對", "連結", "帳號", "裝置", "資料", "撤銷", "網路", "數字", "確認", "執行",
                "重新", "分鐘", "版本", "加入", "沒有", "忘記", "移除", "清除", "開啟", "更新", "產生", "過期",
                "拒絕", "開放", "連線", "相容", "無效", "嘗試", "聯絡", "核對", "顯示", "總覽", "開發機", "這台",
                "一台", "不用", "同一", "codync-host\u00A0pair", "codync-host", "Tailscale", "Codync", "Spot", "adb",
                "pair", "bot",
            )
    }
}
