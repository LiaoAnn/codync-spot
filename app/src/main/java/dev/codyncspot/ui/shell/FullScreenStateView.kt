// Layout after leepokai/Codync v2.58.3, Apache-2.0, apps/desktop/src/renderer/views/HostStateView.tsx (EmptyState:
// a character, a title, a line of help and one action) and PairingCode.tsx (the code in two groups of three).
// Ported and modified: Android Views shaped to the Spot's round screen, Spot strings, two-button forget confirmation.
package dev.codyncspot.ui.shell

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.codyncspot.R
import dev.codyncspot.data.Clock
import dev.codyncspot.model.AvatarColor
import dev.codyncspot.model.AvatarShape
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.ui.avatar.BotAvatarView
import dev.codyncspot.ui.common.SpotType

/** What a full screen shows over (or instead of) the pages. */
internal sealed interface ShellScreen {
    /** No host paired yet. */
    data object Unpaired : ShellScreen

    /** A pairing in progress or just ended (never [PairingState.Idle]). */
    data class Pairing(
        val state: PairingState,
    ) : ShellScreen

    /** "Forget this computer?" */
    data class Forget(
        val host: HostRef,
    ) : ShellScreen
}

/**
 * The shell's full screens: not paired yet, each pairing step and failure, and the forget confirmation. A character
 * (moving while something is going on), a short title, the big check code, one line of help and big buttons (64 dp and
 * up), all in a [RoundColumnLayout] that follows the circle. It eats every touch so nothing reaches the pages beneath.
 * Titles and help keep words whole and balance their lines ([WordKeeper], [BalancedTextView], #83).
 * No link input and no "add a computer" button: pairing starts on the computer (plan A, #18).
 */
