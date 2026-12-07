package io.github.letdown2491.satori.relay

import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A client built before a Tor switch must not make a direct request after it (review finding 7). */
class TorSwitchOldClientTest {
    private val web = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    private val reached = CountDownLatch(1)
    private val url get() = "http://127.0.0.1:${web.localPort}/"

    @Before fun start() {
        HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Off)
        thread(isDaemon = true) {
            try {
                while (true) web.accept().use { socket ->
                    reached.countDown()
                    val lines = socket.getInputStream().bufferedReader()
                    while (!lines.readLine().isNullOrEmpty()) { /* skip headers */ }
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                }
            } catch (_: IOException) {}
        }
    }

    @After fun stop() {
        HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Off)
        web.close()
    }

    private fun get(client: okhttp3.OkHttpClient) =
        client.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }

    @Test fun `a client works until Tor is switched`() {
        val client = HttpClientFactory.createHttpClient()
        get(client)
        assertTrue(reached.await(1, TimeUnit.SECONDS))
    }

    @Test fun `an old client refuses new synchronous calls after Tor turns on`() {
        val client = HttpClientFactory.createHttpClient()
        HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Pending)
        assertThrows(IOException::class.java) { get(client) }
        assertFalse(reached.await(200, TimeUnit.MILLISECONDS))
    }

    @Test fun `an old client also stays stopped after Tor turns off again`() {
        HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Pending)
        val client = HttpClientFactory.createHttpClient()
        HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Off)
        assertThrows(IOException::class.java) { get(client) }
        assertFalse(reached.await(200, TimeUnit.MILLISECONDS))
    }
}
