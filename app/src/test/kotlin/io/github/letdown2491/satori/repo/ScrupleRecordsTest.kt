package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.NipScruple
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.text
import io.github.letdown2491.satori.ui.util.zapErrorTitle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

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

    private fun joined(id: String, balance: Long, fee: Long = 1, inOnePayment: Long = balance) =
        ScrupleMintState(id, "https://$id.example/", balance, inOnePayment, fee, 5, 4, 5_000, 1_000_000, 5_000, 1_000_000, 5_000)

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

    private fun received(id: String, person: String?, note: String, time: Long = 5) = ScrupleRecord(
        id, ScrupleRecord.Kind.ZAP_RECEIVED, 99, time, ScrupleRecord.Status.DONE, person = person, note = note
    )

    @Test fun `a real zap takes the place of a copy, once`() {
        val book = ScrupleRecordBook(FakeStore())
        book.put(received("copy", null, "n1"))
        assertNull("proves nothing", book.replaceCopy(received("another copy", null, "n1")))
        assertNull("other money", book.replaceCopy(received("other", "alice", "n2")))
        val real = received("real", "alice", "n1").copy(amount = 0, status = ScrupleRecord.Status.PENDING, message = "thanks")
        assertEquals(real.copy(amount = 99, status = ScrupleRecord.Status.DONE), book.replaceCopy(real))
        assertEquals(listOf("real"), book.all.map { it.id })
        assertNull(book.replaceCopy(received("thief", "mallory", "n1")))
    }

    @Test fun `the money in a dropped record is still known after a restart`() {
        val store = FakeStore()
        val book = ScrupleRecordBook(store)
        val note = "ab".repeat(32)
        book.put(received("old", "alice", note, time = 0))
        for (i in 1..ScrupleRecordBook.MAX_FINISHED) book.put(record("$i", i.toLong()))
        assertNull(book["old"])
        assertTrue(ScrupleRecordBook(store).hasNote(note))
        assertFalse(ScrupleRecordBook(store).hasNote("cd".repeat(32)))
    }

    @Test fun `a record that holds a token is never dropped`() {
        val book = ScrupleRecordBook(FakeStore())
        book.put(record("money", 0).copy(token = "scashAabc"))
        for (i in 1..ScrupleRecordBook.MAX_FINISHED + 5) book.put(record("$i", i.toLong()))
        assertEquals("scashAabc", book["money"]?.token)
    }

    @Test fun `a token nobody has yet doesn't need the mint`() {
        val open = record("a", 1, ScrupleRecord.Status.PENDING)
        assertTrue(open.isWaitingForMint)
        assertFalse(open.copy(token = "scashAabc").isWaitingForMint)
        assertFalse(record("b", 1).isWaitingForMint)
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

    @Test fun `a payment uses four pieces of money at most`() {
        assertEquals(0, ScrupleRepository.mostInOnePayment(emptyList()))
        assertEquals(7, ScrupleRepository.mostInOnePayment(listOf(3, 4)))
        assertEquals(26, ScrupleRepository.mostInOnePayment(listOf(5, 1, 8, 6, 7, 2)))
        val config = NipScruple.Config("ab".repeat(83), mints = listOf("a", "b").map { NipScruple.Mint(it, "https://$it") })
        val crumbs = joined("a", 900, inOnePayment = 100)
        assertEquals(ScrupleProblem.PIECES, problem { ScrupleRepository.pickMint(listOf(crumbs), config, 100) })
        assertEquals("a", ScrupleRepository.pickMint(listOf(crumbs), config, 99).id)
        assertEquals("b", ScrupleRepository.pickMint(listOf(crumbs, joined("b", 500)), config, 100).id)
    }

    /** A wallet file without its password, as after a damaged key store. */
    private fun lockedOut(folder: File, store: SecretStore = FakeStore(), tor: () -> Boolean = { false }) = ScrupleRepository(
        folder = { File(folder, it) }, secrets = { store }, isTorOn = tor
    ).also { File(folder, "me").apply { mkdirs() }.resolve(ScrupleRepository.WALLET_FILE).writeText("sealed") }

    private fun inFolder(test: suspend (File) -> Unit) {
        val folder = Files.createTempDirectory("scruple").toFile()
        try { runBlocking { test(folder) } } finally { folder.deleteRecursively() }
    }

    private suspend fun problemOf(block: suspend () -> Unit): ScrupleProblem? =
        try { block(); null } catch (e: ScrupleException) { e.problem }

    @Test fun `a wallet that can't be opened says so, and gets no new password`() = inFolder { folder ->
        val store = FakeStore()
        val repo = lockedOut(folder, store).also { it.reload("me") }
        assertEquals(ScrupleProblem.STORAGE, problemOf { repo.open() })
        assertEquals(ScrupleState(exists = true, problem = ScrupleProblem.STORAGE), repo.state.value)
        assertTrue(store.values.isEmpty())
    }

    @Test fun `a screen that closes late doesn't put away the wallet of the next one`() = inFolder { folder ->
        val repo = lockedOut(folder)
        repo.attach("old screen", "me")
        repo.attach("new screen", "me")
        repo.detach("old screen")
        assertTrue(repo.state.value.exists)
        repo.detach("new screen")
        assertFalse(repo.state.value.exists)
    }

    @Test fun `Tor turned on while work waits its turn stops it`() = inFolder { folder ->
        var checks = 0
        // Off when asked for, on by the time it starts.
        val repo = lockedOut(folder, tor = { checks++ > 0 }).also { it.reload("me") }
        assertEquals(ScrupleProblem.TOR, problemOf { repo.refresh() })
        assertEquals(2, checks)
    }

    @Test fun `a zap that's paid for but not delivered isn't called failed`() {
        for (problem in listOf(ScrupleProblem.UNFINISHED, ScrupleProblem.UNDELIVERED, ScrupleProblem.NOT_SIGNED))
            assertEquals(R.string.zap_not_finished, zapErrorTitle(problem.text()))
        assertEquals(R.string.zap_failed, zapErrorTitle(ScrupleProblem.BALANCE.text()))
        assertEquals(R.string.zap_failed, zapErrorTitle(UiText.Raw("no route")))
    }

    @Test fun `words can be pasted from a numbered list`() {
        assertEquals(listOf("zebra", "apple", "moon"), ScrupleRepository.words(" 1. Zebra\n2. apple,\t3) MOON "))
        assertTrue(ScrupleRepository.words(" \n").isEmpty())
    }
}
