package io.github.letdown2491.satori.relay

import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

class LimitedBodyTest {

    @Test
    fun `reads a body within the limit`() {
        assertEquals("hello", LimitedBody.string("hello".toResponseBody(), 5))
    }

    @Test
    fun `fails a body over the limit`() {
        assertThrows(LimitedBody.TooLargeException::class.java) {
            LimitedBody.bytes(ByteArray(11).toResponseBody(), 10)
        }
    }

    @Test
    fun `ignores a Content-Length that is too small`() {
        // asResponseBody with a wrong length: the real data is larger than claimed.
        val body = Buffer().write(ByteArray(100)).asResponseBody(contentLength = 5)
        assertThrows(LimitedBody.TooLargeException::class.java) { LimitedBody.bytes(body, 50) }
    }

    @Test
    fun `stops an endless body sent in small chunks`() {
        val endless = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long { sink.writeByte(1); return 1 }
            override fun timeout() = Timeout.NONE
            override fun close() {}
        }
        val body = endless.buffer().asResponseBody()
        assertThrows(LimitedBody.TooLargeException::class.java) {
            LimitedBody.copyTo(body, ByteArrayOutputStream(), 64 * 1024)
        }
    }

    @Test
    fun `prefix reads only the start`() {
        val text = "a".repeat(100_000)
        assertEquals(32 * 1024, LimitedBody.prefix(text.toResponseBody(), 32 * 1024L).length)
    }

    @Test
    fun `hashes without a size problem below the limit`() {
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            LimitedBody.sha256Hex("hello".toResponseBody(), 1024)
        )
    }
}
