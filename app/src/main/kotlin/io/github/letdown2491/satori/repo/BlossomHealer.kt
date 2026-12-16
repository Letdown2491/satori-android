package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.BlossomAddress

/**
 * Finds a picture whose Blossom server is down or has dropped it (NIP-B7, #82): when a link
 * whose last part is a SHA-256 fails, the same file is looked for on the poster's own media
 * servers (their kind 10063 list), in their order, at most [BlossomAddress.MAX_ALTERNATES].
 * A copy counts only if it hashes to the address, so a server can't swap the picture.
 *
 * Copies found are remembered for the session, and misses for five minutes, so a picture that
 * is gone everywhere doesn't send every scroll to the servers again.
 */
class BlossomHealer(
    /** The poster's media servers, from their kind 10063 list. */
    private val serversOf: suspend (pubkey: String) -> List<String>,
    /** Downloads [url] and returns its SHA-256, or null when it can't be had. */
    private val hashOf: suspend (url: String) -> String?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val found = lru<String>()
    private val misses = lru<Long>()

    /** A working copy of [url], posted by [author], or null. */
    suspend fun heal(url: String, author: String): String? {
        synchronized(found) { found[url] }?.let { return it }
        synchronized(misses) { misses[url] }?.let { at -> if (now() - at < MISS_TTL_MS) return null }
        val (hash, _) = BlossomAddress.target(url) ?: return null
        val alternates = BlossomAddress.alternates(url, serversOf(author))
        for (alt in alternates) {
            if (hashOf(alt) == hash) {
                synchronized(found) { found[url] = alt }
                return alt
            }
        }
        synchronized(misses) { misses[url] = now() }
        return null
    }

    private companion object {
        const val CACHE_SIZE = 200

        fun <V> lru() = object : LinkedHashMap<String, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>) = size > CACHE_SIZE
        }
        const val MISS_TTL_MS = 5 * 60 * 1000L
    }
}
