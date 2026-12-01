package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.MessageDigest

class Nip44Test {
    private val key = "c41c775356fd92eadc63ff5a0dc1da211b268cbea22316767095b2871ea1412d".hexToByteArray()
    private val nonce = ByteArray(32).also { it[31] = 1 }

    /** From the NIP. Messages of 65536 bytes or more use a longer length prefix. */
    @Test fun `long messages match the official test values`() {
        val expected = mapOf(
            65535 to "6d8c2810d1e870fbaa1f0a0937126cca837a15f9260e27060c331d70a3c0bc84",
            65536 to "b7b4edb36ba92e267d322d56d9aebc22e7fa96ff52e3c12adc07f07a43cbc616",
            65537 to "eeb7c7c5373894ea2c1547cfd3ccb15d5a0b2d619da852e5c79df792dcc9e435"
        )
        for ((length, hash) in expected) {
            val text = "a".repeat(length)
            val payload = Nip44.encryptWithNonce(text.toByteArray(), key, nonce)
            val actual = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).toHex()
            assertEquals("length $length", hash, actual)
            assertEquals(text, Nip44.decrypt(payload, key))
        }
    }

    @Test fun `a short message can't use the long prefix`() {
        val padded = ByteArray(6 + 32).also { it[5] = 1 }
        assertThrows(IllegalArgumentException::class.java) { Nip44.unpad(padded) }
    }

    @Test fun `lengths that don't match the data are refused`() {
        for (length in listOf(byteArrayOf(0, 0, 0x7f, -1, -1, -1), byteArrayOf(0, 0, -1, -1, -1, -1))) {
            assertThrows(IllegalArgumentException::class.java) { Nip44.unpad(length + ByteArray(32)) }
        }
    }
}
