package dev.codyncspot.connection

import dev.codyncspot.data.Clock
import dev.codyncspot.data.PairResult
import dev.codyncspot.data.PairedHost
import dev.codyncspot.data.Pairer
import dev.codyncspot.data.SystemClock
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostRef
import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState
import dev.codyncspot.protocol.DeviceKey
import dev.codyncspot.protocol.PairingLink
import dev.codyncspot.protocol.PairingLinkException
import dev.codyncspot.protocol.ProtocolException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import kotlin.coroutines.CoroutineContext

/**
 * Pairs with the computer in a `codync://pair?v=4` link (remote-relay section 4.1), directly and without a Codync
 * account: it connects with `pair`, sends the one `pair` request, waits while the computer asks its user, then
 * proves the pairing with a normal connection and `hello` before reporting [PairResult.Paired]. Saves nothing and
 * never logs the link, its code or the check code.
 *
 * @property deviceName what the computer's question and device list call this Spot.
 */
class PairerImpl(
    private val dialer: SocketDialer = OkHttpSocketDialer(),
    private val clock: Clock = SystemClock,
    private val deviceName: String = DEVICE_NAME,
    private val context: CoroutineContext = Dispatchers.IO,
    private val timing: ConnectionTiming = ConnectionTiming(),
) : Pairer {
    private val connector = DirectConnector(dialer, timing)

    override suspend fun pair(
        link: String,
        deviceSeed: ByteArray,
        onState: (PairingState) -> Unit,
    ): PairResult =
        withContext(context) {
            val parsed = try {
                PairingLink.parse(link)
            } catch (error: PairingLinkException) {
                return@withContext PairResult.Failed(linkFailure(error))
            }
            val deviceKey = DeviceKey(deviceSeed)
            val target = HostTarget(parsed.computerId, parsed.signKey, parsed.urls)
            onState(PairingState.Contacting(parsed.name))
            @Suppress("TooGenericExceptionCaught") // Every failure is a PairFailure; cancellation goes on up.
            val result = try {
                val name = askToPair(parsed, target, deviceKey, onState)
                PairResult.Paired(confirmPatiently(parsed, target, deviceKey, name))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                PairResult.Failed(pairFailure(error))
            }
            result
        }

    /** The pairing connection: one `pair`, answered once the computer's user said yes. The computer's name. */
    private suspend fun askToPair(
        link: PairingLink,
        target: HostTarget,
        deviceKey: DeviceKey,
        onState: (PairingState) -> Unit,
    ): String =
        coroutineScope {
            val session = connector.connect(target, deviceKey, pair = true, scope = this)
            try {
                onState(PairingState.AwaitingApproval(link.name, link.pairCheck(deviceKey)))
                val body = buildJsonObject {
                    put("code", link.code)
                    put("name", deviceName)
                    put("platform", PLATFORM)
                }
                val ok = try {
                    session.call(EncryptedSession.PAIR, body, timing.pairMillis) as? JsonObject
                } catch (_: DeadlineExceeded) {
                    // The computer gives up after 90 s and declines; this side's longer wait ran out the same way.
                    throw RpcError(FORBIDDEN, DECLINED)
                } ?: malformed("pair answered without an object")
                if (ok.text("computerId") != link.computerId) throw identityChanged()
                ok.text("name")?.takeIf(String::isNotBlank) ?: link.name
            } finally {
                session.close()
            }
        }

    /**
     * The host saved this device when it answered `pair`: a link that drops right then mustn't cost the pairing, so
     * the confirmation is tried [CONFIRM_TRIES] times. Another key answering is never retried.
     */
    private suspend fun confirmPatiently(
        link: PairingLink,
        target: HostTarget,
        deviceKey: DeviceKey,
        name: String,
    ): PairedHost {
        repeat(CONFIRM_TRIES - 1) {
            try {
                return confirm(link, target, deviceKey, name)
            } catch (_: ConfirmFailed) {
                delay(CONFIRM_RETRY_MILLIS)
            }
        }
        return confirm(link, target, deviceKey, name)
    }

    /** After `4100`, a normal connection: the host must know this device now, and its `hello` names the computer. */
    private suspend fun confirm(
        link: PairingLink,
        target: HostTarget,
        deviceKey: DeviceKey,
        name: String,
    ): PairedHost =
        try {
            coroutineScope {
                val session = connector.connect(target, deviceKey, pair = false, scope = this)
                try {
                    val hello = session.call("hello", buildJsonObject {}, timing.callMillis) as? JsonObject
                        ?: malformed("hello answered without an object")
                    if (hello.text("computerId") != link.computerId) throw identityChanged()
                    PairedHost(
                        id = HostId(link.computerId),
                        name = hello.text("name")?.takeIf(String::isNotBlank) ?: name,
                        device = HostRef.deviceFromWire(hello.text("device")),
                        signKey = link.signKey,
                        urls = link.urls,
                        pairedAtMillis = clock.nowMillis(),
                    )
                } finally {
                    session.close()
                }
            }
        } catch (error: ProtocolException) {
            throw if (error.kind == ProtocolException.Kind.IdentityChanged) error else ConfirmFailed(error)
        } catch (error: IOException) {
            throw ConfirmFailed(error)
        }

    /** The pairing went through on the computer but this device still can't get in. */
    private class ConfirmFailed(
        cause: Exception,
    ) : IOException("Paired, but the normal connection was refused", cause)

    companion object {
        /** The name the computer shows for this device (the app's name, #11). */
        const val DEVICE_NAME = "Spot Bot"
        internal const val CONFIRM_TRIES = 3
        internal const val CONFIRM_RETRY_MILLIS = 2_000L
        private const val PLATFORM = "android"
        private const val FORBIDDEN = 403
        private const val BAD_REQUEST = 400
        private const val TOO_MANY = 429
        private const val UNAUTHORIZED = 4001
        private const val REVOKED = 4003
        private const val RATE_LIMITED = 4008
        private const val UNSUPPORTED_VERSION = 4400
        private const val PAIRING_EXPIRED = 4410

        // The host's fixed 403 messages, codync-host v2.58.3 host/src/remote/channel/pairing.rs.
        internal const val EXPIRED = "This pairing code expired. Show a new one on the computer."
        internal const val IN_AN_ACCOUNT = "This computer is in a Codync account. Sign in to that account to connect."
        internal const val DECLINED = "The computer didn't let this phone in."

        private fun identityChanged() =
            ProtocolException(ProtocolException.Kind.IdentityChanged, "This computer's identity changed")

        internal fun linkFailure(error: PairingLinkException): PairFailure =
            when (error.problem) {
                PairingLinkException.Problem.UpdateHost -> PairFailure.UPDATE_NEEDED
                else -> PairFailure.BAD_LINK
            }

        /**
         * The reviewed mapping onto the existing [PairFailure] values (#17 implementation plan). A 403 is told apart
         * only by the host's own fixed message; an unknown one, and a wait that ran out, read as [PairFailure.DENIED].
         */
        internal fun pairFailure(error: Throwable): PairFailure =
            when (error) {
                is ConfirmFailed -> PairFailure.UNREACHABLE
                is RpcError -> rpcFailure(error)
                is HostRejected -> rejectFailure(error.code)
                is ChannelClosed -> closeFailure(error.code)
                is SocketRefused -> PairFailure.UNREACHABLE
                // Another key answered: the link can't be trusted (PairFailure has no identity value; reviewed in #17).
                is ProtocolException ->
                    when (error.kind) {
                        ProtocolException.Kind.IdentityChanged -> PairFailure.BAD_LINK
                        else -> PairFailure.UNREACHABLE
                    }
                else -> PairFailure.UNREACHABLE
            }

        private fun rpcFailure(error: RpcError): PairFailure =
            when (error.status) {
                FORBIDDEN ->
                    when (error.hostMessage) {
                        EXPIRED -> PairFailure.EXPIRED
                        IN_AN_ACCOUNT -> PairFailure.IN_ACCOUNT
                        else -> PairFailure.DENIED
                    }
                // A host from before Android support turns the platform down (upstream HostConnector).
                BAD_REQUEST -> PairFailure.UPDATE_NEEDED
                TOO_MANY -> PairFailure.RATE_LIMITED
                else -> PairFailure.UNREACHABLE
            }

        private fun rejectFailure(code: String?): PairFailure =
            when (code) {
                "pairingClosed" -> PairFailure.CLOSED
                "rateLimited" -> PairFailure.RATE_LIMITED
                "unsupportedVersion" -> PairFailure.UPDATE_NEEDED
                else -> PairFailure.DENIED
            }

        private fun closeFailure(code: Int): PairFailure =
            when (code) {
                UNAUTHORIZED, REVOKED -> PairFailure.DENIED
                PAIRING_EXPIRED -> PairFailure.EXPIRED
                RATE_LIMITED -> PairFailure.RATE_LIMITED
                UNSUPPORTED_VERSION -> PairFailure.UPDATE_NEEDED
                else -> PairFailure.UNREACHABLE
            }
    }
}
