package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Nip17
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.NostrSigner
import io.github.letdown2491.satori.relay.RelayPool
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Sends a gift-wrapped private reaction (kind 7 rumor inside kind 1059) to every
 * participant of a NIP-17 private reply thread.
 *
 * Mirrors [PrivateReplyPublisher] but fans out to multiple recipients (the reply
 * author + every p-tagged participant carried in the reply's rumor tags) so the
 * count updates wherever the reply is visible. A self-copy lands on our own DM
 * relays so we see our own reaction immediately on this device and on other
 * devices that share our keypair.
 */
object PrivateReactionPublisher {
    data class Result(val sentCount: Int, val rumorId: String?)

    suspend fun send(
        signer: NostrSigner,
        relayPool: RelayPool,
        dmRepo: DmRepository,
        relayListRepo: RelayListRepository,
        eventRepo: EventRepository,
        targetEvent: NostrEvent,
        emoji: String,
        emojiUrl: String? = null
    ): Result {
        val myPubkey = signer.pubkeyHex

        // Participants = reply author + every p-tag carried in the reply's rumor,
        // minus us. The reply author lands first so they always receive the wrap
        // even when relay quotas would otherwise cut off later recipients.
        val recipients = buildList {
            add(targetEvent.pubkey)
            for (tag in targetEvent.tags) {
                if (tag.size >= 2 && tag[0] == "p") add(tag[1])
            }
        }.distinct().filter { it != myPubkey }

        if (recipients.isEmpty()) return Result(0, null)

        // Pin the rumor timestamp so every wrap we build (per-recipient + self-copy)
        // and the optimistic synthetic event share the same deterministic rumor id.
        // That lets the relay-echoed self-copy dedup naturally via countedReactionIds.
        val rumorCreatedAt = System.currentTimeMillis() / 1000

        // Signed one by one, then sent all at once, so one person's unreachable relays don't hold up
        // the rest.
        val wraps = recipients.associateWith { recipient ->
            Nip17.createGiftWrappedReactionRemote(
                signer = signer,
                recipientPubkeyHex = recipient,
                targetRumorId = targetEvent.id,
                targetAuthor = targetEvent.pubkey,
                targetKind = 1,
                emoji = emoji,
                emojiUrl = emojiUrl,
                createdAt = rumorCreatedAt
            )
        }
        val sentCount = coroutineScope {
            wraps.map { (recipient, wrap) -> async { deliver(recipient, wrap, relayPool, dmRepo, relayListRepo) } }
                .awaitAll().sum()
        }
        if (sentCount == 0) return Result(0, null)

        // Self-copy: also gift-wrap to ourselves so other devices on the same key
        // see the reaction via their own kind-1059 subscription.
        val selfWrap = Nip17.createGiftWrappedReactionRemote(
            signer = signer,
            recipientPubkeyHex = myPubkey,
            targetRumorId = targetEvent.id,
            targetAuthor = targetEvent.pubkey,
            targetKind = 1,
            emoji = emoji,
            emojiUrl = emojiUrl,
            createdAt = rumorCreatedAt
        )
        // Stop if the account changed while waiting. Switching waits for this work to stop, so
        // the account can't change between this check and the next pause.
        currentCoroutineContext().ensureActive()
        val selfMsg = ClientMessage.event(selfWrap)
        if (relayPool.hasDmRelays()) relayPool.sendToDmRelays(selfMsg)
        else relayPool.sendToWriteRelays(selfMsg)

        // Optimistic local insert. The synthesized kind-7 event id matches the
        // rumor id the wrap helpers computed (same pubkey/createdAt/tags/content),
        // so when the self-copy echoes back through processGiftWrap the existing
        // countedReactionIds dedup makes the redundant call a no-op.
        val rumorTags = buildList<List<String>> {
            add(listOf("e", targetEvent.id))
            add(listOf("p", targetEvent.pubkey))
            add(listOf("k", "1"))
            if (emojiUrl != null) add(listOf("emoji", emoji.removeSurrounding(":"), emojiUrl))
        }
        val syntheticId = NostrEvent.computeId(myPubkey, rumorCreatedAt, 7, rumorTags, emoji)
        val synthetic = NostrEvent(
            id = syntheticId,
            pubkey = myPubkey,
            created_at = rumorCreatedAt,
            kind = 7,
            tags = rumorTags,
            content = emoji,
            sig = ""
        )
        currentCoroutineContext().ensureActive()
        eventRepo.markPrivate(syntheticId)
        eventRepo.addEvent(synthetic)

        return Result(sentCount, syntheticId)
    }

    /** Sends [wrap] to [recipient] and returns how many of their relays took it. */
    private suspend fun deliver(
        recipient: String,
        wrap: NostrEvent,
        relayPool: RelayPool,
        dmRepo: DmRepository,
        relayListRepo: RelayListRepository
    ): Int {
        // Recipient resolution mirrors PrivateReplyPublisher: kind-10050 DM relays
        // first, NIP-65 read relays as fallback, fetch fresh from indexers as a
        // last resort. Public write relays are never used — the recipient won't
        // poll there for kind-1059 wraps and the rumor would be silently lost.
        val relays = DmRelayLookup.fetch(recipient, relayPool, dmRepo).ifEmpty {
            relayListRepo.getReadRelays(recipient).orEmpty().ifEmpty {
                PeerRelayListLookup.fetch(recipient, relayPool, relayListRepo)
                relayListRepo.getReadRelays(recipient).orEmpty()
            }
        }
        if (relays.isEmpty()) return 0
        currentCoroutineContext().ensureActive()
        return relayPool.deliver(relays, wrap).size
    }
}
