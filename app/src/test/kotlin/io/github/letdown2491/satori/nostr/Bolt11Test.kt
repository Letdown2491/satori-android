package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Invoices are built here with a valid bech32 checksum and a dummy signature, because Satori
 * checks the checksum but leaves the signature to the wallet.
 */
class Bolt11Test {

    private val now = 1_800_000_000L

    @Test
    fun `reads exact millisat amounts for every multiplier`() {
        assertEquals(100_000_000_000L, decode("lnbc1").amountMsats)
        assertEquals(2_500_000_000L, decode("lnbc25m").amountMsats)
        assertEquals(2_500_000L, decode("lnbc25u").amountMsats)
        assertEquals(2_500L, decode("lnbc25n").amountMsats)
        assertEquals(1_234L, decode("lnbc12340p").amountMsats)
        assertEquals(1L, decode("lnbc10p").amountMsats)
    }

    @Test
    fun `keeps sub-sat amounts instead of rounding them down`() {
        val decoded = Bolt11.decode(invoice("lnbc12345p"))
        assertNull(decoded) // not a whole number of millisats
        val subSat = decode("lnbc15n")
        assertEquals(1_500L, subSat.amountMsats)
        assertEquals(1L, subSat.amountSats)
    }

    @Test
    fun `an invoice with no amount has a null amount`() {
        assertNull(decode("lnbc").amountMsats)
    }

    @Test
    fun `rejects a damaged checksum`() {
        val good = invoice("lnbc25u")
        val last = good.last()
        val damaged = good.dropLast(1) + (if (last == 'q') 'p' else 'q')
        assertNull(Bolt11.decode(damaged))
    }

    @Test
    fun `rejects a changed amount even with the old checksum`() {
        val good = invoice("lnbc25u")
        assertNull(Bolt11.decode(good.replaceFirst("lnbc25u", "lnbc26u")))
    }

    @Test
    fun `rejects amounts that overflow`() {
        assertNull(Bolt11.decode(invoice("lnbc99999999999999")))
    }

    @Test
    fun `reads the description hash`() {
        val hash = ByteArray(32) { it.toByte() }
        val decoded = Bolt11.decode(invoice("lnbc25u", descriptionHash = hash))!!
        assertEquals(hash.joinToString("") { "%02x".format(it) }, decoded.descriptionHash)
    }

    @Test
    fun `checkPayable accepts the exact amount`() {
        assertNull(Bolt11.checkPayable(invoice("lnbc25u"), 2_500_000L, now))
    }

    @Test
    fun `checkPayable rejects a higher or lower amount`() {
        assertEquals(Bolt11.Problem.WRONG_AMOUNT, Bolt11.checkPayable(invoice("lnbc26u"), 2_500_000L, now))
        assertEquals(Bolt11.Problem.WRONG_AMOUNT, Bolt11.checkPayable(invoice("lnbc24u"), 2_500_000L, now))
    }

    @Test
    fun `checkPayable rejects a sub-sat difference`() {
        assertEquals(Bolt11.Problem.WRONG_AMOUNT, Bolt11.checkPayable(invoice("lnbc25001n"), 2_500_000L, now))
    }

    @Test
    fun `checkPayable rejects a missing amount`() {
        assertEquals(Bolt11.Problem.NO_AMOUNT, Bolt11.checkPayable(invoice("lnbc"), 2_500_000L, now))
    }

    @Test
    fun `checkPayable rejects an expired invoice`() {
        val old = invoice("lnbc25u", timestamp = now - 7200, expiry = 3600)
        assertEquals(Bolt11.Problem.EXPIRED, Bolt11.checkPayable(old, 2_500_000L, now))
    }

    @Test
    fun `checkPayable rejects a damaged invoice`() {
        assertEquals(Bolt11.Problem.INVALID, Bolt11.checkPayable("lnbc25u1notaninvoice", 2_500_000L, now))
    }

    private fun decode(hrp: String) = Bolt11.decode(invoice(hrp))!!

    companion object {
        private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

        /** Builds an invoice with a valid checksum. The signature is all zeros. */
        fun invoice(
            hrp: String,
            timestamp: Long = 1_800_000_000L,
            expiry: Long = 3600,
            descriptionHash: ByteArray? = null,
            paymentHash: ByteArray = ByteArray(32) { 7 }
        ): String {
            val data = mutableListOf<Int>()
            for (i in 6 downTo 0) data += ((timestamp shr (i * 5)) and 31).toInt()
            fun tag(type: Int, values: List<Int>) {
                data += type; data += values.size shr 5; data += values.size and 31; data += values
            }
            tag(1, to5(paymentHash))
            descriptionHash?.let { tag(23, to5(it)) }
            tag(6, intToFives(expiry))
            repeat(104) { data += 0 }
            val values = data.toIntArray()
            val checksum = Nip19.bech32Checksum(hrp, values)
            return hrp + "1" + (values + checksum).joinToString("") { CHARSET[it].toString() }
        }

        private fun to5(bytes: ByteArray): List<Int> {
            val out = mutableListOf<Int>(); var acc = 0; var bits = 0
            for (b in bytes) {
                acc = (acc shl 8) or (b.toInt() and 0xff); bits += 8
                while (bits >= 5) { bits -= 5; out += (acc shr bits) and 31 }
            }
            if (bits > 0) out += (acc shl (5 - bits)) and 31
            return out
        }

        private fun intToFives(value: Long): List<Int> {
            val out = mutableListOf<Int>(); var v = value
            do { out.add(0, (v and 31).toInt()); v = v shr 5 } while (v > 0)
            return out
        }
    }
}
