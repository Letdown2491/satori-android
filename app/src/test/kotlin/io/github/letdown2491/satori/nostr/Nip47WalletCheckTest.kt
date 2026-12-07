package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Nip47WalletCheckTest {
    private val wallet = Keys.generate()
    private val client = Keys.generate()
    private val stranger = Keys.generate()
    private val conn = Nip47.NwcConnection(
        walletServicePubkey = wallet.pubkey,
        relayUrl = "wss://relay.example.com",
        clientSecret = client.privkey
    )

    private fun reply(from: Keys.Keypair = wallet, kind: Int = 23195) =
        NostrEvent.create(from.privkey, from.pubkey, kind, "ciphertext", listOf(listOf("e", "ab".repeat(32))))

    @Test fun `a signed reply from the wallet is accepted`() {
        assertTrue(Nip47.isReplyForUs(conn, reply()))
    }

    @Test fun `a reply signed by someone else is refused`() {
        assertFalse(Nip47.isReplyForUs(conn, reply(from = stranger)))
    }

    @Test fun `a reply claiming the wallet's key without its signature is refused`() {
        val forged = reply(from = stranger).copy(pubkey = wallet.pubkey.toHex())
        assertFalse(Nip47.isReplyForUs(conn, forged))
    }

    @Test fun `a changed reply is refused`() {
        assertFalse(Nip47.isReplyForUs(conn, reply().copy(content = "changed")))
    }

    @Test fun `other kinds aren't replies`() {
        assertFalse(Nip47.isReplyForUs(conn, reply(kind = 23194)))
    }

    @Test fun `the info event must come from the wallet`() {
        val info = NostrEvent.create(wallet.privkey, wallet.pubkey, 13194, "pay_invoice", listOf(listOf("encryption", "nip44_v2")))
        assertTrue(Nip47.isFromWallet(conn, info))
        val fake = NostrEvent.create(stranger.privkey, stranger.pubkey, 13194, "pay_invoice", listOf(listOf("encryption", "nip04")))
        assertFalse(Nip47.isFromWallet(conn, fake))
    }
}
