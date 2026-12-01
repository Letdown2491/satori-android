package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlossomAuthTest {

    private val sha256 = "a".repeat(64)

    @Test
    fun mediaEndpointUsesMediaAuthorizationAction() {
        val tags = Blossom.authTags(sha256, Blossom.AuthAction.MEDIA)

        assertEquals(listOf("t", "media"), tags[0])
        assertEquals(listOf("x", sha256), tags[1])
        assertEquals("expiration", tags[2][0])
        assertTrue(tags[2][1].toLong() > System.currentTimeMillis() / 1000)
    }

    @Test
    fun uploadEndpointUsesUploadAuthorizationAction() {
        val tags = Blossom.authTags(sha256, Blossom.AuthAction.UPLOAD)

        assertEquals(listOf("t", "upload"), tags[0])
        assertEquals(listOf("x", sha256), tags[1])
        assertEquals("expiration", tags[2][0])
        assertTrue(tags[2][1].toLong() > System.currentTimeMillis() / 1000)
    }

    @Test
    fun headerIsUrlSafeBase64WithoutPadding() {
        // Different lengths cover every padding case, and the text needs URL-safe characters
        for (content in listOf("???>>>", "???>>>a", "???>>>ab", "\u00ff\u00fe\u07ff")) {
            val event = NostrEvent("a".repeat(64), "b".repeat(64), 1, Blossom.KIND_AUTH, emptyList(), content, "c".repeat(128))
            val header = Blossom.encodeAuthHeader(event)

            assertTrue(header.startsWith("Nostr "))
            val token = header.removePrefix("Nostr ")
            assertTrue(token.matches(Regex("[A-Za-z0-9_-]+")))
            assertEquals(event.toJson(), String(java.util.Base64.getUrlDecoder().decode(token), Charsets.UTF_8))
        }
    }

    @Test
    fun tokenIsCreatedInThePast() {
        assertTrue(Blossom.authCreatedAt() < System.currentTimeMillis() / 1000)
    }
}
