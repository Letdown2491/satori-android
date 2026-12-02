package io.github.letdown2491.satori.relay

import okhttp3.ResponseBody
import okio.Buffer
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Reads response bodies with a size limit, checked while reading, so a server can't make Satori
 * run out of memory or disk. `Content-Length` isn't trusted, and OkHttp has already decompressed
 * the data, so the limit applies to the real size.
 */
internal object LimitedBody {
    const val KB = 1024L
    const val MB = 1024L * 1024L

    class TooLargeException(limit: Long) : IOException("The response is larger than $limit bytes")

    fun bytes(body: ResponseBody, limit: Long): ByteArray {
        val buffer = Buffer()
        read(body, limit) { chunk -> buffer.write(chunk) }
        return buffer.readByteArray()
    }

    fun string(body: ResponseBody, limit: Long): String {
        val charset = body.contentType()?.charset() ?: Charsets.UTF_8
        return String(bytes(body, limit), charset)
    }

    /** At most the first [limit] bytes, without reading the rest. For pages where only the start matters. */
    fun prefix(body: ResponseBody, limit: Long): String {
        val source = body.source()
        val buffer = Buffer()
        while (buffer.size < limit) {
            if (source.read(buffer, limit - buffer.size) == -1L) break
        }
        return buffer.readUtf8()
    }

    fun copyTo(body: ResponseBody, output: OutputStream, limit: Long) {
        read(body, limit) { chunk -> output.write(chunk) }
    }

    /** SHA-256 of the whole body in hex, without keeping it in memory. */
    fun sha256Hex(body: ResponseBody, limit: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        read(body, limit) { chunk -> digest.update(chunk) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private inline fun read(body: ResponseBody, limit: Long, onChunk: (ByteArray) -> Unit) {
        val source = body.source()
        val chunk = Buffer()
        var total = 0L
        while (true) {
            val read = source.read(chunk, 8 * KB)
            if (read == -1L) break
            total += read
            if (total > limit) throw TooLargeException(limit)
            onChunk(chunk.readByteArray())
        }
    }
}
