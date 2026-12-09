package dev.codyncspot.connection

import dev.codyncspot.data.PairedHost
import dev.codyncspot.model.HostId
import dev.codyncspot.protocol.Base64Url
import dev.codyncspot.protocol.Crypto
import dev.codyncspot.protocol.Frame
import dev.codyncspot.protocol.FrameCodec
import dev.codyncspot.protocol.Ids
import dev.codyncspot.protocol.XWing
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.Collections

/**
 * The host side of remote-relay sections 6.1–6.5 in memory, for tests: a fixed, public test signing key (never a
 * real host's), sockets handed to the test as [HostSide]s, which the test drives step by step.
 */
internal class FakeHost(
    seedByte: Int,
) {
    val seed = ByteArray(Crypto.KEY_SIZE) { seedByte.toByte() }
    val signPublic: ByteArray = Crypto.signingPublic(seed)
    val signKey: String = Base64Url.encode(signPublic)
    val computerId: String = Ids.computerId(signPublic)
    private val accepted = Channel<HostSide>(Channel.UNLIMITED)

    fun paired(vararg urls: String) = PairedHost(HostId(computerId), "Fake", null, signKey, urls.toList(), 0)

    /** The next connection the device opened to this host. */
    suspend fun accept(): HostSide = accepted.receive()

    fun pending(): HostSide? = accepted.tryReceive().getOrNull()

    fun connect(url: String): ChannelSocket = Pipe(url).also { accepted.trySend(HostSide(this, it)) }.device
}

/** One in-memory WebSocket: what the device sends goes to [toHost], what the host sends to [toDevice]. */
internal class Pipe(
    val url: String,
) {
    val toHost = Channel<String>(Channel.UNLIMITED)
    val toDevice = Channel<String>(Channel.UNLIMITED)

    @Volatile var deviceClosed: Int? = null

    val device = object : ChannelSocket {
        override suspend fun send(text: String) {
            if (deviceClosed != null || toHost.trySend(text).isFailure) throw IOException("closed")
        }

        override suspend fun receive(): String = toDevice.receive()

        override fun close(code: Int) {
            if (deviceClosed == null) deviceClosed = code
            toHost.close()
            toDevice.cancel()
        }
    }
}

/** The host's end of one connection. */
internal class HostSide(
    private val host: FakeHost,
    val pipe: Pipe,
) {
    private var codec: FrameCodec? = null

    suspend fun receiveWire(): JsonObject = parseObject(pipe.toHost.receive())

    /** Reads `hello` and answers `welcome` signed with [signSeed] (the host's own key unless a test swaps it). */
    suspend fun handshake(signSeed: ByteArray = host.seed): JsonObject {
        val hello = receiveWire()
        val ek = Base64Url.decode(hello.text("ek")!!)
        val nonce = Base64Url.decode(hello.text("n")!!)
        val dk = Base64Url.decode(hello.text("dk")!!)
        val cid = Base64Url.decode(host.computerId)
        val encapsulated = XWing.encapsulate(ek)
        val transcript = Crypto.transcriptHash(cid, dk, ek, nonce, encapsulated.ciphertext)
        val prk = Crypto.hkdfExtract(transcript, encapsulated.secret)
        codec = FrameCodec(Crypto.hkdfExpand(prk, "codync/h2d/v2"), Crypto.hkdfExpand(prk, "codync/d2h/v2"))
        sendRaw(
            buildJsonObject {
                put("t", "welcome")
                put("v", 2)
                put("ct", Base64Url.encode(encapsulated.ciphertext))
                put("sig", Base64Url.encode(Crypto.sign(signSeed, transcript)))
            }.toString(),
        )
        return hello
    }

    /** A plaintext `reject`, then the close the host sends after it. */
    fun reject(
        code: String,
        closeCode: Int,
        version: String? = null,
    ) {
        sendRaw(
            buildJsonObject {
                put("t", "reject")
                put("code", code)
                put("message", "refused")
                if (version != null) put("version", version)
            }.toString(),
        )
        close(closeCode)
    }

    fun sendRaw(text: String) {
        pipe.toDevice.trySend(text)
    }

    fun close(code: Int) {
        pipe.toDevice.close(ChannelClosed(code))
    }

    /** The next whole inner message from the device, or null once it closed. */
    suspend fun receiveInner(): JsonObject? {
        while (true) {
            val text = pipe.toHost.receiveCatching().getOrNull() ?: return null
            val opened = requireNotNull(codec).open(Frame.parse(parseObject(text))) ?: continue
            return parseObject(opened.toString(Charsets.UTF_8))
        }
    }

    fun sendInner(message: JsonObject) {
        for (frame in requireNotNull(codec).seal(message.toString().toByteArray())) sendRaw(frame.toJson().toString())
    }

    fun ok(
        request: JsonObject,
        body: JsonElement,
    ) = sendInner(
        buildJsonObject {
            put("id", request.id())
            put("ok", body)
        },
    )

    fun err(
        request: JsonObject,
        status: Int,
        message: String,
    ) = sendInner(
        buildJsonObject {
            put("id", request.id())
            put(
                "err",
                buildJsonObject {
                    put("status", status)
                    put("message", message)
                },
            )
        },
    )

    fun event(
        subscription: JsonObject,
        event: JsonObject,
    ) = sendInner(
        buildJsonObject {
            put("id", subscription.id())
            put("ev", event)
        },
    )

    /** Handshake, answer `hello` with [name]/[device], and return the `events` subscription request. */
    suspend fun serveUntilSubscribed(
        name: String = "Desk",
        device: String? = "macmini",
    ): JsonObject {
        handshake()
        val hello = requireNotNull(receiveInner())
        check(hello.text("m") == "hello") { "expected hello, got $hello" }
        ok(
            hello,
            buildJsonObject {
                put("computerId", host.computerId)
                put("name", name)
                if (device != null) put("device", device)
            },
        )
        return requireNotNull(receiveInner())
    }
}

internal fun JsonObject.id(): Long = getValue("id").jsonPrimitive.long

internal fun JsonObject.body(): JsonObject = getValue("b") as JsonObject

internal fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()

/** A [SocketDialer] over [FakeHost]s by address; others don't answer ([IOException]) or, in [silent], never do. */
internal class FakeDialer(
    private val routes: Map<String, FakeHost>,
    private val silent: Set<String> = emptySet(),
) : SocketDialer {
    val dialed: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override suspend fun dial(url: String): ChannelSocket {
        dialed += url
        if (url in silent) awaitCancellation()
        return routes[url]?.connect(url) ?: throw IOException("unreachable")
    }
}

internal fun hostHello(
    rev: Long,
    catchUp: Long,
) = buildJsonObject {
    put("type", "hello")
    put("rev", rev)
    put("catchUp", catchUp)
}

internal fun botEvent(
    id: String,
    rev: Long,
    name: String = id,
    status: String = "idle",
) = buildJsonObject {
    put("type", "bot")
    put("rev", rev)
    put(
        "bot",
        buildJsonObject {
            put("id", id)
            put("name", name)
            put("status", status)
        },
    )
}
