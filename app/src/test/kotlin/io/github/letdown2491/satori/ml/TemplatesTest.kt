package io.github.letdown2491.satori.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplatesTest {
    @Test
    fun `key ignores referral codes and lookalikes`() {
        val a = "🎁 Unbox your Solana Gift: Free SOL inside! https://ai.solhub.cc/?ref=q4boav " +
            "💡 Limited slots available. Hurry up!"
        val b = "🎁 UnboХ Ꭹour SolᎪna Gift: Free SOL inside! https://ai.solhub.cc/?ref=rwc759 " +
            "💡 Limited slots ΑvailΑВlᎬ. HurrΥ up!"
        assertNotNull(Templates.key(a))
        assertEquals(Templates.key(a), Templates.key(b))
    }

    @Test
    fun `short messages are never templates`() {
        assertNull(Templates.key("gm nostr"))
    }

    @Test
    fun `different links make different messages`() {
        val text = "This is a long enough message to be a template for sure, look here "
        assertTrue(Templates.key(text + "https://a.example/x") != Templates.key(text + "https://b.example/x"))
    }

    @Test
    fun `flags at three accounts`() {
        val templates = Templates()
        val key = Templates.key("this is a long enough message to be a template for sure ok")!!
        assertFalse(templates.record(key, "a"))
        assertFalse(templates.record(key, "a"))
        assertFalse(templates.record(key, "b"))
        assertTrue(templates.record(key, "c"))
        assertTrue(templates.record(key, "a"))
    }
}
