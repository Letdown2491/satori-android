package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Blossom
import io.github.letdown2491.satori.nostr.BlossomAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds a picture whose Blossom server is down or has dropped it (NIP-B7, #82): when a link
 * whose last part is a SHA-256 fails, the same file is looked for on the poster's own media
 * servers (their kind 10063 list), in their order, at most [BlossomAddress.MAX_ALTERNATES].
 * A copy counts only if it hashes to the address, and the bytes that were checked are the ones
 * shown: [keep] stores them, so a server can't send one file to the check and another to the
 * screen.
 *
 * Copies found are remembered for the session, and misses for five minutes, so a picture that
 * is gone everywhere doesn't send every scroll to the servers again. The same picture failing
 * twice at once is looked for once.
 */
class BlossomHealer(
    /** The poster's media servers, from their kind 10063 list. */
    private val serversOf: suspend (pubkey: String) -> List<String>,
    /** Downloads [url], within a size limit, or null when it can't be had. */
    private val download: suspend (url: String) -> ByteArray?,
    /** Stores a checked copy under its [name] (hash and extension) and returns what to load. */
    private val keep: suspend (name: String, bytes: ByteArray) -> String?,
    /** Whether a kept copy is still there: Android may clear the cache folder. */
    private val stillKept: (kept: String) -> Boolean = { true },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val found = lru<String>()
    private val misses = lru<Long>()

    /** Searches under way, so the same picture failing twice at once is looked for once. */
    private val searching = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    /** Copies downloading at once: each may hold up to 20 MB. */
    private val downloads = Semaphore(MAX_DOWNLOADS)

    /** What to load in place of [url], posted by [author], or null. */
    suspend fun heal(url: String, author: String): String? {
        synchronized(found) { found[url] }?.let { kept ->
            if (stillKept(kept)) return kept
            synchronized(found) { found.remove(url) }
        }
        synchronized(misses) { misses[url] }?.let { at -> if (now() - at < MISS_TTL_MS) return null }
        val (hash, ext) = BlossomAddress.target(url) ?: return null
        val mine = CompletableDeferred<String?>()
        searching.putIfAbsent(url, mine)?.let { other ->
            return try {
                other.await()
            } catch (e: CancellationException) {
                // The one searching was cancelled, not this caller: look again.
                if (!currentCoroutineContext().isActive) throw e
                heal(url, author)
            }
        }
        try {
            return search(url, hash, ext, author).also { mine.complete(it) }
        } finally {
            mine.cancel() // no-op once complete; otherwise the others look again
            searching.remove(url, mine)
        }
    }

    private suspend fun search(url: String, hash: String, ext: String, author: String): String? {
        for (alt in BlossomAddress.alternates(url, serversOf(author))) {
            val bytes = downloads.withPermit { download(alt) } ?: continue
            if (Blossom.sha256Hex(bytes) != hash) continue
            val kept = keep("$hash$ext", bytes) ?: continue
            synchronized(found) { found[url] = kept }
            return kept
        }
        synchronized(misses) { misses[url] = now() }
        return null
    }

    private companion object {
        const val CACHE_SIZE = 200
        const val MISS_TTL_MS = 5 * 60 * 1000L
        const val MAX_DOWNLOADS = 2

        fun <V> lru() = object : LinkedHashMap<String, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>) = size > CACHE_SIZE
        }
    }
}
