package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NipScruple
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.RelayReply
import io.github.letdown2491.satori.repo.ScrupleException
import io.github.letdown2491.satori.repo.ScrupleProblem
import io.github.letdown2491.satori.repo.ScrupleRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds the Scruple zaps sent to this account and has them claimed. Anyone can send made-up ones for
 * free, so they may slow real ones down but must never push them out.
 */
internal class IncomingScrupleZaps(private val now: () -> Long = { System.currentTimeMillis() / 1000 }) {
    val queue = ZapQueue(now)

    /** How far back a relay has been asked, since [began], on the connection it had then. */
    private data class Past(
        val until: Long, val began: Long, val connection: Any?, val since: Long? = null, val pages: Int = 0, val isDone: Boolean = false
    )

    private val past = ConcurrentHashMap<String, Past>()
    private var mints = emptySet<String>()
    /** Mints that gave no answer last time. */
    @Volatile private var unreachable = emptySet<String>()
    private val failures = HashMap<String, List<Long>>()
    /** Mints with a zap that was passed over for lack of room, so the relays have to be asked for it again. */
    private val missed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var askedAgainAt = 0L

    fun clear() {
        queue.clear()
        past.clear()
        mints = emptySet()
        unreachable = emptySet()
        failures.clear()
        missed.clear()
        askedAgainAt = 0L
    }

    /** Adds a zap from a mint in the wallet. Returns false if it has to wait for room. */
    fun add(event: NostrEvent, joined: Set<String>): Boolean {
        val zap = NipScruple.parseZap(event) ?: return true
        if (zap.mintId !in joined) return true
        when (queue.add(event, zap.mintId)) {
            ZapQueue.Added.NEW, ZapQueue.Added.KNOWN -> return true
            // One that didn't fit in the wallet gave way, and may fit later.
            ZapQueue.Added.IN_PLACE_OF_HELD -> { missed += zap.mintId; return true }
            ZapQueue.Added.FULL -> Unit
        }
        // A mint that's gone may never make room, and mustn't keep the others' zaps from being found.
        if (zap.mintId !in unreachable) return false
        missed += zap.mintId
        return true
    }

    fun onLive(event: NostrEvent, joined: Set<String>) {
        if (!add(event, joined)) NipScruple.parseZap(event)?.let { missed += it.mintId }
    }

    /**
     * Goes back through each relay for zaps that came while the app was closed, a few pages at a
     * time. It stops where the queue is full or the relay gives no answer, and goes on from there
     * the next time. [connection] differs for each connection to a relay: zaps that came while one was
     * lost have to be asked for.
     */
    suspend fun fetch(
        relays: Collection<String>, me: String, joined: Set<String>, connection: (String) -> Any? = { null },
        ask: suspend (String, Filter) -> RelayReply?
    ) {
        if (joined.isEmpty()) return
        // Zaps from a new mint were passed over before.
        val hasRoom = missed.any { queue.untried(it) < ZapQueue.MAX / 2 } && now() - askedAgainAt >= ASK_AGAIN_SECONDS
        if (joined != mints || hasRoom) {
            if (joined == mints) askedAgainAt = now()
            past.clear()
            missed.clear()
            mints = joined
        }
        coroutineScope { relays.distinct().map { url -> async { fetchFrom(url, me, joined, connection, ask) } }.awaitAll() }
    }

