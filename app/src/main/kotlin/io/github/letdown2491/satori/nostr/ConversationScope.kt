package io.github.letdown2491.satori.nostr

/**
 * The post a conversation hangs on, and which replies and comments belong under it (#75). The
 * same rule as desktop's (D168), so both apps load the same conversations.
 *
 * Two searches cover each other's gaps. By root: comments name the post in their uppercase tags,
 * however deep they are, by id or, for a post that can be edited, by address. By parent: apps
 * that leave the uppercase tags out, and notes, are found through the reply they answer.
 */
class ConversationScope(val id: String?, val address: String?) {

    /** Searches for the replies and comments that name this post. */
    fun filters(limit: Int = PAGE_LIMIT): List<Filter> = buildList {
        if (id != null) {
            // Kind 5 too, so deletions of the post and its replies come through.
            add(Filter(kinds = listOf(1, 5, Nip22.KIND_COMMENT), eTags = listOf(id), limit = limit))
            add(Filter(kinds = listOf(Nip22.KIND_COMMENT), bigETags = listOf(id), limit = limit))
        }
        if (address != null) {
            add(Filter(kinds = listOf(Nip22.KIND_COMMENT), bigATags = listOf(address), limit = limit))
            // Notes too: older apps answer an article with a note that names its address.
            add(Filter(kinds = listOf(1, Nip22.KIND_COMMENT), aTags = listOf(address), limit = limit))
        }
    }

    /** Whether [event] names this post as what it answers or what its conversation is about. */
    fun namedBy(event: NostrEvent): Boolean {
        if (event.kind == Nip22.KIND_COMMENT) {
            return event.tags.any { t ->
                t.size >= 2 && when (t[0]) {
                    "e", "E" -> id != null && t[1] == id
                    "a", "A" -> address != null && t[1] == address
                    else -> false
                }
            }
        }
        // A quote or a mention isn't an answer.
        if (Nip10.isStandaloneQuote(event)) return false
        return event.tags.any { t ->
            t.size >= 2 && when (t[0]) {
                "e" -> id != null && t[1] == id && t.getOrNull(3) != "mention"
                "a" -> address != null && t[1] == address && t.getOrNull(3) != "mention"
                else -> false
            }
        }
    }

    companion object {
        /** Events one search asks each relay for. */
        const val PAGE_LIMIT = 200

        /** How deep the walk by parent goes past what the first search found. */
        const val MAX_ROUNDS = 10

        /** The most eTags one filter carries, as the outbox router splits them. */
        private const val IDS_PER_FILTER = 150

        /** Searches for the answers to [ids]: the walk by parent, a level a round. */
        fun answersTo(ids: List<String>): List<Filter> = ids.chunked(IDS_PER_FILTER).map { chunk ->
            Filter(kinds = listOf(1, Nip22.KIND_COMMENT), eTags = chunk, limit = PAGE_LIMIT)
        }

        fun of(post: NostrEvent): ConversationScope = ConversationScope(post.id, addressOf(post))

        /**
         * The address of a post that can be edited: articles and other addressable kinds, and
         * pictures and videos with a `d` tag (NIP-68, NIP-71), which other apps hang comments on.
         * A comment is nobody's address.
         */
        fun addressOf(post: NostrEvent): String? {
            if (post.kind == Nip22.KIND_COMMENT) return null
            val d = post.tags.firstOrNull { it.size >= 2 && it[0] == "d" }?.get(1)
            val editable = post.kind in 30000..39999 || (post.kind in 20..22 && d != null)
            return if (editable) "${post.kind}:${post.pubkey}:${d ?: ""}" else null
        }

        /** The event [event] answers: a comment's lowercase `e`, or a note's NIP-10 parent. */
        fun parentOf(event: NostrEvent): String? =
            if (event.kind == Nip22.KIND_COMMENT) event.tags.firstOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
            else Nip10.getReplyTarget(event)

        /** The post [event]'s conversation is about, by event id, if it names one. */
        fun rootIdOf(event: NostrEvent): String? =
            if (event.kind == Nip22.KIND_COMMENT) Nip22.getRootScopeId(event) ?: parentOf(event)
            else Nip10.getRootId(event) ?: Nip10.getReplyTarget(event)
    }
}

/**
 * Gathers a conversation as its events arrive, in any order (#75). An event that names the post
 * goes in at once. One that answers a reply not here yet waits for it, and goes in with it.
 */
class ConversationGatherer(var scope: ConversationScope) {
    private val known = HashSet<String>()
    private val waiting = HashMap<String, MutableList<NostrEvent>>()
    private var waitingCount = 0

    /** Counts [id] as part of the conversation: the post, or a reply found another way. */
    fun markKnown(id: String) {
        known.add(id)
    }

    /**
     * Offers [event]. Returns what joins the conversation with it: nothing, or the event and the
     * replies that were waiting for it, however deep, parents first.
     */
    fun offer(event: NostrEvent): List<NostrEvent> {
        if (event.id in known) return emptyList()
        val parent = ConversationScope.parentOf(event)
        if (!scope.namedBy(event) && (parent == null || parent !in known)) {
            // At most MAX_WAITING wait, so relays that ignore the filters can't fill memory.
            if (parent != null && waitingCount < MAX_WAITING) {
                val list = waiting.getOrPut(parent) { mutableListOf() }
                if (list.none { it.id == event.id }) {
                    list.add(event)
                    waitingCount++
                }
            }
            return emptyList()
        }
        val joined = mutableListOf<NostrEvent>()
        val next = ArrayDeque(listOf(event))
        while (next.isNotEmpty()) {
            val e = next.removeFirst()
            if (!known.add(e.id)) continue
            joined.add(e)
            waiting.remove(e.id)?.let {
                waitingCount -= it.size
                next.addAll(it)
            }
        }
        return joined
    }

    private companion object {
        const val MAX_WAITING = 2000
    }
}
