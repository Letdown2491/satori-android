package io.github.letdown2491.satori.nostr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class Nip57HttpTest {
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val url = "http://127.0.0.1:${server.localPort}/lnurlp"
    private val open = mutableListOf<Socket>()

    @After fun close() {
        open.forEach { conn -> try { conn.close() } catch (_: Exception) {} }
        server.close()
    }

    /** Answers one request with [status] and [body], or never answers if [body] is null. */
    private fun serve(status: Int = 200, body: String? = "{}") = thread(isDaemon = true) {
        val socket = server.accept().also { synchronized(open) { open += it } }
        val input = socket.getInputStream().bufferedReader()
        while (input.readLine()?.isNotEmpty() == true) { }
        if (body == null) return@thread
        val bytes = body.toByteArray()
        socket.getOutputStream().write(
            "HTTP/1.1 $status X\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray() + bytes
        )
        socket.close()
    }

    @Test
    fun `returns the body of a successful response`() = runBlocking {
        serve(body = """{"pr":"lnbc1"}""")
        assertEquals("""{"pr":"lnbc1"}""", Nip57.getJson(OkHttpClient(), url))
    }

    @Test
    fun `returns null for an error response`() = runBlocking {
        serve(status = 500, body = "oops")
        assertNull(Nip57.getJson(OkHttpClient(), url))
    }

    @Test
    fun `gives up on a server that stops responding`() {
        serve(body = null)
        val client = OkHttpClient.Builder().callTimeout(500, TimeUnit.MILLISECONDS).build()
        val error = runCatching { runBlocking { Nip57.getJson(client, url) } }.exceptionOrNull()
        assertTrue(error is InterruptedIOException || error is IOException)
    }

    @Test
    fun `cancelling stops the request`() = runBlocking {
        serve(body = null)
        val client = OkHttpClient()
        val request = async { Nip57.getJson(client, url) }
        delay(200)
        request.cancel()
        val error = runCatching { request.await() }.exceptionOrNull()
        assertTrue(error is CancellationException)
        // The call was cancelled, not left running in the background
        repeat(20) { if (client.dispatcher.runningCallsCount() == 0) return@runBlocking; delay(50) }
        assertEquals(0, client.dispatcher.runningCallsCount())
    }
}
