package io.github.letdown2491.satori.repo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class BlossomDownloaderTest {
    private fun answering(code: Int, body: ByteArray) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(code).message("").body(body.toResponseBody()).build()
    }.build()

    private suspend fun download(code: Int, size: Int): ByteArray? {
        val client = answering(code, ByteArray(size))
        return BlossomDownloader({ client }, maxBytes = 10).download("https://one.example/x")
    }

    @Test fun `only a successful answer within the limit is kept`() = runBlocking {
        assertArrayEquals(ByteArray(10), download(200, 10))
        assertSame(BlossomDownloader.TOO_LARGE, download(200, 11))
        assertNull(download(404, 5))
    }

    @Test fun `a player only gets an address that answers with a file`() = runBlocking {
        suspend fun plays(code: Int, type: String): Boolean {
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                assertEquals("bytes=0-0", chain.request().header("Range"))
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).header("Content-Type", type)
                    .code(code).message("").body(ByteArray(1).toResponseBody()).build()
            }.build()
            return BlossomDownloader({ client }).plays("https://one.example/x")
        }
        assertTrue(plays(206, "video/mp4"))
        // Some servers send the whole file, or don't know its type.
        assertTrue(plays(200, "application/octet-stream"))
        assertFalse(plays(200, "text/html; charset=utf-8"))
        assertFalse(plays(404, "video/mp4"))
    }

    @Test fun `cancelling stops a download the server is stalling`() = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val client = OkHttpClient()
            val job = launch {
                BlossomDownloader({ client }).download("http://127.0.0.1:${server.localPort}/x")
            }
            // Accepted, then never answered: without closing the connection this lasts 20 seconds.
            withContext(Dispatchers.IO) { server.accept() }.use {
                val started = System.nanoTime()
                job.cancelAndJoin()
                assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
            }
        }
    }
}
