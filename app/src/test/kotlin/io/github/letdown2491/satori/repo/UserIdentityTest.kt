package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.relay.RelayConfig
import io.github.letdown2491.satori.viewmodel.FeedSubscriptionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserIdentityTest {
    private val account = "a".repeat(64)
    private val anon = "c".repeat(64)
    private val store = AccountStore(FakePrefs()).also { it.signInWithKey(account, "b".repeat(64)) }
    private val anonymous = AnonymousIdentity()
    private val identity = UserIdentity(store, anonymous)

    private fun startSession() {
        val keypair = Keys.Keypair(ByteArray(32) { 0xdd.toByte() }, ByteArray(32) { 0xcc.toByte() })
        anonymous.session = AnonymousIdentity.Session(keypair, "Quiet Fox")
    }

    @Test fun `an anonymous session uses its own key and the account comes back after it`() {
        assertEquals(account, identity.pubkeyHex)
        startSession()
        assertEquals(anon, identity.pubkeyHex)
        assertEquals("d".repeat(64), identity.keypair?.privkey?.toHex())
        assertEquals("The account's data can still be found", account, store.activePubkey)

        anonymous.session = null
        assertEquals(account, identity.pubkeyHex)
        assertEquals("b".repeat(64), identity.keypair?.privkey?.toHex())
    }

    @Test fun `an anonymous session signs with its own key even if the account uses a signer app`() {
        store.signInWithoutKey(account, SigningMode.REMOTE, "amber", deleteSavedKey = true)
        startSession()
        assertEquals(SigningMode.LOCAL, identity.signingMode)
        assertEquals(anon, identity.keypair?.pubkey?.toHex())
    }

    @Test fun `neither key can change the account's settings during an anonymous session`() {
        assertTrue(identity.ownsAccountSettings(account))
        startSession()
        assertFalse(identity.ownsAccountSettings(account))
        assertFalse(identity.ownsAccountSettings(anon))
    }

    @Test fun `an anonymous session doesn't use the account's relays or servers`() {
        val own = listOf(RelayConfig("wss://mine.example", read = true, write = true))
        assertEquals(own, identity.relays(own))
        startSession()
        assertEquals(RelayConfig.DEFAULTS, identity.relays(own))
        assertEquals(emptyList<String>(), identity.accountOnly(listOf("wss://dm.mine.example")))
    }

    @Test fun `anonymous feed requests don't include the account`() {
        startSession()
        val authors = FeedSubscriptionManager.feedAuthors(identity.pubkeyHex, listOf("friend"), emptyList())
        assertEquals(listOf(anon, "friend"), authors)
    }
}
