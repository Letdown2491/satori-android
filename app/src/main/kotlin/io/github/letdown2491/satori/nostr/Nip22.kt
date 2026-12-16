package io.github.letdown2491.satori.nostr

/**
 * NIP-22 comments (kind 1111).
 *
 * A comment is scoped to a root by uppercase `E`/`A`/`I` tags, with lowercase tags naming the
 * immediate parent. A reply to anything but a kind 1 note is a comment (#75), as on desktop.
 */
object Nip22 {
    const val KIND_COMMENT = 1111

    fun isComment(event: NostrEvent): Boolean = event.kind == KIND_COMMENT

    /**
     * Root scope of a comment: the uppercase `E` tag per NIP-22. Lowercase `e`
     * names only the immediate parent, so for a reply-to-a-comment this is the
     * only pointer to the thread root.
     */
    fun getRootScopeId(event: NostrEvent): String? =
        event.tags.firstOrNull { it.size >= 2 && it[0] == "E" }?.get(1)

    /** Whether a reply to [post] is a comment: anything but a kind 1 note (NIP-10, NIP-22). */
    fun answersWithComment(post: NostrEvent): Boolean = post.kind != 1

    /**
     * Tags for a comment answering [parent], as desktop builds them (`reply_tags`). On a post,
     * the post is root and parent both, by address too when it can be edited. On a comment, the
     * comment's root is kept and the comment is the parent, so the reply stays in the same
     * conversation for every app.
     */
    fun buildCommentTags(parent: NostrEvent, relayHint: String = ""): List<List<String>> {
        val tags = mutableListOf<List<String>>()
        if (parent.kind != KIND_COMMENT) {
            val address = ConversationScope.addressOf(parent)
            if (address != null) {
                tags.add(listOf("A", address, relayHint))
                tags.add(listOf("a", address, relayHint))
                tags.add(listOf("e", parent.id, relayHint, parent.pubkey))
            } else {
                tags.add(listOf("E", parent.id, relayHint, parent.pubkey))
                tags.add(listOf("e", parent.id, relayHint, parent.pubkey))
            }
            tags.add(listOf("K", parent.kind.toString()))
            tags.add(listOf("k", parent.kind.toString()))
            tags.add(listOf("P", parent.pubkey))
            tags.add(listOf("p", parent.pubkey))
            return tags
        }
        val root = parent.tags.filter { it.size >= 2 && it[0] in ROOT_TAGS }
        if (root.any { it[0] == "E" || it[0] == "A" || it[0] == "I" }) {
            tags.addAll(root)
        } else {
            // A comment that names no root: it is the root's stand-in, as desktop does.
            tags.add(listOf("E", parent.id, relayHint, parent.pubkey))
            tags.add(listOf("K", KIND_COMMENT.toString()))
            tags.add(listOf("P", parent.pubkey))
        }
        tags.add(listOf("e", parent.id, relayHint, parent.pubkey))
        tags.add(listOf("k", KIND_COMMENT.toString()))
        tags.add(listOf("p", parent.pubkey))
        return tags
    }

    private val ROOT_TAGS = setOf("E", "A", "I", "K", "P")
}
