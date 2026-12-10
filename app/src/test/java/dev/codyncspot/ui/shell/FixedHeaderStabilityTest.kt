package dev.codyncspot.ui.shell

import android.animation.ValueAnimator
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import dev.codyncspot.SpotPresentation
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.SpotState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/**
 * #72: the fixed computer heading above the pages never jumps while paging. Same name: the very same view stays at
 * the same place and alpha in every frame (release, each settle frame, the deferred roster update), and its name is
 * never set again. A real name change crossfades in place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FixedHeaderStabilityTest {
    @After fun restoreAnimators() {
        ReflectionHelpers.setStaticField(ValueAnimator::class.java, "sDurationScale", 1f)
    }

    private fun shown(): SpotScreenView {
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(SpotFixtures.twoHosts)
        host(presentation.screen)
        presentation.screen.applyBurnIn(0, 0)
        idle(60)
        return presentation.screen
    }

    /** Same names and links, newer data: what a working host pushes all the time. */
    private val pushed: SpotState =
        SpotFixtures.twoHosts.copy(
            hosts = SpotFixtures.twoHosts.hosts.map { it.copy(lastSeenMillis = SpotFixtures.NOW + 1_000) },
        )

    /** The heading views the pager draws on top of its pages (the fixed chrome), visible ones only. */
    private fun chromes(pager: SwipePager): List<View> =
        (0 until pager.childCount).map { pager.getChildAt(it) }.filter { child ->
            pager.livePages.none { it.view === child } && child.visibility == View.VISIBLE
        }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun nameOf(chrome: View): TextView = texts(chrome).first { it.text.isNotEmpty() && it.text != " ▾" }

    private fun at(view: View) = IntArray(2).also { view.getLocationOnScreen(it) }.toList()

    private fun settle(pager: SwipePager): ValueAnimator? =
        SwipePager::class.java.getDeclaredField("settle").let {
            it.isAccessible = true
            it.get(pager) as? ValueAnimator
        }

    private fun fade(pager: SwipePager): ValueAnimator? {
        val slot = SwipePager::class.java.getDeclaredField("chrome").let {
            it.isAccessible = true
            it.get(pager)
        }
        return FixedChromeSlot::class.java.getDeclaredField("fade").let {
            it.isAccessible = true
            it.get(slot) as? ValueAnimator
        }
    }

    private class Changes(view: TextView) : TextWatcher {
        var count = 0

        init {
            view.addTextChangedListener(this)
        }

        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            this.count++
        }

        override fun afterTextChanged(s: Editable?) = Unit
    }

    /** One still heading: the same view, place and full alpha. */
    private fun assertStill(pager: SwipePager, chrome: View, name: TextView, place: List<Int>, moment: String) {
        assertEquals("one heading at $moment", listOf(chrome), chromes(pager))
        assertEquals("heading place at $moment", place, at(name))
        assertEquals("heading alpha at $moment", 1f, chrome.alpha * name.alpha, 0f)
    }

    /** Releases a half swipe to the next page, checking every frame from the release to the end of the settle. */
    private fun swipeAndCheck(screen: SpotScreenView, pager: SwipePager, check: (String) -> Unit) {
        val touch = Touch(screen)
        touch.swipe(380f, 240f, 200f, 240f, durationMs = 200, release = false)
        check("drag")
        screen.bind(pushed) // deferred while the finger is down; applied when the page settles
        touch.up(200f, 240f, 0)
        check("release")
        val animator = requireNotNull(settle(pager))
        for (step in 0..6) {
            animator.currentPlayTime = animator.duration * step / 6
            check("settle frame $step")
        }
        idle(400)
        check("settled")
    }

    @Test fun overviewHeadingStaysStillAndOnlyThePageNumberChanges() {
        val screen = shown()
        val pager = screen.overviewPager
        assertTrue(pager.adapter!!.count >= 2)
        val chrome = chromes(pager).single()
        val name = nameOf(chrome)
        val number = texts(chrome).first { it.text.startsWith("・") }
        val place = at(name)
        val names = Changes(name)
        val numbers = Changes(number)
        swipeAndCheck(screen, pager) { assertStill(pager, chrome, name, place, it) }
        assertEquals(1, pager.currentIndex)
        assertEquals("全部", name.text.toString())
        assertEquals(0, names.count)
        assertEquals("・2/${pager.adapter!!.count}", number.text.toString())
        assertEquals(1, numbers.count)
    }

    @Test fun overviewArrowAndAccessibilityPagingKeepTheSameHeading() {
        val screen = shown()
        val pager = screen.overviewPager
        val chrome = chromes(pager).single()
        val name = nameOf(chrome)
        val place = at(name)
        val names = Changes(name)
        val touch = Touch(screen)
        touch.down(440f, 240f)
        touch.up(440f, 240f, 0)
        assertStill(pager, chrome, name, place, "arrow release")
        idle(400)
        assertStill(pager, chrome, name, place, "arrow settled")
        pager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null)
        assertStill(pager, chrome, name, place, "accessibility page")
        idle(60)
        assertEquals(0, pager.currentIndex)
        assertEquals(0, names.count)
    }

    private fun openBotWithNext(screen: SpotScreenView, sameHost: Boolean): Int {
        val bots = screen.selection.bots
        val index = (0 until bots.size - 1).first { (bots[it].host.host.id == bots[it + 1].host.host.id) == sameHost }
        screen.openBot(bots[index].key)
        idle(400)
        return index
    }

    @Test fun botPageHeadingOfTheSameComputerNeverMovesOrRebinds() {
        val screen = shown()
        val pager = screen.botPager
        val index = openBotWithNext(screen, sameHost = true)
        val chrome = chromes(pager).single()
        val name = nameOf(chrome)
        val place = at(name)
        val names = Changes(name)
        swipeAndCheck(screen, pager) { assertStill(pager, chrome, name, place, it) }
        assertEquals(index + 1, pager.currentIndex)
        assertEquals(0, names.count)
        // Keep going the same way: the heading survives its own page leaving the live window.
        val bots = screen.selection.bots
        assertEquals(bots[index].host.host.id, bots[index + 2].host.host.id)
        swipeAndCheck(screen, pager) { assertStill(pager, chrome, name, place, it) }
        assertEquals(index + 2, pager.currentIndex)
        assertEquals(0, names.count)
        assertTrue("its page stays alive, beyond the window", pager.livePages.size <= 4)
    }

    @Test fun botPageHeadingOfAnotherComputerCrossfadesInPlace() {
        val screen = shown()
        val pager = screen.botPager
        val index = openBotWithNext(screen, sameHost = false)
        val bots = screen.selection.bots
        val old = chromes(pager).single()
        val oldName = nameOf(old)
        val oldPlace = at(oldName)
        val oldTop = oldPlace[1]
        val touch = Touch(screen)
        touch.swipe(380f, 240f, 200f, 240f, durationMs = 200, release = false)
        touch.up(200f, 240f, 0)
        val both = chromes(pager)
        assertEquals("old and new heading during the crossfade", 2, both.size)
        val next = both.single { it !== old }
        val nextName = nameOf(next)
        assertEquals(bots[index + 1].host.host.name, nextName.text.toString())
        assertNotEquals(oldName.text.toString(), nextName.text.toString())
        val fade = requireNotNull(fade(pager))
        fade.currentPlayTime = fade.duration / 2
        assertEquals("old heading stays put while fading", oldPlace, at(oldName))
        assertEquals("same baseline row", oldTop, at(nextName)[1])
        assertTrue("old fades out: ${old.alpha}", old.alpha in 0f..0.99f)
        assertTrue("new fades in: ${next.alpha}", next.alpha in 0.01f..1f)
        idle(400)
        assertEquals(listOf(next), chromes(pager))
        assertEquals(1f, next.alpha, 0f)
        assertEquals(oldTop, at(nextName)[1])
    }

    @Test fun aLongerPageNumberDoesNotMoveTheName() {
        val many = SpotFixtures.twoHosts.copy(
            hosts = listOf(
                SpotFixtures.host(
                    SpotFixtures.mine,
                    (1..40).map { SpotFixtures.bot(SpotFixtures.mine, "b$it", "Bot $it", position = it) },
                ),
            ),
        )
        val presentation = SpotPresentation(RuntimeEnvironment.getApplication(), Clock { SpotFixtures.NOW })
        presentation.bind(many)
        host(presentation.screen)
        val screen = presentation.screen
        screen.applyBurnIn(0, 0)
        screen.showOverviewPage(8)
        idle(60)
        val pager = screen.overviewPager
        assertEquals(10, pager.adapter!!.count)
        val chrome = chromes(pager).single()
        val name = nameOf(chrome)
        val number = texts(chrome).first { it.text.startsWith("・") }
        assertEquals("・9/10", number.text.toString())
        val place = at(name)
        val touch = Touch(screen)
        touch.down(440f, 240f)
        touch.up(440f, 240f, 0)
        idle(400)
        assertEquals("・10/10", number.text.toString())
        assertStill(pager, chrome, name, place, "page 10")
    }

    @Test fun withoutAnimationsAChangedHeadingSwapsAtOnce() {
        val screen = shown()
        val pager = screen.botPager
        openBotWithNext(screen, sameHost = false)
        val old = chromes(pager).single()
        ReflectionHelpers.setStaticField(ValueAnimator::class.java, "sDurationScale", 0f)
        pager.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)
        val now = chromes(pager)
        assertEquals(1, now.size)
        assertTrue(now.single() !== old)
        assertEquals(1f, now.single().alpha, 0f)
        assertSame(null, old.parent)
    }
}
