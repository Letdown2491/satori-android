package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Nip17SenderTest {
    @Test fun `refuses a sender other than the one who sealed the message`() {
        assertFalse(Nip17.isSealedBySender("someone-else", "sealer"))
        assertTrue(Nip17.isSealedBySender("sealer", "sealer"))
    }
}
