package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bitcoin testnet detection, scanned bech32 case, and the Lightning ticker. */
class NipA3BitcoinTest {

    private val mainBech32 = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
    private val testBech32 = "tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx"

    @Test
    fun `testnet addresses are detected`() {
        assertTrue(NipA3.isBitcoinTestnetAddress(testBech32))
        assertTrue(NipA3.isBitcoinTestnetAddress(testBech32.uppercase()))
        assertTrue(NipA3.isBitcoinTestnetAddress("bcrt1qw508d6qejxtdg4y5r3zarvary0c5xw7kygt080"))
        assertTrue(NipA3.isBitcoinTestnetAddress("tsp1qqgste7k9hx0qftg6qmwlkqtwuy6cycyavzmzj85c6qdfhjdpdjtdgqjuexzk6murw56suy3e0rd2cgqvycxttddwsvgxe2usfpxumr70xc9pkqwv"))
        assertTrue(NipA3.isBitcoinTestnetAddress("mipcBbFg9gMiCh81Kj8tqqdgoZub1ZJRfn"))
        assertTrue(NipA3.isBitcoinTestnetAddress("2MzQwSSnBHWHqSAqtTVQ6v47XtaisrJa1Vc"))
    }

    @Test
    fun `mainnet addresses are not testnet`() {
        assertFalse(NipA3.isBitcoinTestnetAddress(mainBech32))
        assertFalse(NipA3.isBitcoinTestnetAddress("1BvBMSEYstWetqTFn5Au4m4GFg7xJaNVN2"))
        assertFalse(NipA3.isBitcoinTestnetAddress("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy"))
        assertFalse(NipA3.isBitcoinTestnetAddress("₿alice@example.com"))
    }

    @Test
    fun `scanned uppercase bech32 is stored lowercase`() {
        assertEquals(NipA3.ScanResult("bitcoin", mainBech32), NipA3.parseScannedUri("BITCOIN:${mainBech32.uppercase()}?amount=0.1"))
        assertEquals(NipA3.ScanResult(null, mainBech32), NipA3.parseScannedUri(mainBech32.uppercase()))
        assertEquals(NipA3.ScanResult("bitcoin", mainBech32), NipA3.parseScannedUri("payto://bitcoin/${mainBech32.uppercase()}"))
    }

    @Test
    fun `base58 addresses keep their case`() {
        val legacy = "1BvBMSEYstWetqTFn5Au4m4GFg7xJaNVN2"
        assertEquals(NipA3.ScanResult("bitcoin", legacy), NipA3.parseScannedUri("bitcoin:$legacy"))
    }

    @Test
    fun `lightning has no ticker`() {
        assertNull(NipA3.ticker("lightning"))
        assertEquals("BTC", NipA3.ticker("bitcoin"))
    }
}
