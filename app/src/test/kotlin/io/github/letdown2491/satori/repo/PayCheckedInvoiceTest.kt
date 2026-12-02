package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Bolt11
import io.github.letdown2491.satori.nostr.Bolt11Test
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PayCheckedInvoiceTest {

    private val recipient = "a".repeat(64)
    private val fresh = System.currentTimeMillis() / 1000

    private fun pay(invoice: String, amountMsats: Long): Pair<Result<Unit>, List<String>> {
        val paid = mutableListOf<String>()
        val result = runBlocking {
            payCheckedInvoice(invoice, amountMsats, recipient) { paid += it; Result.success("preimage") }
        }
        return result to paid
    }

    @Test
    fun `pays an invoice for the requested amount`() {
        val invoice = Bolt11Test.invoice("lnbc21u", timestamp = fresh)
        val (result, paid) = pay(invoice, 2_100_000L)
        assertTrue(result.isSuccess)
        assertEquals(listOf(invoice), paid)
    }

    @Test
    fun `never calls the wallet for a larger invoice`() {
        val (result, paid) = pay(Bolt11Test.invoice("lnbc210u", timestamp = fresh), 2_100_000L)
        assertEquals(Bolt11.Problem.WRONG_AMOUNT, (result.exceptionOrNull() as InvoiceRejectedException).problem)
        assertTrue(paid.isEmpty())
    }

    @Test
    fun `never calls the wallet for an invoice with no amount`() {
        val (result, paid) = pay(Bolt11Test.invoice("lnbc", timestamp = fresh), 2_100_000L)
        assertEquals(Bolt11.Problem.NO_AMOUNT, (result.exceptionOrNull() as InvoiceRejectedException).problem)
        assertTrue(paid.isEmpty())
    }

    @Test
    fun `never calls the wallet for an expired invoice`() {
        val (result, paid) = pay(Bolt11Test.invoice("lnbc21u", timestamp = fresh - 7200), 2_100_000L)
        assertEquals(Bolt11.Problem.EXPIRED, (result.exceptionOrNull() as InvoiceRejectedException).problem)
        assertTrue(paid.isEmpty())
    }

    @Test
    fun `never calls the wallet for a damaged invoice`() {
        val damaged = Bolt11Test.invoice("lnbc21u", timestamp = fresh).replaceFirst("lnbc21u", "lnbc22u")
        val (result, paid) = pay(damaged, 2_100_000L)
        assertEquals(Bolt11.Problem.INVALID, (result.exceptionOrNull() as InvoiceRejectedException).problem)
        assertTrue(paid.isEmpty())
    }
}
