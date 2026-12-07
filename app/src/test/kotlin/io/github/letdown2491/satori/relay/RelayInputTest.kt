package io.github.letdown2491.satori.relay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelayInputTest {
    @Test
    fun addressesAreTidied() {
        assertEquals("wss://relay.example.com", RelayConfig.normalizeInput("  relay.example.com/ "))
        assertEquals("wss://relay.example.com/inbox", RelayConfig.normalizeInput("WSS://Relay.Example.com/inbox"))
        assertEquals("ws://relay.example.com", RelayConfig.normalizeInput("ws://relay.example.com"))
        assertEquals("", RelayConfig.normalizeInput("   "))
    }

    @Test
    fun rejectionsSayWhy() {
        assertNull(RelayConfig.rejection("wss://relay.example.com"))
        assertEquals(RelayConfig.Companion.Rejection.NOT_WSS, RelayConfig.rejection("ws://relay.example.onion"))
        assertEquals(RelayConfig.Companion.Rejection.HAS_PORT, RelayConfig.rejection("wss://relay.example.com:4848"))
        assertEquals(RelayConfig.Companion.Rejection.PRIVATE_HOST, RelayConfig.rejection("wss://192.168.1.10"))
        assertEquals(RelayConfig.Companion.Rejection.PRIVATE_HOST, RelayConfig.rejection("wss://localhost"))
    }
}