    private suspend fun fetchFrom(
        url: String, me: String, joined: Set<String>, connection: (String) -> Any?, ask: suspend (String, Filter) -> RelayReply?
    ) {
        val current = connection(url)
        val start = Past(until = now() + ZapQueue.MAX_AHEAD_SECONDS, began = now(), connection = current)
        var at = past[url] ?: start
        // An app may go on for a week trying to deliver a zap, so it can be older than the break.
        if (at.isDone && current != null && current != at.connection) at = start.copy(since = at.began - DELIVERED_LATE_SECONDS)
        for (page in 1..PAGES_AT_ONCE) {
            if (at.isDone) break
            val filter = Filter(kinds = listOf(NipScruple.KIND_ZAP), pTags = listOf(me), since = at.since, until = at.until, limit = ZapQueue.MAX)
            val reply = ask(url, filter)?.takeIf { it.complete } ?: break
            var events = reply.events.filter { it.created_at <= at.until }
            var next = events.minOfOrNull { it.created_at }
            if (next == at.until && events.size > 1) {
                // All from one second. There may be more of those than fit in a page.
                val second = ask(url, filter.copy(since = next, limit = MAX_IN_A_SECOND))?.takeIf { it.complete } ?: break
                events = (events + second.events).distinctBy { it.id }
            }
            // Newest first: after an import, the oldest ones were most likely claimed before.
            val fits = events.sortedByDescending { it.created_at }.map { add(it, joined) }.all { it }
            if (!fits) break
            if (next == at.until) next -= 1
            val pages = at.pages + 1
            at = at.copy(
                until = next ?: at.until, pages = pages,
                isDone = next == null || next < (at.since ?: 0) || pages >= MAX_PAGES
            )
        }
        past[url] = at
    }

    /** What's left in the queue, and why. */
    data class Left(val count: Int, val problem: ScrupleProblem?)

    /** Has the waiting zaps claimed, beginning with [came], the one that just arrived. */
    suspend fun claim(
        came: String?,
        claim: suspend (NipScruple.Zap) -> ScrupleRecord?,
        onFailed: (NostrEvent, ScrupleException) -> Unit = { _, _ -> },
        onClaimed: (NostrEvent, NipScruple.Zap, ScrupleRecord) -> Unit
    ): Left {
        var problem: ScrupleProblem? = null
        val silent = mutableSetOf<String>()
        var spentInARow = 0
        for (mint in failures.keys.toList()) failures[mint] = recentFailures(mint)
        // With many failures one that just came waits its turn, or a stream of made-up ones would
        // always be first.
        val first = came?.takeIf { id -> queue.mintOf(id)?.let { recentFailures(it).size < MAX_FAILURES / 2 } == true }
        for (event in queue.inTurn(first)) {
            val zap = NipScruple.parseZap(event) ?: continue
            if (zap.mintId in silent) continue
            // Each failure costs the mint several requests.
            if (recentFailures(zap.mintId).size >= MAX_FAILURES) continue
            try {
                val record = claim(zap)
                queue.remove(event.id)
                if (record != null) {
                    spentInARow = 0
                    onClaimed(event, zap, record)
                }
            } catch (e: ScrupleException) {
                if (e.problem == ScrupleProblem.SPENT) {
                    queue.remove(event.id)
                    // Each try uses up a counter, and a long run of unused ones can hide money from the
                    // next import. Older zaps were most likely taken too, and wait for the next start.
                    if (++spentInARow >= MAX_SPENT_IN_A_ROW) {
                        queue.removeUpTo(event.created_at)
                        break
                    }
                    continue
                }
                problem = e.problem
                onFailed(event, e)
                when (e.problem) {
                    // It's this phone, and passes by itself.
                    ScrupleProblem.TOR, ScrupleProblem.STORAGE, ScrupleProblem.NO_WALLET -> break
                    // The others from that mint would fail the same way.
                    ScrupleProblem.UNREACHABLE -> silent += zap.mintId
                    // It may fit once some of the money is spent. Known without asking the mint.
                    ScrupleProblem.FULL -> queue.hold(event.id)
                    // Anything else gets a second try, in case it passes.
                    else -> { queue.failed(event.id); failures[zap.mintId] = recentFailures(zap.mintId) + now() }
                }
            }
        }
        unreachable = silent
        return queue.size.let { left -> Left(left, problem.takeIf { left > 0 }) }
    }