@Suppress("TooManyFunctions") // One small builder or binder per part of the screen.
internal class FullScreenStateView(
    context: Context,
    clock: Clock,
) : RoundColumnLayout(context) {
    var onCancel: () -> Unit = {}
    var onConfirmForget: () -> Unit = {}
    var onCancelForget: () -> Unit = {}
    var screen: ShellScreen? = null
        private set

    internal val avatar = BotAvatarView(context, clock)
    internal val title = text(SpotType.Role.TITLE, R.color.spot_text, maxLines = TITLE_LINES)
    internal val code = text(SpotType.Role.CODE, R.color.spot_text, maxLines = 1)
    internal val message = text(SpotType.Role.BODY, R.color.spot_text_secondary, maxLines = MESSAGE_LINES)
    internal val primary = button(filled = true)
    internal val secondary = button(filled = false)
    private val buttons =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

    init {
        setBackgroundColor(context.getColor(R.color.spot_background))
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        avatar.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        avatar.setSizePx((AVATAR_DP * resources.displayMetrics.density).toInt())
        title.isAccessibilityHeading = true
        val gap = (BUTTON_GAP_DP * resources.displayMetrics.density).toInt()
        buttons.addView(secondary, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = gap })
        buttons.addView(primary, LinearLayout.LayoutParams(WRAP, WRAP))
        addView(title)
        addOptional(avatar)
        listOf(code, message).forEach { addView(it) }
        addRigid(buttons)
        show(null)
    }

    /** Shows [screen]; null hides the view. */
    fun show(screen: ShellScreen?) {
        this.screen = screen
        avatar.setWaiting(screen == ShellScreen.Unpaired)
        visibility = if (screen == null) GONE else VISIBLE
        when (screen) {
            null -> Unit
            ShellScreen.Unpaired -> unpaired()
            is ShellScreen.Pairing -> pairing(screen.state)
            is ShellScreen.Forget -> forget(screen.host)
        }
        accessibilityPaneTitle = if (screen == null) null else WordKeeper.plain(title.text)
    }

    /** The backdrop swallows every touch (nothing reaches the pages beneath) without being a button itself. */
    @SuppressLint("ClickableViewAccessibility") // No click action: it only blocks touches; the buttons are the actions.
    override fun onTouchEvent(event: MotionEvent): Boolean = true

    /** Lets the character move (only while the screen is really visible to the user). */
    fun setAnimating(on: Boolean) = avatar.setAnimating(on)

    private fun unpaired() {
        character(BotStatus.IDLE)
        parts(
            context.getString(R.string.shell_unpaired_title),
            null,
            context.getString(R.string.shell_unpaired_message),
        )
        actions(null, null)
    }

    private fun pairing(state: PairingState) {
        when (state) {
            PairingState.Idle, PairingState.WaitingForLink -> {
                // Can last indefinitely: a still character, no endless animation.
                character(BotStatus.IDLE)
                parts(
                    context.getString(R.string.shell_waiting_title),
                    null,
                    context.getString(R.string.shell_waiting_message),
                )
                actions(context.getString(R.string.shell_cancel) to { onCancel() }, null)
            }
            is PairingState.Contacting -> {
                character(BotStatus.WORKING)
                parts(context.getString(R.string.shell_contacting_title, shortName(state.hostName)), null, null)
                actions(context.getString(R.string.shell_cancel) to { onCancel() }, null)
            }
            is PairingState.AwaitingApproval -> {
                character(null)
                parts(
                    context.getString(R.string.shell_approve_title, shortName(state.hostName)),
                    formatCode(state.checkCode),
                    context.getString(R.string.shell_approve_message),
                )
                code.contentDescription =
                    context.getString(R.string.shell_code_description, state.checkCode.toList().joinToString(" "))
                actions(context.getString(R.string.shell_cancel) to { onCancel() }, null)
            }
            is PairingState.Paired -> {
                character(BotStatus.IDLE)
                parts(context.getString(R.string.shell_paired_title, shortName(state.hostName)), null, null)
                actions(null, null)
            }
            is PairingState.Failed -> {
                character(BotStatus.FAILED)
                val (t, m) = failureText(state.reason)
                parts(context.getString(t), null, context.getString(m))
                actions(context.getString(R.string.shell_close) to { onCancel() }, null)
            }
        }
        val full = hostNameOf(state)
        if (full != null && full != shortName(full)) {
            title.contentDescription = WordKeeper.plain(title.text).replace(shortName(full), full)
        }
    }

    private fun forget(host: HostRef) {
        character(BotStatus.IDLE)
        parts(
            context.getString(R.string.shell_forget_title, shortName(host.name)),
            null,
            context.getString(R.string.shell_forget_message),
        )
        if (host.name != shortName(host.name)) {
            title.contentDescription = context.getString(R.string.shell_forget_title, host.name)
        }
        actions(
            context.getString(R.string.shell_cancel) to { onCancelForget() },
            context.getString(R.string.shell_forget) to { onConfirmForget() },
        )
    }

    private fun character(status: BotStatus?) {
        avatar.visibility = if (status == null) GONE else VISIBLE
        if (status != null) avatar.bind(hostBot.copy(status = status))
    }

    private fun parts(
        titleText: String,
        codeText: String?,
        messageText: String?,
    ) {
        title.text = WordKeeper.keep(titleText)
        title.contentDescription = null
        code.text = codeText?.let { SpotType.lineBoxed(it, code, SpotType.Role.CODE) }
        code.contentDescription = null
        code.visibility = if (codeText == null) GONE else VISIBLE
        message.text = messageText?.let(WordKeeper::keep)
        message.visibility = if (messageText == null) GONE else VISIBLE
    }

    /** [cancel] is the outlined button on the left, [confirm] the filled one on the right; a lone action is filled. */
    private fun actions(
        cancel: Pair<String, () -> Unit>?,
        confirm: Pair<String, () -> Unit>?,
    ) {
        val lone = confirm == null
        bindButton(secondary, if (lone) null else cancel)
        bindButton(primary, if (lone) cancel else confirm)
        buttons.visibility = if (cancel == null && confirm == null) GONE else VISIBLE
    }

    private fun bindButton(
        view: TextView,
        action: Pair<String, () -> Unit>?,
    ) {
        view.visibility = if (action == null) GONE else VISIBLE
        view.text = action?.first
        view.setOnClickListener(action?.let { (_, run) -> View.OnClickListener { run() } })
    }

    private fun text(
        role: SpotType.Role,
        color: Int,
        maxLines: Int,
    ) = BalancedTextView(context).apply {
        setTextColor(context.getColor(color))
        gravity = Gravity.CENTER
        textAlignment = TEXT_ALIGNMENT_CENTER
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
        // Never "Tail-scale": Latin words break only at spaces; Chinese only between the words WordKeeper keeps.
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        SpotType.apply(this, role)
    }

    private fun button(filled: Boolean) =
        ShellButton(context).apply {
            val density = resources.displayMetrics.density
            gravity = Gravity.CENTER
            maxLines = 1
            SpotType.apply(this, SpotType.Role.BODY)
            minHeight = (MIN_TOUCH_DP * density).toInt()
            minWidth = (BUTTON_MIN_WIDTH_DP * density).toInt()
            val pad = (BUTTON_PAD_DP * density).toInt()
            setPadding(pad, 0, pad, 0)
            isClickable = true
            isFocusable = true
            background =
                GradientDrawable().apply {
                    cornerRadius = MIN_TOUCH_DP * density / 2
                    if (filled) {
                        setColor(context.getColor(R.color.spot_text))
                    } else {
                        setStroke((RING_DP * density).toInt(), context.getColor(R.color.spot_text_secondary))
                    }
                }
            setTextColor(context.getColor(if (filled) R.color.spot_on_warning else R.color.spot_text))
        }

    private companion object {
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val TITLE_LINES = 3
        const val MESSAGE_LINES = 4
        const val AVATAR_DP = 112f
        const val MIN_TOUCH_DP = 64f
        const val BUTTON_MIN_WIDTH_DP = 128f
        const val BUTTON_PAD_DP = 24f
        const val BUTTON_GAP_DP = 16f
        const val RING_DP = 2f
        const val NAME_CHARS = 14
        const val CODE_GROUP = 3

        /** The character upstream's HostStateView shows: a squircle bot, its mood telling what is going on. */
        val hostBot =
            BotSummary(
                key = BotKey(HostId("shell"), "shell"),
                name = "",
                status = BotStatus.IDLE,
                dot = null,
                shape = AvatarShape.SQUIRCLE,
                color = AvatarColor.GRAY,
                isGroup = false,
                members = emptyList(),
                lead = false,
                pinned = false,
                position = 0,
            )

        fun hostNameOf(state: PairingState): String? =
            when (state) {
                is PairingState.Contacting -> state.hostName
                is PairingState.AwaitingApproval -> state.hostName
                is PairingState.Paired -> state.hostName
                else -> null
            }

        fun shortName(name: String) = if (name.length <= NAME_CHARS) name else name.take(NAME_CHARS - 1) + "…"

        /** "482913" as "482 913" (upstream PairingCode: 3 + 3); anything else as it came. */
        fun formatCode(code: String) =
            if (code.length == 2 * CODE_GROUP) code.take(CODE_GROUP) + " " + code.drop(CODE_GROUP) else code

        fun failureText(reason: PairFailure): Pair<Int, Int> =
            when (reason) {
                PairFailure.EXPIRED -> R.string.shell_failed_expired_title to R.string.shell_failed_expired_message
                PairFailure.DENIED -> R.string.shell_failed_denied_title to R.string.shell_failed_denied_message
                PairFailure.IN_ACCOUNT ->
                    R.string.shell_failed_in_account_title to R.string.shell_failed_in_account_message
                PairFailure.RATE_LIMITED ->
                    R.string.shell_failed_rate_limited_title to R.string.shell_failed_rate_limited_message
                PairFailure.CLOSED -> R.string.shell_failed_closed_title to R.string.shell_failed_closed_message
                PairFailure.UNREACHABLE ->
                    R.string.shell_failed_unreachable_title to R.string.shell_failed_unreachable_message
                PairFailure.BAD_LINK ->
                    R.string.shell_failed_bad_link_title to R.string.shell_failed_bad_link_message
                PairFailure.UPDATE_NEEDED ->
                    R.string.shell_failed_update_title to R.string.shell_failed_update_message
                PairFailure.TOO_MANY_HOSTS ->
                    R.string.shell_failed_too_many_title to R.string.shell_failed_too_many_message
                PairFailure.ALREADY_PAIRED ->
                    R.string.shell_failed_already_title to R.string.shell_failed_already_message
            }
    }
}

/** A word button: a TextView that accessibility services announce as a button. */
internal class ShellButton(
    context: Context,
) : TextView(context) {
    override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
}
