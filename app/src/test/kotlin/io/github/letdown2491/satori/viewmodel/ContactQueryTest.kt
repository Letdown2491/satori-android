package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.Nip19
import io.github.letdown2491.satori.nostr.toHex
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactQueryTest {
    private val pubkey = Keys.generate().pubkey
    private val hex = pubkey.toHex()

    @Test
    fun npubAndNprofileGiveTheKey() {
        val npub = Nip19.npubEncode(pubkey)
        assertEquals(ContactQuery.Key(hex), ContactQuery.parse(npub))
        assertEquals(ContactQuery.Key(hex), ContactQuery.parse("  nostr:$npub "))
        val nprofile = Nip19.nprofileEncode(hex, listOf("wss://relay.example"))
        assertEquals(ContactQuery.Key(hex, listOf("wss://relay.example")), ContactQuery.parse(nprofile))
    }

    @Test
    fun hexKeysAreAccepted() {
        assertEquals(ContactQuery.Key(hex), ContactQuery.parse(hex.uppercase()))
    }

    @Test
    fun aDamagedNpubIsReportedAsBad() {
        val npub = Nip19.npubEncode(pubkey)
        val damaged = npub.dropLast(1) + if (npub.last() == 'q') 'p' else 'q'
        assertEquals(ContactQuery.BadKey, ContactQuery.parse(damaged))
        assertEquals(ContactQuery.BadKey, ContactQuery.parse("npub1abc"))
    }

    @Test
    fun addressesAreLookedUp() {
        assertEquals(ContactQuery.Address("alice@example.com"), ContactQuery.parse("Alice@Example.com"))
        assertEquals(ContactQuery.Address("_@sub.example.org"), ContactQuery.parse("_@sub.example.org"))
    }

    @Test
    fun anythingElseIsText() {
        assertEquals(ContactQuery.Empty, ContactQuery.parse("   "))
        assertEquals(ContactQuery.Text("alice"), ContactQuery.parse(" alice "))
        assertEquals(ContactQuery.Text("alice@"), ContactQuery.parse("alice@"))
        assertEquals(ContactQuery.Text("a@localhost"), ContactQuery.parse("a@localhost"))
        assertEquals(ContactQuery.Text("a@b.com/x"), ContactQuery.parse("a@b.com/x"))
    }
}
