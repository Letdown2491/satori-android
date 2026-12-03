package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.BunkerConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountStoreTest {
    private val prefs = FakePrefs()
    private val store = AccountStore(prefs)

    @Test fun `the active account kept in memory matches what's saved`() {
        assertNull(store.activePubkey)
        store.signInWithKey("a", "a-key")
        assertTrue(store.signInWithoutKey("b", SigningMode.REMOTE, signerPackage = "signer"))
        assertEquals("b", store.activePubkey)
        assertEquals(SigningMode.REMOTE, store.signingMode)

        store.switchTo("a")
        assertEquals("a", store.activePubkey)
        assertEquals(SigningMode.LOCAL, store.signingMode)
        assertEquals("a", AccountStore(prefs).activePubkey)

        store.switchTo("missing")
        assertEquals("a", store.activePubkey)

        store.remove("b")
        assertEquals("a", store.activePubkey)
        store.remove("a")
        assertNull(store.activePubkey)
        assertNull(AccountStore(prefs).activePubkey)
    }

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

    private fun bunker(key: String) = BunkerConnection("signer", listOf("wss://old.example"), key)

    private fun signInWithBunker(pubkey: String, connection: BunkerConnection, deleteSavedKey: Boolean = false) =
        store.signInWithoutKey(
            pubkey, SigningMode.BUNKER, deleteSavedKey = deleteSavedKey, bunker = connection
        )

    @Test fun `each account keeps its own remote signer connection`() {
        assertTrue(signInWithBunker("a", bunker("a-client")))
        assertTrue(signInWithBunker("b", bunker("b-client")))
        store.switchTo("a")
        assertEquals(SigningMode.BUNKER, store.signingMode)
        assertNull(store.activePrivkey)

        val reopened = AccountStore(prefs)
        assertEquals("a-client", reopened.bunker("a")?.clientKey)
        assertEquals("b-client", reopened.bunker("b")?.clientKey)

        store.remove("a")
        assertNull(store.bunker("a"))
        assertFalse(prefs.values.values.any { "a-client" in it.toString() })
        assertEquals("b-client", store.bunker("b")?.clientKey)
    }

    @Test fun `a remote signer doesn't replace a saved key unless the user confirms`() {
        store.signInWithKey("a", "a-key")
        assertFalse(signInWithBunker("a", bunker("client")))
        assertEquals("a-key", store.savedKey("a"))
        assertNull(store.bunker("a"))

        assertTrue(signInWithBunker("a", bunker("client"), deleteSavedKey = true))
        assertNull(store.savedKey("a"))
        assertEquals("client", store.bunker("a")?.clientKey)
    }

    @Test fun `signing in another way deletes the remote signer connection`() {
        signInWithBunker("a", bunker("client"))
        store.signInWithoutKey("a", SigningMode.READ_ONLY)
        assertNull(store.bunker("a"))
    }

    @Test fun `late relay changes don't bring back an old connection`() {
        val old = bunker("old")
        signInWithBunker("a", old)
        store.updateBunkerRelays("a", old, listOf("wss://new.example"))
        assertEquals(listOf("wss://new.example"), store.bunker("a")?.relays)

        signInWithBunker("a", bunker("new"))
        store.updateBunkerRelays("a", old, listOf("wss://late.example"))
        assertEquals(bunker("new"), store.bunker("a"))

        store.remove("a")
        store.updateBunkerRelays("a", bunker("new"), listOf("wss://late.example"))
        assertNull(store.bunker("a"))
    }
}
