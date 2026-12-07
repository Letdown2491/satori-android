package io.github.letdown2491.satori.relay

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class TorDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val web = ServerSocket(0, 5, loopback)
    private val webReached = CountDownLatch(1)
    @Volatile private var status = "200 OK"
    private lateinit var target: File

    @Before fun start() {
        target = File(folder.root, "avatar").apply { writeText("old") }
        thread(isDaemon = true) {
            ignoreClosed {
                while (true) web.accept().use { socket ->
                    webReached.countDown()
                    val lines = socket.getInputStream().bufferedReader()
                    while (!lines.readLine().isNullOrEmpty()) { /* skip headers */ }
                    socket.getOutputStream().write(
                        "HTTP/1.1 $status\r\nContent-Length: 3\r\nConnection: close\r\n\r\nnew".toByteArray()
                    )
                }
            }
        }
    }

    @After fun stop() {
        HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Off)
        web.close()
    }

    private val url get() = "http://127.0.0.1:${web.localPort}/a.png"

    // The test server is local and uses plain HTTP, which the default client refuses, so these
    // tests use a client without that protection. It's built at call time, after any Tor change.
    private fun download() = HttpClientFactory.download(url, target, HttpClientFactory.createHttpClient())

    private fun assertOldFileKept() {
        assertEquals("old", target.readText())
        assertEquals(listOf("avatar"), folder.root.list()!!.toList())
    }

    @Test fun `downloads directly when Tor is off`() {
        download()
        assertEquals("new", target.readText())
        assertEquals(listOf("avatar"), folder.root.list()!!.toList())
    }

    @Test fun `the default client refuses local addresses`() {
        assertThrows(IOException::class.java) { HttpClientFactory.download(url, target) }
        assertFalse(webReached.await(200, TimeUnit.MILLISECONDS))
        assertOldFileKept()
    }

    @Test fun `the default client doesn't connect to a local IP address over HTTPS`() {
        val https = "https://127.0.0.1:${web.localPort}/a.png"
        assertThrows(IOException::class.java) { HttpClientFactory.download(https, target) }
        assertFalse(webReached.await(200, TimeUnit.MILLISECONDS))
        assertOldFileKept()
    }

    @Test fun `an error page doesn't replace the old file`() {
        status = "404 Not Found"
        assertThrows(IOException::class.java) { download() }
        assertOldFileKept()
    }

    @Test fun `nothing connects directly while Tor is starting`() {
        HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Pending)
        assertThrows(IOException::class.java) { download() }
        assertFalse(webReached.await(200, TimeUnit.MILLISECONDS))
        assertOldFileKept()
    }

    @Test fun `uses the Tor proxy when Tor is on`() {
        val proxyReached = CountDownLatch(1)
        ServerSocket(0, 5, loopback).use { proxy ->
            thread(isDaemon = true) {
                ignoreClosed {
                    while (true) proxy.accept().use {
                        it.getInputStream().read()
                        proxyReached.countDown()
                    }
                }
            }
            HttpClientFactory.setTorSocks(HttpClientFactory.TorSocks.Ready(proxy.localPort))
            assertThrows(IOException::class.java) { download() }
            assertTrue(proxyReached.await(2, TimeUnit.SECONDS))
            assertFalse(webReached.await(200, TimeUnit.MILLISECONDS))
            assertOldFileKept()
        }
    }
}

/** Runs a test server loop, which ends with an exception when its socket is closed. */
private inline fun ignoreClosed(block: () -> Unit) {
    try { block() } catch (_: Exception) {}
}
