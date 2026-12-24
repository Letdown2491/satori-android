package io.github.letdown2491.satori.repo

import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import java.net.ServerSocket
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BlossomUploaderTest {
    private val sent = mutableListOf<String>()
    private val body = ByteArray(3).toRequestBody("image/jpeg".toMediaType())

    /** Records each request as "path token". [answer] gives a status code and an X-Reason. */
    private fun uploader(answer: (path: String, token: String) -> Pair<Int, String?>): BlossomUploader {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request: Request = chain.request()
            val path = request.url.encodedPath
            val token = request.header("Authorization")!!
            assertEquals("hash", request.header("X-SHA-256"))
            assertEquals("image/jpeg", request.body!!.contentType().toString())
            sent += "$path $token"
            val (code, reason) = answer(path, token)
            Response.Builder().request(request).protocol(Protocol.HTTP_2).code(code).message("")
                .apply { if (reason != null) header("X-Reason", reason) }
                .body("""{"url":"https://one.example$path"}""".toResponseBody()).build()
        }.build()
        return BlossomUploader({ client })
    }

    private fun media(uploader: BlossomUploader) = runBlocking {
        uploader.uploadMedia("https://one.example/", body, "hash", listOf("m-std", "m-url")) { listOf("u-std", "u-url") }
    }

    private fun failure(block: () -> Unit) = assertThrows(Exception::class.java) { block() }.message

    @Test fun `an accepted token is sent once`() {
        assertEquals("https://one.example/media", media(uploader { _, _ -> 200 to null }))
        assertEquals(listOf("/media m-std"), sent)
    }

    @Test fun `a refused token is tried again in the other encoding`() {
        for (code in listOf(400, 401)) {
            sent.clear()
            val url = media(uploader { _, token -> (if (token == "m-url") 200 else code) to null })
            assertEquals("https://one.example/media", url)
            assertEquals(listOf("/media m-std", "/media m-url"), sent)
        }
    }

    @Test fun `a token refused in both encodings never goes to upload, and the first reason is shown`() {
        val message = failure { media(uploader { _, token -> 401 to "refused $token" }) }
        assertEquals("401 refused m-std", message)
        assertEquals(listOf("/media m-std", "/media m-url"), sent)
    }

    @Test fun `other refusals aren't retried`() {
        assertEquals("403 not a member", failure { media(uploader { _, _ -> 403 to "not a member" }) })
        assertEquals(listOf("/media m-std"), sent)
    }

    @Test fun `without media, upload is used with its own token`() {
        assertEquals("https://one.example/upload", media(uploader { path, _ -> (if (path == "/media") 404 else 200) to null }))
        assertEquals(listOf("/media m-std", "/upload u-std"), sent)
    }

    @Test fun `encrypted files only use upload, with both encodings`() {
        val url = runBlocking {
            uploader { _, token -> (if (token == "u-url") 200 else 400) to null }
                .upload("https://one.example", body, "hash", listOf("u-std", "u-url"))
        }
        assertEquals("https://one.example/upload", url)
        assertEquals(listOf("/upload u-std", "/upload u-url"), sent)
    }

    @Test fun `a file refused for what it is isn't sent twice`() {
        assertEquals("400 file type not allowed", failure { media(uploader { _, _ -> 400 to "file type not allowed" }) })
        assertEquals(listOf("/media m-std"), sent)
        sent.clear()
        media(uploader { _, token -> if (token == "m-url") 200 to null else 400 to "invalid base64" })
        assertEquals(listOf("/media m-std", "/media m-url"), sent)
    }

    @Test fun `cancelling stops an upload the server is stalling`() = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val client = OkHttpClient()
            var failure: Throwable? = null
            val job = launch(Dispatchers.Default) {
                try {
                    BlossomUploader({ client }).upload("http://127.0.0.1:${server.localPort}", body, "hash", listOf("a", "b"))
                } catch (e: Throwable) { failure = e }
            }
            withContext(Dispatchers.IO) { server.accept() }.use {
                assertNotNull(withTimeoutOrNull(2_000) { job.cancelAndJoin() })
            }
            assertTrue(failure is CancellationException)
        }
    }
}
