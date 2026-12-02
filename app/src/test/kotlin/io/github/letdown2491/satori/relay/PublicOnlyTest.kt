package io.github.letdown2491.satori.relay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class PublicOnlyTest {

    private fun public(ip: String) = PublicOnly.isPublic(InetAddress.getByName(ip))

    @Test
    fun `allows public addresses`() {
        assertTrue(public("1.1.1.1"))
        assertTrue(public("93.184.216.34"))
        assertTrue(public("2606:4700:4700::1111"))
        assertTrue(public("100.63.0.1"))
        assertTrue(public("172.32.0.1"))
    }

    @Test
    fun `blocks loopback, private and link-local addresses`() {
        listOf(
            "127.0.0.1", "10.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.1.1",
            "169.254.169.254", "0.0.0.0", "100.64.0.1", "224.0.0.1", "255.255.255.255",
            "::1", "::", "fe80::1", "fd00::1", "fc00::1", "ff02::1", "::ffff:192.168.1.1"
        ).forEach { assertFalse(it, public(it)) }
    }
}
