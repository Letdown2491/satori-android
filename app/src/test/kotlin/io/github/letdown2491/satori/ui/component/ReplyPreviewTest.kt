package io.github.letdown2491.satori.ui.component

import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyPreviewTest {
    private fun post(content: String, tags: List<List<String>> = emptyList()) =
        NostrEvent(id = "id", pubkey = "author", created_at = 1, kind = 1, tags = tags, content = content, sig = "")

    private fun preview(event: NostrEvent?, muted: Boolean = false) = replyPreview(event) { muted }

    @Test
    fun `text is shown on one line`() {
        assertEquals("First line second line", preview(post("First line\n\n  second line ")))
    }

    @Test
    fun `links and mentions are left out`() {
        assertEquals("Look at this", preview(post("Look at nostr:npub1abc this https://example.com/a.jpg")))
        assertNull(preview(post("https://example.com/a.jpg")))
    }

    @Test
    fun `posts with content warnings are not shown`() {
        assertNull(preview(post("Hidden", listOf(listOf("content-warning", "reason")))))
        assertNull(preview(post("Hidden", listOf(listOf("content-warning")))))
    }

    @Test
    fun `muted and missing posts are not shown`() {
        assertNull(preview(post("Muted"), muted = true))
        assertNull(preview(null))
    }
}
