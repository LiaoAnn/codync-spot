package dev.codyncspot.connection

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The OkHttp adapter against a local MockWebServer (no host, no network beyond loopback). */
class OkHttpSocketDialerTest {
    private val server = MockWebServer()

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun base() = server.url("/").toString().removeSuffix("/")

    private fun upgrade(onOpen: (WebSocket) -> Unit = {}) =
        MockResponse().withWebSocketUpgrade(
            object : WebSocketListener() {
                override fun onOpen(
                    webSocket: WebSocket,
                    response: Response,
                ) = onOpen(webSocket)

                override fun onMessage(
                    webSocket: WebSocket,
                    text: String,
                ) {
                    webSocket.send("echo:$text")
                }

                // A server answers the client's close, so MockWebServer can shut down.
                override fun onClosing(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String,
                ) {
                    webSocket.close(code, null)
                }
            },
        )

    @Test
    fun dialsTheChannelPathAndExchangesText() =
        runBlocking {
            server.enqueue(upgrade())
            val socket = OkHttpSocketDialer().dial(base())
            assertEquals("/channel?v=1", server.takeRequest().path)
            socket.send("hi")
            assertEquals("echo:hi", withTimeout(5_000) { socket.receive() })
            socket.close()
            socket.close()
        }

    @Test
    fun aProtocolErrorsCloseCodeReachesTheHost() =
        runBlocking {
            val closed = java.util.concurrent.ArrayBlockingQueue<Int>(1)
            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            closed.offer(code)
                            webSocket.close(code, null)
                        }
                    },
                ),
            )
            val socket = OkHttpSocketDialer().dial(base())
            socket.close(4002)
            assertEquals(4002, closed.poll(5, TimeUnit.SECONDS))
        }

    @Test
    fun theHostsCloseCodeComesThrough() =
        runBlocking {
            server.enqueue(upgrade { it.close(4003, null) })
            val socket = OkHttpSocketDialer().dial(base())
            val error = runCatching { withTimeout(5_000) { socket.receive() } }.exceptionOrNull()
            assertEquals(4003, (error as ChannelClosed).code)
            socket.close()
        }

    @Test
    fun aPlainHttpAnswerIsRefusedWithoutTheAddressInTheMessage() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(426).setBody("secret body"))
            val error = runCatching { OkHttpSocketDialer().dial(base()) }.exceptionOrNull()
            assertEquals(426, (error as SocketRefused).status)
            assertFalse(error.message.orEmpty().contains(server.hostName))
            assertFalse(error.message.orEmpty().contains("secret"))
        }

    @Test
    fun nothingListeningIsAnIOExceptionThatNamesNoAddress() =
        runBlocking {
            val port = ServerSocket(0).use { it.localPort }
            val error = runCatching { OkHttpSocketDialer().dial("http://127.0.0.1:$port") }.exceptionOrNull()
            assertTrue(error is IOException)
            // Coroutines may wrap it in a copy of itself (stack trace recovery); no link of the chain names it.
            val chain = generateSequence(error) { it.cause }.toList()
            assertTrue(chain.all { it is IOException && !it.message.orEmpty().contains("127.0.0.1") })
        }

    @Test
    fun binaryMessagesEndTheChannel() =
        runBlocking {
            ServerSocket(0).use { listener ->
                val done = CountDownLatch(1)
                // One unmasked binary frame (opcode 2) holding "bytes", as a server sends it.
                val binary = byteArrayOf(0x82.toByte(), 5) + "bytes".toByteArray()
                thread(isDaemon = true) { rawServer(listener, done, binary) }
                val socket = OkHttpSocketDialer().dial("http://127.0.0.1:${listener.localPort}")
                val error = runCatching { withTimeout(5_000) { socket.receive() } }.exceptionOrNull()
                assertTrue(error is IOException)
                socket.close()
                done.countDown()
            }
        }

    @Test
    fun theDefaultClientPingsEvery15SecondsAndHasNoReadTimeout() {
        val client = OkHttpSocketDialer.defaultClient()
        assertEquals(15_000, client.pingIntervalMillis)
        assertEquals(0, client.readTimeoutMillis)
        assertEquals(10_000, client.connectTimeoutMillis)
    }

    @Test
    fun aHealthyIdleChannelSurvivesManyPingsWithoutAnyMessage() =
        runBlocking {
            val opened = CountDownLatch(1)
            var serverSide: WebSocket? = null
            server.enqueue(
                upgrade {
                    serverSide = it
                    opened.countDown()
                },
            )
            val client = OkHttpClient.Builder().pingInterval(
                100,
                TimeUnit.MILLISECONDS,
            ).readTimeout(0, TimeUnit.SECONDS).build()
            val socket = OkHttpSocketDialer(client).dial(base())
            assertTrue(opened.await(5, TimeUnit.SECONDS))
            Thread.sleep(1_000)
            serverSide!!.send("still here")
            assertEquals("still here", withTimeout(5_000) { socket.receive() })
            socket.close()
        }

    @Test
    fun aBlackholedChannelFailsByMissedPongs() =
        runBlocking {
            ServerSocket(0).use { listener ->
                val done = CountDownLatch(1)
                thread(isDaemon = true) { rawServer(listener, done) }
                val client = OkHttpClient.Builder().pingInterval(
                    100,
                    TimeUnit.MILLISECONDS,
                ).readTimeout(0, TimeUnit.SECONDS).build()
                val socket = OkHttpSocketDialer(client).dial("http://127.0.0.1:${listener.localPort}")
                val started = System.nanoTime()
                val error = runCatching { withTimeout(5_000) { socket.receive() } }.exceptionOrNull()
                assertTrue("missed pongs fail the link: $error", error is IOException)
                assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3))
                done.countDown()
            }
        }

    /** Answers the upgrade, writes [then], and never reads or writes again ([then] empty: a peer that vanished). */
    private fun rawServer(
        listener: ServerSocket,
        done: CountDownLatch,
        then: ByteArray = ByteArray(0),
    ) {
        listener.accept().use { peer ->
            val reader = peer.getInputStream().bufferedReader()
            val key = generateSequence { reader.readLine() }
                .takeWhile { it.isNotEmpty() }
                .first { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }
                .substringAfter(':')
                .trim()
            val accept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
            )
            peer.getOutputStream().write(
                (
                    "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Accept: $accept\r\n\r\n"
                    ).toByteArray() + then,
            )
            peer.getOutputStream().flush()
            done.await(10, TimeUnit.SECONDS)
        }
    }
}
