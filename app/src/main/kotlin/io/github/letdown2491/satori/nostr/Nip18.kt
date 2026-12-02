package io.github.letdown2491.satori.nostr

object Nip18 {
    private const val CACHE_SIZE = 1024
    private val NONE = Any()

    /** Results by repost ID. The repost's own signature covers its content, so the ID is enough. */
    private val checked = object : LinkedHashMap<String, Any>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>) = size > CACHE_SIZE
    }

    /**
     * The post inside a kind 6 repost, or null unless it's a correctly signed kind 1 post that the
     * repost's `e` tag points to. Anyone can put any JSON in a repost, so never use the embedded
     * post without this check. Checking a signature takes time, so call this off the main thread.
     */
    fun embeddedEvent(repost: NostrEvent): NostrEvent? {
        if (repost.kind != 6 || repost.content.isBlank()) return null
        synchronized(checked) { checked[repost.id] }?.let { return it as? NostrEvent }
        val inner = parseEmbedded(repost)
        synchronized(checked) { checked[repost.id] = inner ?: NONE }
        return inner
    }

    private fun parseEmbedded(repost: NostrEvent): NostrEvent? {
        val inner = try {
            NostrEvent.fromJson(repost.content)
        } catch (_: Exception) {
            return null
        }
        if (inner.kind != 1) return null
        if (repost.tags.none { it.size >= 2 && it[0] == "e" && it[1] == inner.id }) return null
        if (!inner.verifySignature()) return null
        return inner
    }

    fun buildRepostTags(event: NostrEvent, relayUrl: String = ""): List<List<String>> {
        val tags = mutableListOf<List<String>>()
        tags.add(listOf("e", event.id, relayUrl))
        tags.add(listOf("p", event.pubkey))
        return tags
    }

    fun buildQuoteTags(event: NostrEvent, relayUrl: String = ""): List<List<String>> {
        val tags = mutableListOf<List<String>>()
        tags.add(listOf("q", event.id, relayUrl))
        tags.add(listOf("p", event.pubkey))
        return tags
    }

    fun appendNoteUri(content: String, eventIdHex: String, relayHints: List<String> = emptyList(), authorHex: String? = null): String {
        val nevent = Nip19.neventEncode(eventIdHex.hexToByteArray(), relayHints, authorHex?.hexToByteArray())
        return "$content\nnostr:$nevent"
    }
}
