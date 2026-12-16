package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which replies and comments belong under a post (#75), the same rule as desktop's (D168). */
class ConversationScopeTest {
    private val author = "a".repeat(64)

    private fun ev(id: String, kind: Int, tags: List<List<String>> = emptyList(), pubkey: String = author) =
        NostrEvent(id = id, pubkey = pubkey, created_at = 1L, kind = kind, tags = tags, content = "", sig = "")

    private val note = ev("root", 1)

    /** What joins the conversation from [found], arriving in that order. */
    private fun ConversationScope.members(found: List<NostrEvent>): List<NostrEvent> =
        ConversationGatherer(this).let { g -> found.flatMap { g.offer(it) } }
    private val photo = ev("photo", 20, listOf(listOf("d", "beach")))
    private val photoAddress = "20:$author:beach"

    @Test fun `a post that can be edited is also found by its address`() {
        assertEquals(photoAddress, ConversationScope.of(photo).address)
        assertEquals("22:$author:x", ConversationScope.of(ev("v", 22, listOf(listOf("d", "x")))).address)
        assertEquals("30023:$author:essay", ConversationScope.of(ev("art", 30023, listOf(listOf("d", "essay")))).address)
        assertNull(ConversationScope.of(ev("p2", 20)).address) // no d tag
        assertNull(ConversationScope.of(note).address)
        assertNull(ConversationScope.of(ev("c", Nip22.KIND_COMMENT, listOf(listOf("d", "x")))).address) // a comment has no address
    }

    @Test fun `it asks by id and by address, upper and lower case`() {
        val filters = ConversationScope.of(photo).filters()
        assertTrue(filters.any { it.eTags == listOf("photo") && it.kinds!!.containsAll(listOf(1, Nip22.KIND_COMMENT)) })
        assertTrue(filters.any { it.bigETags == listOf("photo") })
        assertTrue(filters.any { it.bigATags == listOf(photoAddress) })
        assertTrue(filters.any { it.aTags == listOf(photoAddress) })
        // A note has no address to ask by.
        assertTrue(ConversationScope.of(note).filters().none { it.aTags != null || it.bigATags != null })
    }

    @Test fun `comments that name the post by address belong`() {
        val scope = ConversationScope.of(photo)
        val top = ev("c1", Nip22.KIND_COMMENT, listOf(listOf("A", photoAddress), listOf("a", photoAddress), listOf("K", "20")))
        val other = ev("c2", Nip22.KIND_COMMENT, listOf(listOf("A", "20:$author:other")))
        assertEquals(setOf("c1"), scope.members(listOf(top, other)).map { it.id }.toSet())
    }

    @Test fun `replies that only name their parent belong through it, however deep`() {
        val scope = ConversationScope.of(photo)
        val top = ev("c1", Nip22.KIND_COMMENT, listOf(listOf("E", "photo"), listOf("e", "photo")))
        val second = ev("c2", Nip22.KIND_COMMENT, listOf(listOf("e", "c1")))
        val third = ev("c3", Nip22.KIND_COMMENT, listOf(listOf("e", "c2")))
        val stranger = ev("x", Nip22.KIND_COMMENT, listOf(listOf("e", "elsewhere")))
        // Order doesn't matter: the deepest can arrive first.
        val members = scope.members(listOf(third, stranger, second, top)).map { it.id }.toSet()
        assertEquals(setOf("c1", "c2", "c3"), members)
    }

    @Test fun `note replies follow NIP-10 and quotes don't count`() {
        val scope = ConversationScope.of(note)
        val reply = ev("r1", 1, listOf(listOf("e", "root", "", "root")))
        val deeper = ev("r2", 1, listOf(listOf("e", "root", "", "root"), listOf("e", "r1", "", "reply")))
        val quote = ev("q", 1, listOf(listOf("e", "root", "", "mention"), listOf("q", "root")))
        assertEquals(setOf("r1", "r2"), scope.members(listOf(reply, deeper, quote)).map { it.id }.toSet())
    }

    @Test fun `a loop is safe and every reply appears once`() {
        val scope = ConversationScope.of(note)
        val a = ev("a", Nip22.KIND_COMMENT, listOf(listOf("E", "root"), listOf("e", "b")))
        val b = ev("b", Nip22.KIND_COMMENT, listOf(listOf("e", "a")))
        val members = scope.members(listOf(a, b, a))
        assertEquals(listOf("a", "b"), members.map { it.id }.sorted())
    }

    @Test fun `a comment's parent is its lowercase tag, a note's follows NIP-10`() {
        val c = ev("c2", Nip22.KIND_COMMENT, listOf(listOf("E", "photo"), listOf("e", "c1")))
        assertEquals("c1", ConversationScope.parentOf(c))
        val top = ev("c1", Nip22.KIND_COMMENT, listOf(listOf("A", photoAddress), listOf("a", photoAddress)))
        assertNull(ConversationScope.parentOf(top)) // answers the post itself
        val r = ev("r2", 1, listOf(listOf("e", "root", "", "root"), listOf("e", "r1", "", "reply")))
        assertEquals("r1", ConversationScope.parentOf(r))
    }

    @Test fun `opening a nested comment finds the post, not the parent comment`() {
        val c = ev("c2", Nip22.KIND_COMMENT, listOf(listOf("E", "photo"), listOf("e", "c1")))
        assertEquals("photo", ConversationScope.rootIdOf(c))
        val r = ev("r2", 1, listOf(listOf("e", "root", "", "root"), listOf("e", "r1", "", "reply")))
        assertEquals("root", ConversationScope.rootIdOf(r))
        assertFalse(ConversationScope.rootIdOf(ev("lone", 1)) != null)
    }
}

class ConversationGathererTest {
    private fun ev(id: String, tags: List<List<String>>, kind: Int = Nip22.KIND_COMMENT) =
        NostrEvent(id = id, pubkey = "p", created_at = 1L, kind = kind, tags = tags, content = "", sig = "")

    @Test fun `a reply that arrives before its parent waits and joins with it`() {
        val g = ConversationGatherer(ConversationScope("post", null))
        val deep = ev("c3", listOf(listOf("e", "c2")))
        val mid = ev("c2", listOf(listOf("e", "c1")))
        val top = ev("c1", listOf(listOf("E", "post"), listOf("e", "post")))
        assertTrue(g.offer(deep).isEmpty())
        assertTrue(g.offer(mid).isEmpty())
        assertEquals(listOf("c1", "c2", "c3"), g.offer(top).map { it.id })
        assertTrue(g.offer(top).isEmpty()) // once only
    }

    @Test fun `a reply to something found another way joins`() {
        val g = ConversationGatherer(ConversationScope("post", null))
        g.markKnown("seeded")
        assertEquals(listOf("r"), g.offer(ev("r", listOf(listOf("e", "seeded")))).map { it.id })
        assertTrue(g.offer(ev("x", listOf(listOf("e", "elsewhere")))).isEmpty())
    }

    @Test fun `an article known only by address takes notes that name it`() {
        val address = "30023:author:essay"
        val g = ConversationGatherer(ConversationScope(null, address))
        assertEquals(1, g.offer(ev("n", listOf(listOf("a", address)), kind = 1)).size)
        assertEquals(1, g.offer(ev("c", listOf(listOf("A", address), listOf("a", address)))).size)
        assertTrue(g.offer(ev("q", listOf(listOf("a", address), listOf("q", "x")), kind = 1)).isEmpty())
        assertTrue(ConversationScope(null, address).filters().none { it.eTags != null || it.bigETags != null })
    }
}
