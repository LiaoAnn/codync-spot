package dev.codyncspot.ui.shell

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class FullScreenStateViewTest {
    private var cancels = 0
    private var forgets = 0
    private var keeps = 0

    private fun view(screen: ShellScreen) =
        FullScreenStateView(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW }).apply {
            onCancel = { cancels++ }
            onConfirmForget = { forgets++ }
            onCancelForget = { keeps++ }
            show(screen)
        }

    private fun FullScreenStateView.laidOut(
        dx: Int = 0,
        dy: Int = 0,
    ): FullScreenStateView {
        setCircle(240f - dx, 240f - dy, 240f)
        val spec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        measure(spec, spec)
        layout(0, 0, 480, 480)
        return this
    }

    private val pairing = SpotFixtures.pairingStates.filterNot { it == PairingState.Idle }
    private val screens: List<ShellScreen> =
        listOf(ShellScreen.Unpaired, ShellScreen.Forget(SpotFixtures.mine), ShellScreen.Forget(SpotFixtures.longHost)) +
            pairing.map { ShellScreen.Pairing(it) }

    private fun pairingView(state: PairingState) = view(ShellScreen.Pairing(state))

    private fun visibleTexts(group: ViewGroup): List<TextView> =
        (0 until group.childCount).map { group.getChildAt(it) }.filter { it.visibility == View.VISIBLE }.flatMap {
            when (it) {
                is TextView -> listOf(it)
                is ViewGroup -> visibleTexts(it)
                else -> emptyList()
            }
        }

    @Test fun unpairedExplainsPlanAWithoutAnyInputOrButton() {
        val v = view(ShellScreen.Unpaired)
        assertEquals("還沒有配對電腦", v.title.shown)
        assertTrue(v.message.shown.contains("codync-host\u00A0pair"))
        assertEquals(View.GONE, v.primary.visibility)
        assertEquals(View.GONE, v.secondary.visibility)
    }

    @Test fun waitingForLinkHasNoInputButCanBeCancelled() {
        val v = pairingView(PairingState.WaitingForLink)
        assertTrue(noEditText(v))
        assertEquals("取消", v.primary.text.toString())
        v.primary.performClick()
        assertEquals(1, cancels)
    }

    @Test fun contactingShowsAMovingCharacterAndCancel() {
        val v = pairingView(PairingState.Contacting("我的電腦"))
        assertEquals("正在聯絡「我的電腦」…", v.title.shown)
        assertEquals(View.VISIBLE, v.avatar.visibility)
        assertTrue(v.avatar.contentDescription.contains("正在工作"))
        v.primary.performClick()
        assertEquals(1, cancels)
    }

    @Test fun approvalShowsTheCodeAsThreePlusThree() {
        val v = pairingView(PairingState.AwaitingApproval("我的電腦", "482913"))
        assertEquals("482 913", v.code.text.toString())
        assertEquals("核對「我的電腦」上顯示的碼", v.title.shown)
        assertEquals("在電腦上確認是同一組數字", v.message.shown)
        assertEquals("核對碼 4 8 2 9 1 3", v.code.contentDescription)
        v.primary.performClick()
        assertEquals(1, cancels)
    }

    @Test fun pairedHasNoButton() {
        val v = pairingView(PairingState.Paired("我的電腦"))
        assertEquals("已配對「我的電腦」", v.title.shown)
        assertEquals(View.GONE, v.primary.visibility)
    }

    @Test fun everyFailureHasItsOwnPlainReasonAndNextStep() {
        val seen = mutableSetOf<String>()
        for (reason in PairFailure.entries) {
            val v = pairingView(PairingState.Failed(reason))
            val text = v.title.shown + "|" + v.message.shown
            assertTrue("$reason: $text", v.title.text.isNotBlank() && v.message.text.isNotBlank())
            assertTrue(
                "$reason in Chinese: $text",
                text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN },
            )
            assertTrue("$reason duplicates another: $text", seen.add(text))
            assertEquals("關閉", v.primary.text.toString())
        }
        assertEquals(PairFailure.entries.size, seen.size)
        assertTrue(pairingView(PairingState.Failed(PairFailure.IN_ACCOUNT)).message.shown.contains("沒有加入帳號"))
        assertTrue(pairingView(PairingState.Failed(PairFailure.UNREACHABLE)).message.shown.contains("Tailscale"))
        assertTrue(pairingView(PairingState.Failed(PairFailure.TOO_MANY_HOSTS)).message.shown.contains("忘記"))
    }

    @Test fun failureCloseCallsCancelPairing() {
        pairingView(PairingState.Failed(PairFailure.EXPIRED)).primary.performClick()
        assertEquals(1, cancels)
    }

    @Test fun forgetNamesTheHostAndHasTwoBigButtons() {
        val v = view(ShellScreen.Forget(SpotFixtures.mine)).laidOut()
        assertEquals("要忘記「我的電腦」嗎？", v.title.shown)
        assertTrue(v.message.shown.contains("只清除 Spot 上的資料"))
        assertTrue(v.message.shown.contains("撤銷"))
        assertEquals("忘記", v.primary.text.toString())
        assertEquals("取消", v.secondary.text.toString())
        assertTrue(v.primary.height >= 64 && v.secondary.height >= 64)
        v.secondary.performClick()
        assertEquals(1, keeps)
        assertEquals(0, forgets)
        v.primary.performClick()
        assertEquals(1, forgets)
    }

    @Test fun longHostNameIsShortenedOnScreenButReadInFull() {
        val v = view(ShellScreen.Forget(SpotFixtures.longHost))
        assertFalse(v.title.shown.contains(SpotFixtures.longHost.name))
        assertTrue(v.title.shown.contains("…"))
        assertTrue(v.title.contentDescription.contains(SpotFixtures.longHost.name))
    }

    @Test fun hiddenWhenNothingToShow() {
        val v = view(ShellScreen.Unpaired)
        v.show(null)
        assertEquals(View.GONE, v.visibility)
    }

    @Test fun everyScreenFitsTheCircleAtBothFontScalesAndEveryBurnInOffset() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            for ((screen, offset) in screens.flatMap { s -> OFFSETS.map { s to it } }) {
                val (dx, dy) = offset
                assertFits(view(screen).laidOut(dx, dy), dx, dy, "$screen font $scale offset ($dx,$dy)")
            }
        }
    }

    @Test fun theColumnKeepsItsNominalCentreSoBurnInReallyMovesIt() {
        for ((dx, dy) in OFFSETS) {
            val v = view(ShellScreen.Forget(SpotFixtures.mine)).laidOut(dx, dy)
            val centre = v.title.left + v.title.width / 2f
            assertEquals("title centre in the view at ($dx,$dy)", 240f, centre, 1f)
        }
    }

    @Test fun approvalIsOneCompactCentredGroupWithLargerCodeAndHelp() {
        val v = pairingView(PairingState.AwaitingApproval("我的電腦", "482913")).laidOut()
        val buttons = v.primary.parent as View
        assertEquals(240f, (v.title.top + buttons.bottom) / 2f, 1f)
        val gaps = listOf(
            v.code.top - v.title.bottom,
            v.message.top - v.code.bottom,
            buttons.top - v.message.bottom,
        )
        assertTrue("compact gaps $gaps", gaps.all { it in 11..13 })
        assertTrue("larger code", v.code.textSize >= 80f)
        assertTrue("larger help", v.message.textSize >= 22f)
    }

    @Test fun forgetActionsStayWithTheCentredConfirmation() {
        val v = view(ShellScreen.Forget(SpotFixtures.mine)).laidOut()
        val buttons = v.primary.parent as View
        assertEquals(240f, (v.title.top + buttons.bottom) / 2f, 1f)
        assertTrue("action follows help", buttons.top - v.message.bottom in 11..13)
    }

    @Test fun waitingForALinkDoesNotAnimateForever() {
        val v = pairingView(PairingState.WaitingForLink)
        assertTrue(v.avatar.contentDescription.contains("閒置"))
    }

    @Test fun buttonsAreButtonsForAccessibilityAndTheBackdropIsNot() {
        val v = view(ShellScreen.Forget(SpotFixtures.mine))
        assertEquals(android.widget.Button::class.java.name, v.primary.accessibilityClassName)
        assertEquals(android.widget.Button::class.java.name, v.secondary.accessibilityClassName)
        assertFalse(v.isClickable)
    }

    @Test fun buttonsAreAtLeast64AtFontScaleOnePointThree() {
        RuntimeEnvironment.setFontScale(1.3f)
        val v = view(ShellScreen.Forget(SpotFixtures.longHost)).laidOut(4, 4)
        assertTrue(v.primary.height >= 64)
        assertTrue(v.secondary.width >= 64)
    }

    @Test fun approvalCodeStaysBigAtFontScaleOnePointThree() {
        RuntimeEnvironment.setFontScale(1.3f)
        val v = pairingView(PairingState.AwaitingApproval("我的電腦", "482913")).laidOut(-4, 4)
        assertTrue("code ${v.code.height}px", v.code.height >= 60)
        assertNotEquals(0, v.code.width)
    }

    /** Every visible part's box, moved by the burn-in offset, lies inside the circle; no text is cut short. */
    private fun assertFits(
        v: FullScreenStateView,
        dx: Int,
        dy: Int,
        what: String,
    ) {
        assertTrue("$what: title laid out", v.title.width > 0 && v.title.height > 0)
        val parts = listOf(v.avatar, v.title, v.code, v.message, v.primary, v.secondary)
        for (part in parts.filter { it.visibility == View.VISIBLE && it.width > 0 }) {
            val box = Rect()
            part.getDrawingRect(box)
            v.offsetDescendantRectToMyCoords(part, box)
            box.offset(dx, dy)
            assertInsideCircle("$what: $part", box.left, box.top, box.right, box.bottom)
        }
        val rows = (0 until v.childCount).map { v.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE && !v.isDropped(it) }
        assertTrue("$what: required rows exist", rows.size >= 2)
        assertEquals("$what: title is first", v.title, rows.first())
        assertEquals("$what: centred group", 240f, (rows.first().top + rows.last().bottom) / 2f, 1f)
        for ((above, below) in rows.zipWithNext()) {
            assertTrue("$what: overlapping rows", below.top >= above.bottom + 11)
        }
        val gaps = rows.zipWithNext().map { (above, below) -> below.top - above.bottom }
        assertTrue("$what: compact gaps $gaps", gaps.all { it in 11..13 })
        for (text in visibleTexts(v)) {
            assertTrue("$what: nonempty text box", text.width > 0 && text.height > 0)
            val shortenedName = text === v.title && text.contentDescription != null
            assertNotCut(text, ellipsisAllowed = shortenedName, what)
        }
    }

    private fun assertNotCut(
        text: TextView,
        ellipsisAllowed: Boolean,
        what: String,
    ) {
        val layout = text.layout ?: return
        val room = text.width - text.totalPaddingLeft - text.totalPaddingRight
        for (line in 0 until layout.lineCount) {
            if (!ellipsisAllowed) assertEquals("$what: '${text.text}' ellipsized", 0, layout.getEllipsisCount(line))
            assertTrue(
                "$what: '${text.text}' line $line clipped (${layout.getLineWidth(line)} > $room)",
                layout.getLineWidth(line) <= room + 0.5f,
            )
        }
    }

    /** The text as the reader sees it, without the invisible word joiners that keep words whole (#83). */
    private val TextView.shown: String get() = WordKeeper.plain(text)

    private fun noEditText(group: ViewGroup): Boolean =
        (0 until group.childCount)
            .map { group.getChildAt(it) }
            .none { it is EditText || (it is ViewGroup && !noEditText(it)) }

    private companion object {
        val OFFSETS = listOf(-4, 0, 4).flatMap { dx -> listOf(-4, 0, 4).map { dx to it } }
    }
}
