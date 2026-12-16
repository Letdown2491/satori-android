package io.github.letdown2491.satori.relay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkTest {
    @Test
    fun aRelayOnThisPhoneNeedsNoPermission() {
        assertFalse(LocalNetwork.needsPermission("ws://localhost:7777"))
        assertFalse(LocalNetwork.needsPermission("ws://127.0.0.1:4869/"))
        assertFalse(LocalNetwork.needsPermission("ws://relay.localhost:80"))
        assertFalse(LocalNetwork.needsPermission("ws://[::1]:7777"))
    }

    @Test
    fun aRelayOnAnotherDeviceNeedsIt() {
        assertTrue(LocalNetwork.needsPermission("ws://192.168.1.20:7777"))
        assertTrue(LocalNetwork.needsPermission("ws://10.0.0.5"))
        assertTrue(LocalNetwork.needsPermission("ws://172.16.3.4:8080/path"))
        assertTrue(LocalNetwork.needsPermission("ws://umbrel.local:4848"))
    }
}
