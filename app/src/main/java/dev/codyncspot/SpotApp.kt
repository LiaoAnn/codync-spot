package dev.codyncspot

import android.app.Application
import android.content.Context
import dev.codyncspot.connection.HostConnectionFactoryImpl
import dev.codyncspot.connection.OkHttpSocketDialer
import dev.codyncspot.connection.PairerImpl
import dev.codyncspot.data.Clock
import dev.codyncspot.data.SpotRepository
import dev.codyncspot.data.SystemClock
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewPage
import dev.codyncspot.model.SpotState
import dev.codyncspot.pairing.AdbPairingInbox
import dev.codyncspot.spot.SpotRepositoryImpl
import dev.codyncspot.storage.AndroidCredentialStore
import dev.codyncspot.ui.avatar.AvatarComponents
import dev.codyncspot.ui.bot.BotPageView
import dev.codyncspot.ui.overview.OverviewPageView
import dev.codyncspot.ui.shell.ShellBotPage
import dev.codyncspot.ui.shell.ShellOverviewPage
import dev.codyncspot.ui.shell.SpotScreenView

/** Installation-scoped credentials and connections; each Activity owns its member lookup. */
open class SpotApp : Application() {
    val pairingInbox = AdbPairingInbox {
        check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
        if (repository.state.value.pairing is dev.codyncspot.model.PairingState.Paired) repository.cancelPairing()
    }
    open val clock: Clock = SystemClock
    open val repository: SpotRepository by lazy {
        val dialer = OkHttpSocketDialer()
        SpotRepositoryImpl(
            AndroidCredentialStore(this),
            HostConnectionFactoryImpl(clock, dialer),
            PairerImpl(dialer, clock),
            pairingInbox,
            clock,
        )
    }

    fun createPresentation(context: Context) = SpotPresentation(context, clock)
}

/** Refresh the lookup before surviving pages rebind, including member-only changes. */
class SpotPresentation(context: Context, clock: Clock) {
    private var members: Map<BotKey, BotSummary> = emptyMap()
    private val components = AvatarComponents(clock) { members[it] }
    val screen = SpotScreenView(
        context,
        { OverviewAdapter(OverviewPageView(it, components.avatars, components.dots, components.statusLabels, clock)) },
        { BotAdapter(BotPageView(it, components.avatars, components.dots, components.statusLabels, clock)) },
        clock,
    )

    fun bind(state: SpotState) {
        members = state.hosts.flatMap { it.bots }.associateBy { it.key }
        screen.bind(state)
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

    override fun bind(page: OverviewPage) = view.bind(page)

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
