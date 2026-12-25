package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NipScruple
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrupleRecordsTest {
    private class FakeStore(var works: Boolean = true) : SecretStore {
        val values = mutableMapOf<String, String>()
        override fun get(name: String) = values[name]
        override fun put(name: String, value: String): Boolean { if (works) values[name] = value; return works }
        override fun clear() = values.clear()
    }

    private val mint = NipScruple.Mint("1".repeat(64), "https://mint.example")

    private fun record(id: String, time: Long, status: ScrupleRecord.Status = ScrupleRecord.Status.DONE) =
        ScrupleRecord(id, ScrupleRecord.Kind.ZAP_SENT, 100, time, status)

    private fun joined(id: String, balance: Long, fee: Long = 1) =
        ScrupleMintState(id, "https://$id.example/", balance, fee, 5, 4, 5_000, 1_000_000, 5_000, 1_000_000, 5_000)

    private fun problem(block: () -> Unit) = assertThrows(ScrupleException::class.java) { block() }.problem

    @Test fun `an unfinished zap keeps all it needs after a restart`() {
        val store = FakeStore()
        val zap = OutgoingZap(NipScruple.Target("b".repeat(64), "e".repeat(64)), mint, "a".repeat(64), "5".repeat(64), anonymousKey = "7".repeat(64))
        val open = record("zap", 5, ScrupleRecord.Status.PENDING).copy(zap = zap, token = "scashAabc")
        ScrupleRecordBook(store).put(open)
        assertEquals(open, ScrupleRecordBook(store)["zap"])
        assertTrue(open.isUndelivered)
        assertFalse(open.copy(token = null).isUndelivered)
    }

    @Test fun `old finished records go first and open ones never do`() {
        val book = ScrupleRecordBook(FakeStore())
        book.put(record("open", 0, ScrupleRecord.Status.PENDING))
        for (i in 1..ScrupleRecordBook.MAX_FINISHED + 5) book.put(record("$i", i.toLong()))
        assertEquals(ScrupleRecordBook.MAX_FINISHED + 1, book.all.size)
        assertNotNull(book["open"])
        assertNull(book["5"])
        assertNotNull(book["6"])
        assertEquals("${ScrupleRecordBook.MAX_FINISHED + 5}", book.all.first().id)
    }

    @Test fun `a record that can't be saved stops the payment`() {
        val book = ScrupleRecordBook(FakeStore(works = false))
        assertEquals(ScrupleProblem.STORAGE, problem { book.put(record("a", 1)) })
        assertTrue(book.all.isEmpty())
    }

    @Test fun `pays from the fullest mint both sides use`() {
        val config = NipScruple.Config("ab".repeat(83), mints = listOf("a", "b", "z").map { NipScruple.Mint(it, "https://$it") })
        val mints = listOf(joined("a", 500), joined("b", 900), joined("c", 9_000))
        assertEquals("b", ScrupleRepository.pickMint(mints, config, 899).id)
        assertEquals(ScrupleProblem.BALANCE, problem { ScrupleRepository.pickMint(mints, config, 900) })
        assertEquals(ScrupleProblem.NO_COMMON_MINT, problem { ScrupleRepository.pickMint(mints.takeLast(1), config, 5) })
    }

    @Test fun `a zap the fee would eat isn't sent`() {
        val config = NipScruple.Config("ab".repeat(83), mints = listOf(NipScruple.Mint("a", "https://a")))
        assertEquals(ScrupleProblem.TOO_SMALL, problem { ScrupleRepository.pickMint(listOf(joined("a", 500)), config, 1) })
        assertEquals(ScrupleProblem.TOO_SMALL, problem { ScrupleRepository.pickMint(listOf(joined("a", 500)), config, 0) })
        assertEquals("a", ScrupleRepository.pickMint(listOf(joined("a", 500)), config, 2).id)
    }

    @Test fun `words can be pasted from a numbered list`() {
        assertEquals(listOf("zebra", "apple", "moon"), ScrupleRepository.words(" 1. Zebra\n2. apple,\t3) MOON "))
        assertTrue(ScrupleRepository.words(" \n").isEmpty())
    }
}