    private fun recentFailures(mint: String): List<Long> = failures[mint].orEmpty().filter { now() - it < FAILURES_LAST_SECONDS }

    companion object {
        private const val ASK_AGAIN_SECONDS = 30 * 60L
        private const val DELIVERED_LATE_SECONDS = 8 * 24 * 60 * 60L
        private const val PAGES_AT_ONCE = 5
        /** In all, for each relay, so made-up zaps can't use up the user's data. */
        internal const val MAX_PAGES = 50
        private const val MAX_IN_A_SECOND = 5_000
        /** For each mint. */
        internal const val MAX_FAILURES = 60
        private const val FAILURES_LAST_SECONDS = 10 * 60L
        private const val MAX_SPENT_IN_A_ROW = 30
    }
}

/** Zaps waiting to be claimed, in the order they came. */
internal class ZapQueue(private val now: () -> Long = { System.currentTimeMillis() / 1000 }) {
    enum class Added {
        NEW,
        /** One that doesn't fit in the wallet made room for it. */
        IN_PLACE_OF_HELD,
        /** It was here before, or its date is too far off. */
        KNOWN,
        /** Its mint has enough of them waiting. Add it again later. */
        FULL
    }

    private class Waiting(val event: NostrEvent, val mint: String, val place: Long) {
        var tries = 0
        /** There's no room for it in the wallet. */
        var isHeld = false
    }

    private val waiting = LinkedHashMap<String, Waiting>()
    private val known = LinkedHashSet<String>()
    private var next = 0L

    val size: Int @Synchronized get() = waiting.size

    /** Adds [event] to the end. When its mint's part is full, one that failed or is held makes room. */
    @Synchronized fun add(event: NostrEvent, mint: String): Added {
        if (event.id in known || event.id in waiting || event.created_at > now() + MAX_AHEAD_SECONDS) return Added.KNOWN
        var added = Added.NEW
        val same = waiting.values.filter { it.mint == mint }
        if (same.size >= MAX) {
            val out = same.firstOrNull { it.tries > 0 } ?: same.firstOrNull { it.isHeld } ?: return Added.FULL
            waiting.remove(out.event.id)
            // Nothing is wrong with one that's held, so it may come back.
            if (out.tries == 0) { known.remove(out.event.id); added = Added.IN_PLACE_OF_HELD }
        }
        known += event.id
        if (known.size > MAX_KNOWN) known.remove(known.first())
        waiting[event.id] = Waiting(event, mint, next++)
        return added
    }

    /** How many of [mint]'s have yet to be tried and aren't held. */
    @Synchronized fun untried(mint: String): Int = waiting.values.count { it.mint == mint && it.tries == 0 && !it.isHeld }

    @Synchronized fun mintOf(id: String): String? = waiting[id]?.mint

    /** First [came], then whoever has waited longest. Later ones, however many, never get in front. */
    @Synchronized fun inTurn(came: String? = null): List<NostrEvent> = waiting.values
        .sortedWith(compareBy({ it.event.id != came }, { it.isHeld }, { it.tries }, { it.place }))
        .map { it.event }

    @Synchronized fun remove(id: String) { waiting.remove(id) }

    @Synchronized fun removeUpTo(createdAt: Long) { waiting.values.removeAll { it.event.created_at <= createdAt } }

    /** It gets a second try, and that's it. */
    @Synchronized fun failed(id: String) {
        val zap = waiting[id] ?: return
        if (++zap.tries >= 2) waiting.remove(id)
    }

    @Synchronized fun hold(id: String) { waiting[id]?.isHeld = true }

    @Synchronized fun clear() { waiting.clear(); known.clear() }

    companion object {
        /** For each mint, so one that's gone holds up only its own. */
        const val MAX = 300
        private const val MAX_KNOWN = 10_000

        /** A sender's clock may be a little off. */
        const val MAX_AHEAD_SECONDS = 60 * 60L
    }
}
