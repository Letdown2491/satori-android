package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertThrows
import org.junit.Test

/** Valid signatures need the native library, so this covers what must be refused. */
class CheckSignedEventTest {
    private val requested = NostrEvent.createUnsigned("a".repeat(64), 3, "", listOf(listOf("p", "b")), 1)

    private fun refuse(signed: NostrEvent) {
        assertThrows(SignerMismatchException::class.java) { checkSignedEvent(requested, signed) }
    }

    @Test fun `refuses another account, changed tags, a changed time and no signature`() {
        refuse(NostrEvent.createUnsigned("c".repeat(64), 3, "", requested.tags, 1))
        refuse(NostrEvent.createUnsigned(requested.pubkey, 3, "", emptyList(), 1))
        refuse(NostrEvent.createUnsigned(requested.pubkey, 3, "", requested.tags, 2))
        refuse(requested.copy(tags = emptyList()))
        refuse(requested)
    }

    @Test fun `refuses anything that isn't NIP-44 text`() {
        for (reply in listOf("", "Could not encrypt", "[]", "Ag==")) {
            assertThrows(SignerMismatchException::class.java) { checkEncrypted(reply) }
        }
        val valid = java.util.Base64.getEncoder().encodeToString(ByteArray(99).also { it[0] = 2 })
        checkEncrypted(valid)
    }
}
