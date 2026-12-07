package io.github.letdown2491.satori.relay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EphemeralRelayUrlTest {
    private fun allowed(url: String, local: String? = null) = RelayPool.isAllowedEphemeralUrl(url, local)

    @Test fun `public wss relays are allowed`() {
        assertTrue(allowed("wss://relay.example.com"))
    }

    @Test fun `plain ws addresses from other people are refused`() {
        assertFalse(allowed("ws://relay.example.com:8080"))
        assertFalse(allowed("ws://192.168.1.1:80"))
        assertFalse(allowed("ws://127.0.0.1:4869"))
        assertFalse(allowed("ws://localhost:4869"))
    }

    @Test fun `the local relay the user set up is allowed`() {
        assertTrue(allowed("ws://127.0.0.1:4869", local = "ws://127.0.0.1:4869"))
        assertTrue(allowed("ws://192.168.1.20:7777", local = "ws://192.168.1.20:7777"))
    }

    @Test fun `only that one address, not any other local one`() {
        assertFalse(allowed("ws://192.168.1.1:80", local = "ws://127.0.0.1:4869"))
    }

    @Test fun `private and port addresses on wss stay refused`() {
        assertFalse(allowed("wss://192.168.1.1"))
        assertFalse(allowed("wss://relay.example.com:8443"))
        assertFalse(allowed("wss://localhost"))
    }
}
