package dev.codyncspot

import android.app.Application
import android.content.Context
import dev.codyncspot.connection.HostConnectionFactoryImpl
import dev.codyncspot.connection.OkHttpSocketDialer
import dev.codyncspot.connection.PairerImpl
import dev.codyncspot.data.Clock
import dev.codyncspot.data.HostFilterStore
import dev.codyncspot.data.SpotRepository
import dev.codyncspot.data.SystemClock
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.model.SpotState
import dev.codyncspot.pairing.AdbPairingInbox
import dev.codyncspot.protocol.CryptoWarmup
import dev.codyncspot.spot.SpotRepositoryImpl
import dev.codyncspot.startup.HostStartupEvents
import dev.codyncspot.startup.StartupReporter
import dev.codyncspot.startup.StartupTimeline
import dev.codyncspot.storage.AndroidCredentialStore
import dev.codyncspot.storage.AndroidHostFilterStore
import dev.codyncspot.storage.AndroidRosterCache
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.bot.BotPageView
import dev.codyncspot.ui.common.HostSelectorFactory
import dev.codyncspot.ui.common.SpotType
import dev.codyncspot.ui.hostselector.HostSelectorView
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.ShellBotPage
import dev.codyncspot.ui.shell.ShellOverviewPage
import dev.codyncspot.ui.shell.SpotScreenView
import kotlinx.coroutines.Dispatchers
import kotlin.concurrent.thread

/** Installation-scoped credentials and connections; each Activity owns its member lookup. */
open class SpotApp : Application() {
    val pairingInbox = AdbPairingInbox {
        check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
        if (repository.state.value.pairing is dev.codyncspot.model.PairingState.Paired) repository.cancelPairing()
    }
    open val clock: Clock = SystemClock

    /** This process's launch timings (#82): `adb logcat -s SpotStartup`. */
    val startup =
        StartupTimeline(
            nowMillis = android.os.SystemClock::elapsedRealtime,
            isMainThread = { android.os.Looper.myLooper() == android.os.Looper.getMainLooper() },
            log = { android.util.Log.i(StartupReporter.TAG, it) },
        )

    /** Main screens shown so far in this process; the first one is the cold launch. */
    internal var launches = 0

    private val dialer by lazy { OkHttpSocketDialer() }

    open val repository: SpotRepository by lazy {
        SpotRepositoryImpl(
            AndroidCredentialStore(this),
            HostConnectionFactoryImpl(
                clock,
                dialer,
                events = HostStartupEvents(startup) { android.util.Log.i("SpotAttempt", it) }::forHost,
            ),
            PairerImpl(dialer, clock),
            pairingInbox,
            clock,
            rosterCache = AndroidRosterCache(this),
            background = Dispatchers.IO,
            timeline = startup,
        )
    }

    override fun onCreate() {
        super.onCreate()
        startup.beginCold(android.os.Process.getStartElapsedRealtime())
        startup.measure(StartupTimeline.Step.APP_CREATE) { warmUp() }
    }

    /**
     * Slow first-use work, started at once on background threads so the main thread finds it done (#82): the system
     * font search the first view needs, then (on another thread) the HTTP client and the handshake's crypto.
     */
    protected open fun warmUp() {
        thread(name = "spot-warm-fonts") { startup.measure(StartupTimeline.Step.FONTS) { SpotType.warm() } }
        thread(name = "spot-warm-link") {
            startup.measure(StartupTimeline.Step.OKHTTP) { dialer.warm() }
            startup.measure(StartupTimeline.Step.CRYPTO_WARM) { CryptoWarmup.run() }
        }
    }

    open val hostFilterStore: HostFilterStore by lazy { AndroidHostFilterStore(this) }

    fun createPresentation(context: Context) = SpotPresentation(context, clock, hostFilterStore)
}

/** Refresh the lookup before surviving pages rebind, including member-only changes. */
class SpotPresentation(
    context: Context,
    clock: Clock,
    filterStore: HostFilterStore = AndroidHostFilterStore(context),
) {
    private var members: Map<BotKey, BotSummary> = emptyMap()
    private val components = AvatarComponents(clock) { members[it] }
    val screen = SpotScreenView(
        context,
        { OverviewAdapter(OverviewPageView(it, components.avatars, components.dots, components.statusLabels, clock)) },
        { BotAdapter(BotPageView(it, components.avatars, components.dots, components.statusLabels, clock)) },
        clock,
        filterStore,
        HostSelectorFactory { HostSelectorView(it) },
    )

    fun bind(state: SpotState, hostsInitialized: Boolean = true) {
        members = state.hosts.flatMap { it.bots }.associateBy { it.key }
        screen.bind(state, hostsInitialized)
    }
}

private class OverviewAdapter(override val view: OverviewPageView) : ShellOverviewPage {
    override val fixedChrome: android.view.View get() = view.fixedChrome
    override var onBotTapped: (BotKey) -> Unit
        get() = view.onBotTapped
        set(value) { view.onBotTapped = value }
    override var onHostLongPressed: (HostId) -> Unit
        get() = view.onHostLongPressed
        set(value) { view.onHostLongPressed = value }

    override fun setPagePosition(index: Int, count: Int) = view.setPagePosition(index, count)

    override fun bind(page: OverviewPage) = view.bind(page)

    override fun bind(page: OverviewGridPage, health: HostHealthSummary) = view.bind(page, health)

    override var onHostSelectorRequested: (HostId?) -> Unit
        get() = view.onHostSelectorRequested
        set(value) { view.onHostSelectorRequested = value }

    override fun setActive(active: Boolean) = view.setActive(active)

    override fun setHostAccessibilityAction(label: CharSequence, action: (() -> Unit)?) =
        view.setHostAccessibilityAction(label, action)

    override fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    ) = view.setRoundViewport(circleCenterXInPagePx, circleCenterYInPagePx, radiusPx, contentBottomInPagePx)
}

private class BotAdapter(override val view: BotPageView) : ShellBotPage {
    override val fixedChrome: android.view.View get() = view.fixedChrome
    override fun bind(bot: BotSummary, host: HostSnapshot) = view.bind(bot, host)

    override fun setActive(active: Boolean) = view.setActive(active)

    override fun setRoundViewport(
        circleCenterXInPagePx: Float,
        circleCenterYInPagePx: Float,
        radiusPx: Float,
        contentBottomInPagePx: Float,
    ) = view.setRoundViewport(circleCenterXInPagePx, circleCenterYInPagePx, radiusPx, contentBottomInPagePx)
}
