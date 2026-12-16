package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NIP-22 root-scope handling. Fixtures are real events fetched from
 * relay.damus.io for thread root
 * `000018e0632cdb4fd89d2508ca256ec88e6c1d0915b04aaa96662581d9ecfad3`:
 * a top-level kind-1111 comment and a nested reply to that comment whose
 * lowercase `e` points at the parent comment and only the uppercase `E`
 * points at the thread root.
 */
class Nip22Test {

    private val rootId = "000018e0632cdb4fd89d2508ca256ec88e6c1d0915b04aaa96662581d9ecfad3"
    private val rootAuthor = "e2ccf7cf20403f3f2a4a55b328f0de3be38558a7d5f33632fdaaefc726c1c8eb"
    private val topCommentId = "bda4cc3aad268a925072375d473e29a5cc7735961565fd148c5393785c0ee973"
    private val topCommentAuthor = "bc28aad5b167f31dd37c66d8c95d400c6411d83275ed12c504f60965d1f9eec6"

    private fun event(kind: Int, tags: List<List<String>>) = NostrEvent(
        id = "test-id",
        pubkey = "test-pubkey",
        created_at = 1789745380L,
        kind = kind,
        tags = tags,
        content = "test",
        sig = "test-sig"
    )

    private val topLevelComment = event(
        kind = Nip22.KIND_COMMENT,
        tags = listOf(
            listOf("E", rootId, "", rootAuthor),
            listOf("K", "1"),
            listOf("P", rootAuthor),
            listOf("e", rootId, "", rootAuthor),
            listOf("k", "1"),
            listOf("p", rootAuthor)
        )
    )

    private val nestedReply = event(
        kind = Nip22.KIND_COMMENT,
        tags = listOf(
            listOf("E", rootId, "", rootAuthor),
            listOf("K", "1"),
            listOf("P", rootAuthor),
            listOf("e", topCommentId, "", topCommentAuthor),
            listOf("k", "1111"),
            listOf("p", topCommentAuthor)
        )
    )

    @Test
    fun rootScopeIdReadsUppercaseE() {
        assertEquals(rootId, Nip22.getRootScopeId(topLevelComment))
        assertEquals(rootId, Nip22.getRootScopeId(nestedReply))
    }

    @Test
    fun conversationAcceptsLowercaseEAndUppercaseE() {
        val scope = ConversationScope(rootId, null)
        assertTrue(scope.namedBy(topLevelComment))
        // Nested reply has NO lowercase e pointing at the root, only E.
        assertTrue(scope.namedBy(nestedReply))
        assertFalse(ConversationScope("deadbeef", null).namedBy(nestedReply))
    }

    @Test
    fun replyTargetResolvesToParentCommentForNesting() {
        // rebuildTree nests under the parent when it is already known.
        assertEquals(topCommentId, Nip10.getReplyTarget(nestedReply))
        assertEquals(rootId, Nip10.getReplyTarget(topLevelComment))
    }

    @Test
    fun filterSerializesUppercaseE() {
        val filter = Filter(
            kinds = listOf(Nip22.KIND_COMMENT),
            bigETags = listOf(rootId),
            bigATags = listOf("20:$rootAuthor:d")
        )
        val json = filter.toJsonObject().toString()
        assertTrue(json.contains("\"#E\""))
        assertTrue(json.contains("\"#A\""))
        assertTrue(json.contains(rootId))
    }

    @Test
    fun kind1WithoutETagHasNoRootScope() {
        val note = event(
            kind = 1,
            tags = listOf(listOf("e", rootId, "", "reply"))
        )
        assertEquals(null, Nip22.getRootScopeId(note))
        assertTrue(ConversationScope(rootId, null).namedBy(note))
    }

    // Replies to anything but a note are comments (#75), with desktop's tags.

    @Test
    fun aReplyToANoteIsANoteAndToAnythingElseAComment() {
        assertFalse(Nip22.answersWithComment(event(kind = 1, tags = emptyList())))
        assertTrue(Nip22.answersWithComment(event(kind = 20, tags = emptyList())))
        assertTrue(Nip22.answersWithComment(topLevelComment))
    }

    @Test
    fun aCommentOnAPostNamesItAsRootAndParent() {
        val photo = event(kind = 20, tags = emptyList())
        val tags = Nip22.buildCommentTags(photo)
        assertEquals(
            listOf(
                listOf("E", "test-id", "", "test-pubkey"), listOf("e", "test-id", "", "test-pubkey"),
                listOf("K", "20"), listOf("k", "20"),
                listOf("P", "test-pubkey"), listOf("p", "test-pubkey")
            ),
            tags
        )
    }

    @Test
    fun aCommentOnAnEditablePostNamesItsAddress() {
        val photo = event(kind = 20, tags = listOf(listOf("d", "beach")))
        val tags = Nip22.buildCommentTags(photo, relayHint = "wss://r.example")
        val address = "20:test-pubkey:beach"
        assertTrue(listOf("A", address, "wss://r.example") in tags)
        assertTrue(listOf("a", address, "wss://r.example") in tags)
        // The version at hand too, for apps that look by id.
        assertTrue(listOf("e", "test-id", "wss://r.example", "test-pubkey") in tags)
        assertTrue(ConversationScope.of(photo).namedBy(event(Nip22.KIND_COMMENT, tags)))
    }

    @Test
    fun aReplyToACommentKeepsTheRootAndNamesTheComment() {
        val top = topLevelComment.copy(id = topCommentId, pubkey = topCommentAuthor)
        val tags = Nip22.buildCommentTags(top)
        assertTrue(listOf("E", rootId, "", rootAuthor) in tags)
        assertTrue(listOf("K", "1") in tags)
        assertTrue(listOf("P", rootAuthor) in tags)
        assertTrue(listOf("e", topCommentId, "", topCommentAuthor) in tags)
        assertTrue(listOf("k", "1111") in tags)
        assertTrue(listOf("p", topCommentAuthor) in tags)
        assertFalse(tags.any { it[0] == "e" && it[1] == rootId })
        val reply = event(Nip22.KIND_COMMENT, tags)
        assertEquals(rootId, ConversationScope.rootIdOf(reply))
        assertEquals(topCommentId, ConversationScope.parentOf(reply))
    }

    private fun post(id: String, kind: Int, tags: List<List<String>> = emptyList()) =
        NostrEvent(id = id, pubkey = "author", created_at = 1, kind = kind, tags = tags, content = "", sig = "")

    @Test
    fun `a comment draft on a photo restores to the same tags`() {
        val photo = post("photo", 20)
        val tags = Nip22.buildCommentTags(photo)
        val stand = Nip22.parentFromCommentTags(tags)!!
        assertEquals(tags, Nip22.buildCommentTags(stand))
        assertTrue(Nip22.answersWithComment(stand))
    }

    @Test
    fun `a comment draft on an article restores to the same tags`() {
        val article = post("v1", 30023, listOf(listOf("d", "my-article")))
        val tags = Nip22.buildCommentTags(article)
        assertEquals(tags, Nip22.buildCommentTags(Nip22.parentFromCommentTags(tags)!!))
    }

    @Test
    fun `a draft answering a comment keeps the conversation's root`() {
        val video = post("video", 21)
        val comment = post("c1", Nip22.KIND_COMMENT, Nip22.buildCommentTags(video))
        val tags = Nip22.buildCommentTags(comment)
        assertEquals(tags, Nip22.buildCommentTags(Nip22.parentFromCommentTags(tags)!!))
    }
}
