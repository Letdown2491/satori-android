package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Nip65
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.repo.ReplaceableEventRelays

class PoolReplaceableEventRelays(private val pool: RelayPool) : ReplaceableEventRelays {
    override val indexers: List<String> = RelayConfig.DEFAULT_INDEXER_RELAYS

    override fun configuredWriteRelays(): List<String> = pool.getWriteRelayUrls()

    override fun writeRelaysIn(relayList: NostrEvent): List<String> =
        Nip65.parseRelayList(relayList).filter { it.write }.map { it.url }

    override suspend fun query(urls: Collection<String>, filter: Filter): Map<String, RelayReply> =
        pool.query(urls, filter)

    override suspend fun publish(event: NostrEvent, urls: Collection<String>): Boolean =
        pool.publishNow(event, urls)
}
