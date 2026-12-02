package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Nip57ReceiptTest {

    private val sender = Keys.generate()
    private val recipient = Keys.generate().pubkey.toHex()
    private val server = Keys.generate()
    private val postId = "b".repeat(64)
    private val now = System.currentTimeMillis() / 1000

    private fun signed(keys: Keys.Keypair, kind: Int, content: String, tags: List<List<String>>): NostrEvent {
        val id = NostrEvent.computeId(keys.pubkey.toHex(), now, kind, tags, content)
        val sig = Keys.sign(keys.privkey, id.hexToByteArray()).toHex()
        return NostrEvent(id, keys.pubkey.toHex(), now, kind, tags, content, sig)
    }

    private fun request(
        keys: Keys.Keypair = sender,
        tags: List<List<String>> = listOf(
            listOf("p", recipient), listOf("e", postId), listOf("amount", "21000"), listOf("relays", "wss://r")
        ),
        kind: Int = 9734
    ) = signed(keys, kind, "great post", tags)

    private fun receipt(
        description: String = request().toJson(),
        bolt11: String = Bolt11Test.invoice("lnbc210n", timestamp = now),
        tags: List<List<String>> = listOf(listOf("p", recipient), listOf("e", postId))
    ) = signed(server, 9735, "", tags + listOf(listOf("bolt11", bolt11), listOf("description", description)))

    @Test
    fun `accepts a consistent receipt`() {
        assertTrue(Nip57.isValidReceipt(receipt()))
    }

    @Test
    fun `accepts a request without an amount tag`() {
        val req = request(tags = listOf(listOf("p", recipient), listOf("e", postId)))
        assertTrue(Nip57.isValidReceipt(receipt(description = req.toJson())))
    }

    @Test
    fun `accepts an anonymous zap signed by a throwaway key`() {
        assertTrue(Nip57.isValidReceipt(receipt(description = request(keys = Keys.generate()).toJson())))
    }

    @Test
    fun `rejects a request claiming to be from someone else`() {
        val forged = request(keys = Keys.generate()).copy(pubkey = sender.pubkey.toHex())
        assertFalse(Nip57.isValidReceipt(receipt(description = forged.toJson())))
    }

    @Test
    fun `rejects a changed request message`() {
        val changed = request().copy(content = "changed")
        assertFalse(Nip57.isValidReceipt(receipt(description = changed.toJson())))
    }

    @Test
    fun `rejects a receipt for a different recipient`() {
        val other = Keys.generate().pubkey.toHex()
        assertFalse(Nip57.isValidReceipt(receipt(tags = listOf(listOf("p", other), listOf("e", postId)))))
    }

    @Test
    fun `rejects a receipt for a different post`() {
        val r = receipt(tags = listOf(listOf("p", recipient), listOf("e", "c".repeat(64))))
        assertFalse(Nip57.isValidReceipt(r))
    }

    @Test
    fun `rejects a receipt that adds a post the request didn't name`() {
        val req = request(tags = listOf(listOf("p", recipient)))
        assertFalse(Nip57.isValidReceipt(receipt(description = req.toJson())))
    }

    @Test
    fun `rejects an invoice amount that differs from the request`() {
        assertFalse(Nip57.isValidReceipt(receipt(bolt11 = Bolt11Test.invoice("lnbc10u", timestamp = now))))
    }

    @Test
    fun `rejects a damaged invoice or one with no amount`() {
        assertFalse(Nip57.isValidReceipt(receipt(bolt11 = "lnbc210n1damaged")))
        assertFalse(Nip57.isValidReceipt(receipt(bolt11 = Bolt11Test.invoice("lnbc", timestamp = now))))
    }

    @Test
    fun `rejects a missing or wrong kind request`() {
        assertFalse(Nip57.isValidReceipt(receipt(description = "not json")))
        assertFalse(Nip57.isValidReceipt(receipt(description = request(kind = 1).toJson())))
    }

    @Test
    fun `rejects a request with several recipients`() {
        val req = request(tags = listOf(listOf("p", recipient), listOf("p", "d".repeat(64)), listOf("e", postId)))
        assertFalse(Nip57.isValidReceipt(receipt(description = req.toJson())))
    }
}
