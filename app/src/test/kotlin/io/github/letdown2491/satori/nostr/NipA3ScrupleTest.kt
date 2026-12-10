package io.github.letdown2491.satori.nostr

import io.github.letdown2491.satori.nostr.NipA3.ScrupleNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scruple (XSL) payment targets. Vectors come from Scruple's own Bech32m encoder. */
class NipA3ScrupleTest {

    private val hashHex = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"
    private val mainV1 = "xsl1pqqqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qarc0saglnse"
    private val mainV2 = "xsl1zqqqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qarc0s44xu7j"
    private val testnet = "txsl1pqqqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qarc0sk8md0v"
    private val devnet = "dxsl1pqqqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qarc0sn2wlhz"

    @Test
    fun `scruple is a recognized type`() {
        assertTrue("scruple" in NipA3.RECOGNIZED)
        assertEquals("Scruple", NipA3.displayName("scruple"))
        assertEquals("XSL", NipA3.ticker("scruple"))
    }

    @Test
    fun `wallet link falls back to payto until a wallet handles scruple`() {
        val uri = NipA3.nativeUri(NipA3.PaymentTarget("scruple", mainV1))
        assertEquals("payto://scruple/$mainV1", uri)
    }

    @Test
    fun `bech32m addresses report their network`() {
        assertEquals(ScrupleNetwork.MAINNET, NipA3.scrupleNetwork(mainV1))
        assertEquals(ScrupleNetwork.MAINNET, NipA3.scrupleNetwork(mainV2))
        assertEquals(ScrupleNetwork.MAINNET, NipA3.scrupleNetwork(mainV1.uppercase()))
        assertEquals(ScrupleNetwork.TESTNET, NipA3.scrupleNetwork(testnet))
        assertEquals(ScrupleNetwork.DEVNET, NipA3.scrupleNetwork(devnet))
    }

    @Test
    fun `legacy hex addresses count as mainnet`() {
        assertEquals(ScrupleNetwork.MAINNET, NipA3.scrupleNetwork("xsl1:$hashHex"))
        assertEquals(ScrupleNetwork.MAINNET, NipA3.scrupleNetwork("xsl2:$hashHex"))
    }

    @Test
    fun `typos and other shapes are not scruple addresses`() {
        // One character changed breaks the checksum.
        assertNull(NipA3.scrupleNetwork(mainV1.replaceRange(10, 11, "x")))
        assertNull(NipA3.scrupleNetwork(mainV1.dropLast(1)))
        assertNull(NipA3.scrupleNetwork(mainV1.take(20) + mainV1.drop(20).uppercase()))
        assertNull(NipA3.scrupleNetwork("xsl3:$hashHex"))
        assertNull(NipA3.scrupleNetwork("xsl1:${hashHex.dropLast(2)}"))
        assertNull(NipA3.scrupleNetwork("bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq"))
        assertNull(NipA3.scrupleNetwork(""))
    }

    @Test
    fun `scanning a bare address picks the scruple type`() {
        assertEquals(NipA3.ScanResult("scruple", mainV1), NipA3.parseScannedUri(mainV1))
        assertEquals(NipA3.ScanResult("scruple", mainV1), NipA3.parseScannedUri(mainV1.uppercase()))
        assertEquals(NipA3.ScanResult("scruple", testnet), NipA3.parseScannedUri(testnet))
        assertEquals(NipA3.ScanResult("scruple", devnet), NipA3.parseScannedUri(" $devnet "))
    }

    @Test
    fun `scanning the legacy form is not read as a scheme`() {
        val legacy = "xsl1:$hashHex"
        assertEquals(NipA3.ScanResult("scruple", legacy), NipA3.parseScannedUri(legacy))
    }

    @Test
    fun `scanning payto and scruple schemes keeps the address`() {
        assertEquals(NipA3.ScanResult("scruple", mainV1), NipA3.parseScannedUri("payto://scruple/$mainV1"))
        assertEquals(NipA3.ScanResult("scruple", mainV1), NipA3.parseScannedUri("scruple:$mainV1?amount=1"))
    }
}
