package io.github.letdown2491.satori.repo

import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpamSignalsTest {
    private val files = mutableMapOf<String, MemoryPreferences>()
    private val context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            files.getOrPut(name) { MemoryPreferences() }
    }
    private val safety = SafetyPreferences(context, "me")
    private val signals = SpamSignals(safety, ContactRepository(context, "me")) { "me" }

    private val lookalike = "Claim yՕur frЕe SΟL now"
    private val template = "Unbox your Solana gift, free tokens inside for everyone https://ai.solhub.cc/?ref="

    private fun note(pubkey: String, content: String, kind: Int = 1) =
        NostrEvent(id = "$pubkey-$content", pubkey = pubkey, created_at = 1, kind = kind, tags = emptyList(), content = content, sig = "")

    @Test
    fun `lookalike notes are spam from the first one`() {
        assertEquals(SpamSignals.Reason.LOOKALIKE, signals.check(note("bot", lookalike)))
    }

    @Test
    fun `the same message from a third account is spam`() {
        assertNull(signals.check(note("a", template + "1")))
        assertNull(signals.check(note("b", template + "2")))
        assertEquals(SpamSignals.Reason.TEMPLATE, signals.check(note("c", template + "3")))
        // Earlier copies are spam when checked again.
        assertEquals(SpamSignals.Reason.TEMPLATE, signals.check(note("a", template + "1")))
    }

    @Test
    fun `your own notes, safelisted authors and other kinds are not checked`() {
        assertNull(signals.check(note("me", lookalike)))
        safety.addToSpamSafelist("friend")
        assertNull(signals.check(note("friend", lookalike)))
        assertNull(signals.check(note("bot", lookalike, kind = 7)))
    }

    @Test
    fun `nothing is checked while the spam filter is off`() {
        safety.setSpamFilterEnabled(false)
        assertNull(signals.check(note("bot", lookalike)))
    }

    @Test
    fun `an account repeating one long message is spam, and stays so after a restart`() {
        val message = "ETH Reward Alert! Instant check for active Ethereum wallets. Verify here: https://example.cc/?ref=1"
        val ledger = MemoryPreferences()
        val first = SpamSignals(safety, ContactRepository(context, "me"), ledger) { "me" }
        fun copy(i: Int) = NostrEvent("r$i", "bot", 1, 1, listOf(listOf("e", "post")), message, "")
        for (i in 0..4) assertNull(first.check(copy(i)))
        assertEquals(SpamSignals.Reason.REPEATS, first.check(copy(5)))
        val restarted = SpamSignals(safety, ContactRepository(context, "me"), ledger) { "me" }
        assertEquals(SpamSignals.Reason.REPEATS, restarted.check(copy(99)))
    }
}
