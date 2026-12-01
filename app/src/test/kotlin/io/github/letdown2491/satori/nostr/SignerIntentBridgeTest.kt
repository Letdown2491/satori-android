package io.github.letdown2491.satori.nostr

import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignerIntentBridgeTest {
    @Test fun `a request opens the signer only once`() {
        val request = SignRequest(android.content.Intent(), CompletableDeferred())
        assertTrue(request.claim())
        assertFalse(request.claim())
    }
}
