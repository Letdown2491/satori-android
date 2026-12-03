package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.viewmodel.StartupCoordinator.Companion.GIFT_WRAP_BACKDATE_SECS
import io.github.letdown2491.satori.viewmodel.StartupCoordinator.Companion.sinceForAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #62: repeated DM, notification and live chat requests ask only for what's new. */
class RepeatedSyncTest {
    @Test fun `the first request of a session starts from the beginning`() {
        assertNull(sinceForAccount(null, "alice", GIFT_WRAP_BACKDATE_SECS))
    }

    @Test fun `later requests start two days and ten minutes before the last`() {
        val last = "alice" to 1_000_000L
        assertEquals(1_000_000L - 2 * 24 * 3600 - 600, sinceForAccount(last, "alice", GIFT_WRAP_BACKDATE_SECS))
    }

    @Test fun `another account starts from the beginning`() {
        assertNull(sinceForAccount("alice" to 1_000_000L, "bob", GIFT_WRAP_BACKDATE_SECS))
    }
}
