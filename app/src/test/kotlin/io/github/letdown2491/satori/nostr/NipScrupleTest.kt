package io.github.letdown2491.satori.nostr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NipScrupleTest {
    private val key = "ab".repeat(83)
    private val otherKey = "cd".repeat(83)
    private val mint = NipScruple.Mint("1".repeat(64), "https://mint.example")
    private val otherMint = NipScruple.Mint("2".repeat(64), "https://other.example")
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val post = "e".repeat(64)
    private val salt = "5".repeat(64)

    private fun event(kind: Int, tags: List<List<String>>, content: String = "") =
        NostrEvent.createUnsigned(alice, kind, content, tags, 100)

    private fun config(tags: List<List<String>>) = NipScruple.parseConfig(event(NipScruple.KIND_CONFIG, tags))

    @Test fun `reads how someone takes zaps`() {
        val config = config(
            listOf(
                listOf("pubkey", key.uppercase()), listOf("pubkey_prev", otherKey), listOf("pubkey_prev", key),
                listOf("mint", mint.id, mint.url + "/"), listOf("relay", "wss://relay.example/"), listOf("relay", "https://no")
            )
        )
        assertEquals(NipScruple.Config(key, listOf(otherKey), listOf(mint), listOf("wss://relay.example")), config)
    }

    @Test fun `progress shows on the post, the stream or the person`() {
        assertEquals("post", NipScruple.Target("alice", eventId = "post").progressKey)
        val stream = Nip53.aTagValue("host", "live")
        assertEquals(stream, NipScruple.Target("alice", aTag = stream).progressKey)
        assertEquals("alice", NipScruple.Target("alice").progressKey)
    }

    @Test fun `needs a valid key and a safe mint`() {
        assertNull(config(listOf(listOf("mint", mint.id, mint.url))))
        assertNull(config(listOf(listOf("pubkey", "abcd"), listOf("mint", mint.id, mint.url))))
        assertNull(config(listOf(listOf("pubkey", key))))
        assertNull(config(listOf(listOf("pubkey", key), listOf("mint", mint.id, "http://mint.example"))))
        assertNull(config(listOf(listOf("pubkey", key), listOf("mint", "short", mint.url))))
    }

    @Test fun `mint addresses must be private in transit`() {
        assertEquals("https://mint.example", NipScruple.mintUrl(" mint.example/ "))
        assertEquals("http://abc.onion:3338", NipScruple.mintUrl("http://abc.onion:3338/"))
        assertNull(NipScruple.mintUrl("http://mint.example"))
        assertNull(NipScruple.mintUrl("https://user:pass@mint.example"))
        assertNull(NipScruple.mintUrl("https://mint.example/?a=b"))
        assertNull(NipScruple.mintUrl("not a mint"))
        assertNull(NipScruple.mintUrl(""))
    }

    @Test fun `reads the older settings in a profile`() {
        val profile = """{"name":"a","scruple_pk":"$key","scruple_mints":[{"fed_id":"${mint.id}","url":"${mint.url}"},{"fed_id":5}]}"""
        assertEquals(NipScruple.Config(key, mints = listOf(mint)), NipScruple.parseProfile(Json.parseToJsonElement(profile).jsonObject))
        assertNull(NipScruple.parseProfile(Json.parseToJsonElement("""{"scruple_pk":null}""").jsonObject))
    }

    @Test fun `turning zaps on keeps another wallet's key as a previous one`() {
        val current = listOf(listOf("pubkey", otherKey), listOf("mint", otherMint.id, otherMint.url), listOf("relay", "wss://r"), listOf("x", "y"))
        assertEquals(
            listOf(
                listOf("pubkey", key), listOf("pubkey_prev", otherKey), listOf("mint", mint.id, mint.url),
                listOf("relay", "wss://r"), listOf("x", "y")
            ),
            NipScruple.turnOn(current, key, listOf(mint))
        )
    }

    @Test fun `turning zaps on twice changes nothing`() {
        val once = NipScruple.turnOn(emptyList(), key, listOf(mint))
        assertEquals(once, NipScruple.turnOn(once, key, listOf(mint)))
    }

    @Test fun `turning zaps off and on again keeps the old keys and relays`() {
        val on = NipScruple.turnOn(listOf(listOf("pubkey_prev", otherKey), listOf("relay", "wss://r")), key, listOf(mint))
        val off = NipScruple.turnOff(on)
        assertNull(config(off))
        assertEquals(listOf(listOf("pubkey_prev", key), listOf("pubkey_prev", otherKey), listOf("relay", "wss://r")), off)
        assertEquals(NipScruple.Config(key, listOf(otherKey), listOf(mint), listOf("wss://r")), config(NipScruple.turnOn(off, key, listOf(mint))))
    }

    @Test fun `a zap survives a round trip`() {
        val target = NipScruple.Target(bob, eventId = post, aTag = "30023:$bob:x", kind = 30023)
        val tags = NipScruple.buildZapTags("scashAabc", target, mint, 500, salt, "wss://hint")
        assertEquals(listOf("scash", "salt", "p", "u", "amount", "e", "a", "k"), tags.map { it[0] })
        assertEquals(listOf("e", post, "wss://hint"), tags[5])
        val zap = NipScruple.parseZap(event(NipScruple.KIND_ZAP, tags, "gm"))!!
        assertEquals("scashAabc", zap.token)
        assertEquals(alice, zap.sender)
        assertEquals(bob, zap.recipient)
        assertEquals(mint.id, zap.mintId)
        assertEquals(post, zap.eventId)
        assertEquals("30023:$bob:x", zap.aTag)
        assertEquals("gm", zap.message)
        assertEquals(salt, zap.salt)
    }

    @Test fun `rejects zaps with missing or broken parts`() {
        val tags = NipScruple.buildZapTags("scashAabc", NipScruple.Target(bob), mint, 500, salt, null)
        fun zap(tags: List<List<String>>) = NipScruple.parseZap(event(NipScruple.KIND_ZAP, tags))
        listOf("scash", "p", "u").forEach { name -> assertNull(name, zap(tags.filter { it[0] != name })) }
        assertNull(zap(tags.map { if (it[0] == "salt") listOf("salt", "zz") else it }))
        assertNull(zap(tags.map { if (it[0] == "salt") listOf("salt", "z".repeat(64)) else it }))
        // A missing salt is allowed. Such a zap just can't prove who sent it.
        assertNull(zap(tags.filter { it[0] != "salt" })!!.salt)
        assertNull(NipScruple.parseZap(event(1, tags)))
    }

    @Test fun `the context names the sender, the recipient and what the zap is for`() {
        val hash = NipScruple.contextHash(alice, NipScruple.Target(bob, post))
        // Checked with the Scruple SDK, which other apps use to verify it.
        assertEquals("1182e913a92f2c77033b67dab564185c674076e66fc6de5e40d8eb5d5dd4d4ac", hash)
        val others = listOf(
            NipScruple.contextHash(bob, NipScruple.Target(bob, post)),
            NipScruple.contextHash(alice, NipScruple.Target(alice, post)),
            NipScruple.contextHash(alice, NipScruple.Target(bob)),
            NipScruple.contextHash(alice, NipScruple.Target(bob, aTag = post))
        )
        others.forEach { assertNotEquals(hash, it) }
    }

    @Test fun `only money locked to this wallet for good can be claimed`() {
        fun note(amount: Long, lock: String?, time: Long = 0) = NipScruple.Note(amount, lock, time)
        assertEquals(20L, NipScruple.claimable(listOf(note(20, key.uppercase())), key))
        // A copy of a zap with one more note would keep the real one from being claimed.
        assertNull(NipScruple.claimable(listOf(note(10, key), note(20, key)), key))
        assertNull(NipScruple.claimable(emptyList(), key))
        assertNull(NipScruple.claimable(listOf(note(10, null)), key))
        assertNull(NipScruple.claimable(listOf(note(10, otherKey)), key))
        assertNull(NipScruple.claimable(listOf(note(10, key, time = 5)), key))
    }
}
