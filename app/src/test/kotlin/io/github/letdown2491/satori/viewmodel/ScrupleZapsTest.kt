package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.RelayReply
import io.github.letdown2491.satori.repo.ScrupleException
import io.github.letdown2491.satori.repo.ScrupleProblem
import io.github.letdown2491.satori.repo.ScrupleRecord
import io.github.letdown2491.satori.viewmodel.ZapQueue.Added
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrupleZapsTest {
    private var now = 1_000_000L
    private val queue = ZapQueue { now }
    private val me = "b".repeat(64)
    private val mint = "1".repeat(64)
    private val otherMint = "2".repeat(64)

    private fun zap(name: String, at: Long, mint: String = this.mint) = NostrEvent.createUnsigned(
        "a".repeat(64), 9322, name, listOf(listOf("scash", "scashAabc"), listOf("p", me), listOf("u", mint)), at
    )

    @Test fun `later zaps never get in front of one that waits`() {
        val first = zap("first", 1)
        queue.add(first, mint)
        for (i in 1 until ZapQueue.MAX) assertEquals(Added.NEW, queue.add(zap("$i", 100L + i), mint))
        assertEquals("first", queue.inTurn().first().content)
        assertEquals(Added.FULL, queue.add(zap("late", 5_000), mint))
        assertEquals("its own room", Added.NEW, queue.add(zap("other", 5_000, otherMint), otherMint))
        assertTrue(queue.inTurn().any { it.id == first.id })
        val came = queue.inTurn()[7]
        assertEquals(came.id, queue.inTurn(came.id).first().id)
    }

    @Test fun `one that failed makes room for good, one that is held may come back`() {
        val failed = zap("failed", 1)
        val held = zap("held", 2)
        queue.add(failed, mint)
        queue.add(held, mint)
        queue.failed(failed.id)
        queue.hold(held.id)
        for (i in 1 until ZapQueue.MAX) assertEquals(Added.NEW, queue.add(zap("$i", 100L + i), mint))
        assertEquals(Added.IN_PLACE_OF_HELD, queue.add(zap("last", 999), mint))
        assertEquals(Added.FULL, queue.add(held, mint))
        assertEquals(Added.KNOWN, queue.add(failed, mint))
    }

    @Test fun `a zap gets two tries and isn't added again`() {
        val bad = zap("bad", 1)
        queue.add(bad, mint)
        queue.failed(bad.id)
        assertEquals(1, queue.size)
        queue.failed(bad.id)
        assertEquals(Added.KNOWN, queue.add(bad, mint))
        assertEquals(0, queue.size)
    }

    @Test fun `a zap from next year isn't added`() {
        assertEquals(Added.NEW, queue.add(zap("clock a bit off", now + 60), mint))
        assertEquals(Added.KNOWN, queue.add(zap("next year", now + 365 * 86_400), mint))
    }

    private val incoming = IncomingScrupleZaps { now }

    private fun record(event: NostrEvent) =
        ScrupleRecord("zap:${event.id}", ScrupleRecord.Kind.ZAP_RECEIVED, 10, event.created_at, ScrupleRecord.Status.DONE)

    /** One round. [outcome] says what's wrong with a zap, by its text. Returns what was asked and what was claimed. */
    private fun round(came: String? = null, outcome: (String) -> ScrupleProblem?): Triple<List<String>, List<String>, IncomingScrupleZaps.Left> = runBlocking {
        val asked = mutableListOf<String>()
        val claimed = mutableListOf<String>()
        val left = incoming.claim(came, { zap ->
            asked += zap.message
            outcome(zap.message)?.let { throw ScrupleException(it) }
            record(zap("x", 1))
        }) { event, _, _ -> claimed += event.content }
        Triple(asked, claimed, left)
    }

    @Test fun `a mint that's gone holds up only its own zaps`() {
        val joined = setOf(mint, otherMint)
        incoming.add(zap("gone", 5, otherMint), joined)
        incoming.add(zap("gone too", 4, otherMint), joined)
        incoming.add(zap("real", 3), joined)
        val (asked, claimed, left) = round { if ("gone" in it) ScrupleProblem.UNREACHABLE else null }
        assertEquals(listOf("gone", "real"), asked)
        assertEquals(listOf("real"), claimed)
        assertEquals(IncomingScrupleZaps.Left(2, ScrupleProblem.UNREACHABLE), left)
    }

    @Test fun `made-up zaps are asked about only so often, and a real one gets its turn`() {
        val joined = setOf(mint)
        for (i in 0 until 100) incoming.add(zap("fake $i", 100L + i), joined)
        incoming.add(zap("real", 1), joined)
        val outcome = { text: String -> if ("fake" in text) ScrupleProblem.OTHER else null }
        assertEquals(IncomingScrupleZaps.MAX_FAILURES, round(outcome = outcome).first.size)
        assertEquals(0, round(outcome = outcome).first.size)
        now += 601
        assertEquals(listOf("real"), round(outcome = outcome).second)
    }

    @Test fun `zaps that don't fit use up nothing`() {
        val joined = setOf(mint)
        for (i in 0 until 100) incoming.add(zap("huge $i", 100L + i), joined)
        incoming.add(zap("real", 1), joined)
        val (_, claimed, left) = round { if ("huge" in it) ScrupleProblem.FULL else null }
        assertEquals(listOf("real"), claimed)
        assertEquals(100, left.count)
        incoming.add(zap("next", 2), joined)
        assertEquals("next", round { ScrupleProblem.FULL }.first.first())
    }

    @Test fun `a full phone doesn't use up a zap's tries`() {
        incoming.add(zap("real", 1), setOf(mint))
        repeat(5) { round { ScrupleProblem.STORAGE } }
        assertEquals(listOf("real"), round { null }.second)
    }

    /** What a relay with [events] answers, at most [cap] at a time. */
    private fun answer(events: List<NostrEvent>, filter: Filter, cap: Int): RelayReply = RelayReply(
        events.filter { it.created_at <= filter.until!! && it.created_at >= (filter.since ?: 0) }
            .sortedByDescending { it.created_at }.take(minOf(cap, filter.limit!!)),
        complete = true
    )

    private var connection: Any? = 1

    private fun fetch(relays: Map<String, List<NostrEvent>>, cap: Int = 500, joined: Set<String> = setOf(mint)) = runBlocking {
        incoming.fetch(relays.keys, me, joined, { connection }) { url, filter -> answer(relays.getValue(url), filter, cap) }
    }

    @Test fun `older zaps are found on each relay, past a crowd with one date`() {
        val crowd = (0 until ZapQueue.MAX - 10).map { zap("fake $it", now - 100) }
        val busy = (1..50).map { zap("busy $it", now - 200 - it, otherMint) }
        fetch(mapOf("a" to crowd + busy + zap("real", now - 5_000), "b" to listOf(zap("ancient", 1))), cap = 280)
        val found = incoming.queue.inTurn().map { it.content }
        assertTrue("real" in found && "ancient" in found)
    }

    @Test fun `one of more zaps from the same second than fit in a page is found`() {
        val crowd = (0..ZapQueue.MAX).map { zap("busy $it", now - 100, otherMint) }
        fetch(mapOf("a" to crowd + zap("real", now - 100)))
        assertEquals(listOf("real"), incoming.queue.inTurn().map { it.content })
    }

    @Test fun `a full queue goes on where it stopped`() {
        val relay = mapOf("a" to (0 until 700).map { zap("fake $it", now - it) } + zap("real", 1))
        var claimed = emptyList<String>()
        repeat(30) {
            fetch(relay)
            now += 601
            claimed = claimed + round { if ("fake" in it) ScrupleProblem.OTHER else null }.second
        }
        assertEquals(listOf("real"), claimed)
    }

    @Test fun `zaps that came while a relay was gone are found, also ones that were delivered late`() {
        val old = zap("old", now - 5_000)
        fetch(mapOf("a" to listOf(old)))
        round { null }
        val relay = mapOf("a" to listOf(zap("new", now + 10), zap("late", now - 86_400), old))
        now += 60
        fetch(relay)
        connection = null
        fetch(relay)
        assertEquals("nothing was lost, or it isn't back yet", 0, incoming.queue.size)
        connection = 2
        fetch(relay)
        assertEquals(listOf("new", "late"), round { null }.second)
    }

    @Test fun `a real zap is found again after a crowd of a dead mint's and huge ones`() {
        val joined = setOf(mint, otherMint)
        fetch(mapOf("a" to emptyList()), joined = joined)
        for (i in 0 until ZapQueue.MAX) incoming.onLive(zap("dead $i", 100L + i, otherMint), joined)
        for (i in 0 until ZapQueue.MAX) incoming.onLive(zap("huge $i", 100L + i), joined)
        val real = zap("real", 1)
        incoming.onLive(real, joined)
        val outcome = { text: String -> if ("dead" in text) ScrupleProblem.UNREACHABLE else if ("huge" in text) ScrupleProblem.FULL else null }
        round(outcome = outcome)
        fetch(mapOf("a" to listOf(real)), joined = joined)
        assertEquals(listOf("real"), round(outcome = outcome).second)
    }

    @Test fun `a stream of new made-up zaps doesn't keep a real one waiting for long`() {
        val joined = setOf(mint)
        val outcome = { text: String -> if ("fake" in text) ScrupleProblem.OTHER else null }
        val claimed = mutableListOf<String>()
        repeat(200) {
            now += 5
            if (it == 60) incoming.add(zap("real", 1), joined)
            val fake = zap("fake $it", now)
            incoming.onLive(fake, joined)
            claimed += round(fake.id, outcome).second
        }
        assertEquals(listOf("real"), claimed)
    }

    @Test fun `a relay that doesn't answer is asked again`() = runBlocking {
        incoming.fetch(listOf("a"), me, setOf(mint), { 1 }) { _, _ -> null }
        fetch(mapOf("a" to listOf(zap("real", 1))))
        assertEquals(1, incoming.queue.size)
    }

    @Test fun `zaps passed over while a mint was gone are found once it's back`() {
        val relay = mapOf("a" to (0..ZapQueue.MAX).map { zap("zap $it", now - it) })
        fetch(relay)
        assertEquals(ZapQueue.MAX, incoming.queue.size)
        round { ScrupleProblem.UNREACHABLE }
        fetch(relay)
        assertEquals(ZapQueue.MAX, round { null }.second.size)
        fetch(relay)
        assertEquals(listOf("zap ${ZapQueue.MAX}"), round { null }.second)
    }

    @Test fun `half of someone's own relays have to answer`() {
        val indexers = listOf("x", "y")
        assertFalse(ScrupleZaps.areEnough(setOf("a", "x", "y"), listOf("a", "b", "c"), indexers))
        assertTrue(ScrupleZaps.areEnough(setOf("a", "b"), listOf("a", "b", "c"), indexers))
        assertTrue(ScrupleZaps.areEnough(setOf("x"), emptyList(), indexers))
        assertFalse(ScrupleZaps.areEnough(emptySet(), emptyList(), indexers))
    }

    private fun reach(theirs: List<String>, public: List<String>, others: List<String>, up: Set<String>): Pair<Reached, List<String>> = runBlocking {
        val asked = mutableListOf<String>()
        ScrupleZaps.reach(theirs, public, others) { relays -> asked += relays; relays.any { it in up } } to asked
    }

    @Test fun `other relays are only tried when none of theirs took the zap`() {
        val none = emptyList<String>()
        assertEquals(Reached.RECIPIENT to listOf("a", "b"), reach(listOf("a", "b"), none, listOf("c"), setOf("b", "c")))
        assertEquals(Reached.ELSEWHERE to listOf("a", "b", "c"), reach(listOf("a", "b"), none, listOf("b", "c"), setOf("c")))
        assertEquals(Reached.NOBODY to listOf("a", "c"), reach(listOf("a"), none, listOf("c"), emptySet()))
        assertEquals(Reached.NOBODY to listOf("a"), reach(listOf("a"), none, none, emptySet()))
    }

    @Test fun `public relays count as theirs only if they surely have no list`() {
        assertEquals(Reached.RECIPIENT to listOf("c"), reach(emptyList(), listOf("c"), listOf("mine", "c"), setOf("c")))
        assertEquals(Reached.ELSEWHERE to listOf("c", "mine"), reach(emptyList(), listOf("c"), listOf("mine", "c"), setOf("mine")))
        assertEquals(Reached.ELSEWHERE to listOf("mine", "c"), reach(emptyList(), emptyList(), listOf("mine", "c"), setOf("c")))
    }
}
