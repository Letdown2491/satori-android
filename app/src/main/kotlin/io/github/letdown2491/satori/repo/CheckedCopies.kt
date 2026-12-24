package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Blossom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds a picture by its SHA-256 and keeps a copy whose bytes were checked, so the bytes shown are
 * the bytes checked: a server can't send the right file to the check and another to the screen.
 * Both `blossom:` links (#83) and pictures found on the poster's other servers (#82) come through
 * here, so they are downloaded, checked and stored one way, under one size cap and one limit on
 * downloads at once.
 *
 * Candidates are tried in order, one at a time, so a bad server costs one download, not N. What is
 * found is remembered for the session, and a miss for five minutes, so a picture that is gone
 * everywhere doesn't send every scroll back to the servers. A kept copy Android has cleared from
 * the cache folder is looked for again. The same picture asked for twice at once is looked for
 * once: Coil, the media pager and the full-screen viewer can all ask in one render.
 */
class CheckedCopies(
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

    /** Searches under way, by key. */
    private val searching = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    /** Copies downloading at once: each may hold a whole picture in memory. */
    private val downloads = Semaphore(MAX_DOWNLOADS)

    /**
     * What to load for [key], or null. The first of [candidates] whose bytes hash to [sha256] is
     * kept as [name]. [candidates] is only asked for when nothing is remembered for [key], and only as
     * far as it takes to find one.
     */
    suspend fun find(
        key: String,
        sha256: String,
        name: String,
        candidates: () -> Flow<String>,
    ): String? {
        synchronized(found) { found[key] }?.let { kept ->
            if (stillKept(kept)) return kept
            synchronized(found) { found.remove(key) }
        }
        synchronized(misses) { misses[key] }?.let { at -> if (now() - at < MISS_TTL_MS) return null }
        val mine = CompletableDeferred<String?>()
        searching.putIfAbsent(key, mine)?.let { other ->
            return try {
                other.await()
            } catch (e: CancellationException) {
                // The one searching was cancelled, not this caller: look again.
                if (!currentCoroutineContext().isActive) throw e
                find(key, sha256, name, candidates)
            }
        }
        try {
            return search(key, sha256, name, candidates()).also { mine.complete(it) }
        } finally {
            mine.cancel() // no-op once complete; otherwise the others look again
            searching.remove(key, mine)
        }
    }

    private suspend fun search(key: String, sha256: String, name: String, urls: Flow<String>): String? {
        val kept = urls.mapNotNull { url ->
            val bytes = downloads.withPermit { download(url) } ?: return@mapNotNull null
            val hash = withContext(Dispatchers.Default) { Blossom.sha256Hex(bytes) }
            if (hash == sha256) keep(name, bytes) else null
        }.firstOrNull()
        if (kept != null) synchronized(found) { found[key] = kept }
        else synchronized(misses) { misses[key] = now() }
        return kept
    }

    private companion object {
        const val CACHE_SIZE = 400
        const val MISS_TTL_MS = 5 * 60 * 1000L
        const val MAX_DOWNLOADS = 2

        /** Access-ordered, dropping the least recently used past [CACHE_SIZE]. Guard with `synchronized`. */
        fun <V> lru() = object : LinkedHashMap<String, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>) = size > CACHE_SIZE
        }
    }
}
