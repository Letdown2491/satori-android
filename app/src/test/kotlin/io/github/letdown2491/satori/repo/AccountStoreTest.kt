package io.github.letdown2491.satori.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountStoreTest {
    private val prefs = FakePrefs()
    private val store = AccountStore(prefs)

    @Test fun `removing a new account keeps the others and their keys`() {
        store.signInWithKey("first", "first-key")
        store.signInWithoutKey("signer", SigningMode.REMOTE, "amber")
        store.signInWithKey("new", "new-key")

        store.remove("new")

        assertNull(store.activePubkey)
        assertNull(store.activePrivkey)
        assertNull(store.savedKey("new"))
        assertEquals(listOf("first", "signer"), store.accounts.value.map { it.pubkeyHex })

        store.switchTo("first")
        assertEquals("first-key", store.activePrivkey)
        assertEquals(SigningMode.LOCAL, store.signingMode)
        store.switchTo("signer")
        assertNull(store.activePrivkey)
        assertEquals("amber", store.signerPackage)
        assertEquals("first-key", store.savedKey("first"))
    }

    @Test fun `removing an inactive account doesn't sign out the active one`() {
        store.signInWithKey("first", "first-key")
        store.signInWithKey("second", "second-key")
        store.remove("first")
        assertEquals("second", store.activePubkey)
        assertEquals("second-key", store.activePrivkey)
    }

    @Test fun `a saved key isn't deleted unless the user confirms`() {
        for (mode in listOf(SigningMode.REMOTE, SigningMode.READ_ONLY)) {
            store.signInWithKey("account", "key")
            store.signInWithKey("other", "other-key")
            val before = HashMap(prefs.values)

            assertFalse(store.signInWithoutKey("account", mode, "amber"))
            assertEquals(before, prefs.values)

            assertTrue(store.signInWithoutKey("account", mode, "amber", deleteSavedKey = true))
            assertNull(store.savedKey("account"))
            assertNull(store.activePrivkey)
            assertEquals(mode, store.signingMode)
            assertEquals("account", store.activePubkey)
            assertEquals("other-key", store.savedKey("other"))
        }
    }

    @Test fun `signing in without a saved key needs no confirmation`() {
        store.signInWithKey("other", "other-key")
        assertTrue(store.signInWithoutKey("account", SigningMode.READ_ONLY))
        assertTrue(store.signInWithoutKey("account", SigningMode.REMOTE, "amber"))
        assertEquals("other-key", store.savedKey("other"))
        assertEquals(2, store.accounts.value.size)
    }

    @Test fun `an account from a single-account version keeps its key`() {
        val old = FakePrefs()
        old.values += mapOf("pubkey" to "old", "privkey" to "old-key", "signing_mode" to "LOCAL")
        val migrated = AccountStore(old)
        assertEquals(listOf("old"), migrated.accounts.value.map { it.pubkeyHex })
        assertEquals("old-key", old.values["privkey_old"])
        assertFalse(migrated.signInWithoutKey("old", SigningMode.REMOTE, "amber"))
        assertEquals("old-key", migrated.activePrivkey)
    }
}
