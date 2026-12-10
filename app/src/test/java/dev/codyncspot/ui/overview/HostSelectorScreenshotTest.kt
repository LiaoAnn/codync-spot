package dev.codyncspot.ui.overview

import android.view.View
import android.widget.FrameLayout
import dev.codyncspot.RoundShot
import dev.codyncspot.data.Clock
import dev.codyncspot.fake.SpotFixtures
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.HostSelectorState
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.avatar.BotAvatarView
import dev.codyncspot.ui.avatar.MemberResolver
import dev.codyncspot.ui.common.BotAvatarFactory
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.selection.projectOverview
import dev.codyncspot.ui.shell.PageIndicatorView
import dev.codyncspot.ui.shell.ShellPage
import dev.codyncspot.ui.shell.SwipePager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot

/** Uses production SwipePager arrows and PageIndicator, with a test-only grid adapter until #51. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HostSelectorScreenshotTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val clock = Clock { SpotFixtures.NOW }

    @After fun restore() = RuntimeEnvironment.setFontScale(1f)

    @Suppress("LongParameterList") // Screenshot variants keep scope, page and physical burn-in offsets explicit.
    private fun shot(
        name: String,
        source: SpotState,
        scope: HostFilter = HostFilter.All,
        index: Int = 0,
        dx: Int = 0,
        dy: Int = 0,
        menu: Boolean = false,
    ) {
        val projection = projectOverview(source, scope)
        val components = AvatarComponents(
            clock,
            MemberResolver { key ->
                source.hosts.find { it.host.id == key.host }?.bots?.find { it.key == key }
            },
        )
        val avatars = BotAvatarFactory { ctx ->
            (components.avatars.create(ctx) as BotAvatarView).apply { snapshotMillis = 400L }
        }
        val pages = mutableMapOf<Int, OverviewPageView>()
        val pager = SwipePager(context)
        pager.adapter = object : SwipePager.Adapter {
            override val count = projection.pages.size
            override fun create(context: android.content.Context): ShellPage {
                val content = OverviewPageView(context, avatars, components.dots, components.statusLabels, clock)
                return object : ShellPage {
                    override val view: View = content
                    override fun setActive(active: Boolean) = content.setActive(false)
                    override fun setRoundViewport(
                        circleCenterXInPagePx: Float,
                        circleCenterYInPagePx: Float,
                        radiusPx: Float,
                        contentBottomInPagePx: Float,
                    ) =
                        content.setRoundViewport(
                            circleCenterXInPagePx, circleCenterYInPagePx, radiusPx, contentBottomInPagePx,
                        )
                }
            }
            override fun bind(page: ShellPage, index: Int) {
                (page.view as OverviewPageView).apply {
                    bind(projection.pages[index], projection.health)
                    setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                    pages[index] = this
                }
            }
        }
        pager.setCurrentIndex(index)
        val indicator = PageIndicatorView(context).apply { setPages(projection.pages.size, index, false) }
        val root = FrameLayout(context)
        val shifted = FrameLayout(context).apply {
            translationX = dx.toFloat()
            translationY = dy.toFloat()
            addView(pager, FrameLayout.LayoutParams(480, 480))
            addView(
                indicator,
                FrameLayout.LayoutParams(
                    -2,
                    -2,
                    android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL,
                ).apply {
                    bottomMargin = 18
                },
            )
        }
        root.addView(shifted, FrameLayout.LayoutParams(480, 480))
        if (menu) {
            shifted.addView(
                HostSelectorView(context).apply {
                    render(HostSelectorState(scope, source.hosts))
                    setRoundViewport(240f - dx, 240f - dy, 240f, 450f - dy)
                    setOpen(true)
                },
                FrameLayout.LayoutParams(480, 480),
            )
        }
        val bitmap = android.graphics.BitmapFactory.decodeFile(RoundShot.capture(root, "host-selector-$name").path)
        if (!menu) checkArrows(bitmap, index, projection.pages.size, dx, dy)
        val view = pages.getValue(index)
        assertEquals(projection.pages[index].slots.count { it != null }, view.cells.size)
        checkContent(view, name, dx, dy)
        val circle = dev.codyncspot.CircleContentCheck.Circle(240f - dx, 240f - dy, 240f)
        dev.codyncspot.CircleContentCheck.assertInside(view, circle)
        if (menu) checkSelector(shifted.getChildAt(shifted.childCount - 1), circle)
    }

    private fun checkSelector(view: View, circle: dev.codyncspot.CircleContentCheck.Circle) {
        val ink = dev.codyncspot.CircleContentCheck.inspect(
            view,
            circle,
            groupInk = { group -> dev.codyncspot.ui.hostselector.selectorGroupInk(group) },
        )
        assertTrue("selector important content was inspected", ink.isNotEmpty())
        assertTrue("selector outside ink: " + ink.filter { it.outside > 0 }, ink.all { it.outside == 0 })
    }

    private fun checkArrows(bitmap: android.graphics.Bitmap, index: Int, count: Int, dx: Int, dy: Int) {
        for (range in listOfNotNull(if (index > 0) 12..29 else null, if (index < count - 1) 450..467 else null)) {
            val ink = range.sumOf { x ->
                (219..260).count { y ->
                    android.graphics.Color.red(bitmap.getPixel(x + dx, y + dy)) > 50
                }
            }
            assertTrue("production arrow ink", ink > 20)
        }
    }

    private fun checkContent(view: OverviewPageView, name: String, dx: Int, dy: Int) {
        view.cells.forEach { cell ->
            listOf(cell.avatarView, cell.name, cell.dotView).filter { it.visibility == View.VISIBLE }.forEach { child ->
                val l = cell.left + child.left + dx
                val t = cell.top + child.top + dy
                for ((x, y) in listOf(
                    l to t,
                    l + child.width to t,
                    l to t + child.height,
                    l + child.width to t + child.height,
                )) {
                    assertTrue("$name content ($x,$y)", hypot(x - 240f, y - 240f) <= 240.5f)
                }
                assertTrue("$name bottom", t + child.height <= 450)
                val box = android.graphics.RectF(
                    l.toFloat(),
                    t.toFloat(),
                    (l + child.width).toFloat(),
                    (t + child.height).toFloat(),
                )
                for (reserved in listOf(
                    android.graphics.RectF(6f, 213f, 36f, 267f),
                    android.graphics.RectF(444f, 213f, 474f, 267f),
                )) {
                    assertFalse("$name arrow overlap", android.graphics.RectF.intersects(box, reserved))
                }
            }
        }
    }

    @Test fun gridStates() {
        for (n in 1..4) shot(
            "mixed-$n-bots",
            SpotFixtures.twoHosts.copy(
                hosts = listOf(
                    SpotFixtures.twoHosts.hosts[0].copy(bots = SpotFixtures.mineBots.take(n - 1)),
                    SpotFixtures.twoHosts.hosts[1].copy(bots = SpotFixtures.workBots.take(1)),
                ),
            ),
        )
        val six = SpotFixtures.twoHosts.copy(
            hosts = listOf(
                SpotFixtures.twoHosts.hosts[0],
                SpotFixtures.twoHosts.hosts[1].copy(bots = SpotFixtures.workBots.take(1)),
            ),
        )
        shot("mixed-6-bots-first", six)
        shot("mixed-6-bots-last", six, index = 1)
        shot("all-vs-single-a", six, HostFilter.Single(SpotFixtures.mine.id))
        shot("all-vs-single-b", six, HostFilter.Single(SpotFixtures.work.id))
        shot("priority-needs-you-failed", SpotFixtures.twoHosts)
        shot("stale-bots-last", SpotFixtures.oneHostOffline, index = 1)
        shot(
            "group-mixed-hosts",
            SpotFixtures.oddities.copy(hosts = SpotFixtures.oddities.hosts + SpotFixtures.twoHosts.hosts[1]),
        )
        shot("long-selected-host", SpotFixtures.oddities, HostFilter.Single(SpotFixtures.longHost.id))
    }

    @Test fun healthStates() {
        shot(
            "health-offline-and-repair",
            SpotFixtures.oneHostOffline.copy(
                hosts = SpotFixtures.oneHostOffline.hosts +
                    SpotFixtures.oddities.hosts[0].copy(
                        bots = emptyList(),
                        link = HostLink.NeedsPairing(PairingLoss.REVOKED),
                    ),
            ),
        )
        shot("health-unknown-roster", SpotFixtures.connecting)
        shot("health-update-needed", SpotFixtures.needsPairingAndUpdate)
        shot(
            "health-no-cache-host",
            SpotFixtures.oneHostOffline.copy(
                hosts = SpotFixtures.oneHostOffline.hosts.map {
                    if (it.link == HostLink.Offline) it.copy(bots = emptyList()) else it
                },
            ),
        )
        shot("health-all-offline", SpotFixtures.allOffline)
        shot("empty-healthy", SpotFixtures.noBots)
    }

    @Test fun menuStates() {
        shot("menu-all-selected", SpotFixtures.twoHosts, menu = true)
        shot("menu-single-selected", SpotFixtures.twoHosts, HostFilter.Single(SpotFixtures.work.id), menu = true)
        val four = SpotFixtures.twoHosts.copy(
            hosts = SpotFixtures.twoHosts.hosts +
                listOf(
                    SpotFixtures.oddities.hosts[0],
                    SpotFixtures.oddities.hosts[0].copy(
                        host = SpotFixtures.longHost.copy(id = HostId("fourth")), bots = emptyList(),
                    ),
                ),
        )
        shot("menu-four-hosts-top", four, menu = true)
        shot("menu-four-hosts-bottom-long-duplicate-names", four, HostFilter.Single(HostId("fourth")), menu = true)
    }

    @Test fun largeFontsAndBurnIn() {
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            shot("long-selected-host-font-$scale", SpotFixtures.oddities, HostFilter.Single(SpotFixtures.longHost.id))
            for ((dx, dy) in listOf(-4, 0, 4).flatMap { x -> listOf(-4, 0, 4).map { x to it } }) {
                shot("mixed-font-$scale-shift-$dx-$dy", SpotFixtures.twoHosts, dx = dx, dy = dy)
                shot("menu-font-$scale-shift-$dx-$dy", SpotFixtures.twoHosts, dx = dx, dy = dy, menu = true)
            }
        }
    }
}
