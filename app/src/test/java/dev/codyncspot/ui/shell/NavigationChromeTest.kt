package dev.codyncspot.ui.shell

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class NavigationChromeTest {
    @Test fun arrowTapPagesWithoutClickingContentAndNeverWraps() {
        val context = RuntimeEnvironment.getApplication()
        val pages = mutableListOf<RecordingPage>()
        val pager = SwipePager(context)
        pager.adapter = object : SwipePager.Adapter {
            override val count = 2
            override fun create(context: Context): ShellPage = RecordingPage(context).also { pages += it }
            override fun bind(page: ShellPage, index: Int) = Unit
        }
        pager.refresh()
        pager.setPagesShown(true)
        host(pager)
        val touch = Touch(pager)
        touch.down(440f, 240f)
        touch.up(440f, 240f)
        idle(300)
        assertEquals(1, pager.currentIndex)
        assertTrue(pages.all { it.clicks == 0 })
        touch.down(440f, 240f)
        touch.up(440f, 240f)
        idle(300)
        assertEquals(1, pager.currentIndex)
        touch.down(40f, 240f)
        touch.up(40f, 240f)
        idle(300)
        assertEquals(0, pager.currentIndex)
    }

    @Test fun hidingDuringChildDownDropsTheRestOfTheTouchStream() {
        val context = RuntimeEnvironment.getApplication()
        val pager = SwipePager(context)
        pager.adapter = object : SwipePager.Adapter {
            override val count = 3
            override fun create(context: Context): ShellPage = RecordingPage(context)
            override fun bind(page: ShellPage, index: Int) = Unit
        }
        pager.refresh()
        pager.setPagesShown(true)
        host(pager)
        val touch = Touch(pager)
        touch.down(300f, 240f)
        pager.setPagesShown(false)
        pager.setPagesShown(true)
        touch.move(100f, 240f)
        touch.up(100f, 240f)
        idle(300)
        assertEquals(0, pager.currentIndex)
    }
}
