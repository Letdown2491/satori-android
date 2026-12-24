package io.github.letdown2491.satori.relay

import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Relays that live in the test: nothing here touches the network. */
class FakeRelays : OkHttpClient() {
    /** How a relay answers a connection: null opens it, a code refuses it with that HTTP error, 0 is unreachable. */
    @Volatile var refuse: (url: String) -> Int? = { null }

    /** Called with every message a relay gets. */
    @Volatile var onMessage: (socket: Socket, text: String) -> Unit = { _, _ -> }

    val sockets = CopyOnWriteArrayList<Socket>()
    private val network = Executors.newCachedThreadPool { Thread(it, "fake-relay").apply { isDaemon = true } }

    override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
        val socket = Socket(request, listener)
        sockets += socket
        network.execute {
            when (val code = refuse(socket.url)) {
                null -> { socket.open = true; listener.onOpen(socket, response(request, 101)) }
                0 -> listener.onFailure(socket, IOException("unreachable"), null)
                else -> listener.onFailure(socket, IOException("refused"), response(request, code))
            }
        }
        return socket
    }

    fun to(url: String) = sockets.filter { it.url == url }

    private fun response(request: Request, code: Int) =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("").build()

    inner class Socket(private val request: Request, val listener: WebSocketListener) : WebSocket {
        val url: String = request.url.toString().replaceFirst("https://", "wss://").trimEnd('/')
        val received = CopyOnWriteArrayList<String>()
        @Volatile var open = false
        @Volatile var closedByUs = false

        /** The relay sends [text]. */
        fun says(text: String) = listener.onMessage(this, text)

        /** The relay hangs up without a word. */
        fun drops() { open = false; listener.onFailure(this, IOException("reset"), null) }

        override fun request() = request
        override fun queueSize() = 0L
        override fun send(bytes: ByteString) = false
        override fun send(text: String): Boolean {
            if (!open) return false
            received += text
            network.execute { onMessage(this, text) }
            return true
        }
        override fun close(code: Int, reason: String?): Boolean { closedByUs = true; return true }
        override fun cancel() { open = false }
    }
}

/** Waits up to two seconds for something that happens on another thread. */
suspend fun eventually(what: String, check: () -> Boolean) {
    repeat(200) { if (check()) return; delay(10) }
    throw AssertionError("Never happened: $what")
}
