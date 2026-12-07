package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyLedgerTest {
    private fun reply(id: String, pubkey: String = "alice", content: String = "hi") =
        NostrEvent(id = id, pubkey = pubkey, created_at = 1L, kind = 1, tags = emptyList(), content = content, sig = "")

    private val all: (NostrEvent) -> Boolean = { true }

    @Test
    fun duplicatesCountOnce() {
        val ledger = ReplyLedger()
        assertTrue(ledger.add("post", "r1", reply("r1")))
        assertFalse(ledger.add("post", "r1", reply("r1")))
        assertFalse(ledger.add("post", "r1", null))
        assertEquals(1, ledger.count("post", all))
    }

    @Test
    fun hiddenRepliesDontCountAndComeBackWhenTheRulesChange() {
        val ledger = ReplyLedger()
        ledger.add("post", "r1", reply("r1", pubkey = "alice"))
        ledger.add("post", "r2", reply("r2", pubkey = "spammer"))
        var muted = setOf("spammer")
        val visible: (NostrEvent) -> Boolean = { it.pubkey !in muted }
        assertEquals(1, ledger.count("post", visible))
        muted = emptySet()
        assertEquals(2, ledger.count("post", visible))
    }

    @Test
    fun deletedRepliesStopCountingInEitherOrder() {
        val ledger = ReplyLedger()
        ledger.add("post", "r1", reply("r1"))
        assertTrue(ledger.remove("r1"))
        assertEquals(0, ledger.count("post", all))
        // The deletion arrived first: the reply never counts.
        ledger.remove("r2")
        assertFalse(ledger.add("post", "r2", reply("r2")))
        assertEquals(0, ledger.count("post", all))
    }

    @Test
    fun aReplyKnownOnlyByIdIsCheckedOnceItsEventArrives() {
        val ledger = ReplyLedger()
        ledger.add("post", "r1", null)
        val visible: (NostrEvent) -> Boolean = { it.pubkey != "spammer" }
        assertEquals(1, ledger.count("post", visible))
        ledger.add("post", "r1", reply("r1", pubkey = "spammer"))
        assertEquals(0, ledger.count("post", visible))
    }

    @Test
    fun repliesPastTheLimitStillCount() {
        val ledger = ReplyLedger(perParent = 2)
        for (i in 1..5) ledger.add("post", "r$i", reply("r$i"))
        assertEquals(5, ledger.count("post", all))
        assertFalse(ledger.add("post", "r5", reply("r5")))
        ledger.remove("r4")
        assertEquals(4, ledger.count("post", all))
    }

    @Test
    fun theLeastRecentlyUsedPostsAreDropped() {
        val ledger = ReplyLedger(maxParents = 2)
        ledger.add("a", "r1", reply("r1"))
        ledger.add("b", "r2", reply("r2"))
        ledger.add("c", "r3", reply("r3"))
        assertEquals(0, ledger.count("a", all))
        assertEquals(1, ledger.count("c", all))
    }

    @Test
    fun clearingForgetsEverything() {
        val ledger = ReplyLedger()
        ledger.add("post", "r1", reply("r1"))
        ledger.remove("r9")
        ledger.clear()
        assertEquals(0, ledger.count("post", all))
        assertTrue(ledger.add("post", "r9", reply("r9")))
    }
}
