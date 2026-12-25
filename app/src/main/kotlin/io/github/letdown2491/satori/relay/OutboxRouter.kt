package io.github.letdown2491.satori.relay

import android.util.Log
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Nip22
import io.github.letdown2491.satori.repo.FeedCoverage
import io.github.letdown2491.satori.repo.RelayListRepository

class OutboxRouter(
    private val relayPool: RelayPool,
    private val relayListRepo: RelayListRepository,
    private val relayHintStore: io.github.letdown2491.satori.repo.RelayHintStore? = null,
    private val relayScoreBoard: RelayScoreBoard? = null
) {
    companion object {
        /**
         * Maximum number of authors per filter in a single REQ.
         * Big relays (damus.io, nos.social) reject requests where total filter items exceed
         * their limit. Keeping author lists ≤200 per REQ avoids "total filter items too large".
         */
        private const val MAX_AUTHORS_PER_FILTER = 200

        /**
         * Maximum number of e-tags per filter. Relays reject REQs when total filter items
         * exceed their limit. Chunking e-tags into multi-filter REQs avoids silent rejections.
         */
        const val MAX_ETAGS_PER_FILTER = 150

        /**
         * At most this many relays that aren't already open are opened for one batch of
         * engagement (#62). Asking every inbox relay of every author on screen opened
         * hundreds of temporary connections, more than the pool keeps, so it closed and
         * reopened them all day.
         */
        const val MAX_NEW_ENGAGEMENT_RELAYS = 10

        /**
         * Which inbox relays to ask for each author's engagement. Relays already open
         * cost nothing, so every one an author lists is used. For authors none of them
         * cover, up to [maxNew] more relays are opened, each time the one that covers the
         * most of those authors (ties go to the earlier relay in an author's list).
         * Returns the chosen relay to authors map, and the authors left uncovered.
         */
        fun pickEngagementRelays(
            readRelays: Map<String, List<String>>,
            isOpen: (String) -> Boolean,
            maxNew: Int = MAX_NEW_ENGAGEMENT_RELAYS
        ): Pair<Map<String, List<String>>, List<String>> {
            val chosen = linkedMapOf<String, MutableList<String>>()
            val uncovered = linkedSetOf<String>()
            for ((author, relays) in readRelays) {
                val open = relays.filter(isOpen)
                if (open.isEmpty()) uncovered.add(author)
                for (url in open) chosen.getOrPut(url) { mutableListOf() }.add(author)
            }
            var opened = 0
            while (uncovered.isNotEmpty() && opened < maxNew) {
                val counts = linkedMapOf<String, Int>()
                for (author in uncovered) {
                    for (url in readRelays[author].orEmpty()) {
                        if (url !in chosen) counts[url] = (counts[url] ?: 0) + 1
                    }
                }
                val best = counts.maxByOrNull { it.value }?.key ?: break
                val covered = uncovered.filter { best in readRelays[it].orEmpty() }
                chosen[best] = covered.toMutableList()
                uncovered.removeAll(covered.toSet())
                opened++
            }
            return chosen to uncovered.toList()
        }

        /** At most this many relays that aren't open yet are opened for one load of a feed. */
        const val MAX_NEW_FEED_RELAYS = 10

        /** A feed reads from at most this many temporary relays, so there's room left for everything else. */
        const val MAX_TEMPORARY_FEED_RELAYS = 15

        /**
         * Which of the relays in [routed] (relay to authors) a feed asks: the ones we keep, the
         * temporary ones already open, and up to [maxNew] more that [open] could connect to, those
         * with the most authors first. Returns them and the authors none of them has, who need
         * another way.
         */
        fun pickFeedRelays(
            routed: Map<String, Set<String>>,
            isOpen: (String) -> Boolean,
            isTemporary: (String) -> Boolean,
            open: (String) -> Boolean,
            maxNew: Int = MAX_NEW_FEED_RELAYS
        ): Pair<Map<String, Set<String>>, Set<String>> {
            val byAuthors = routed.entries.sortedByDescending { it.value.size }
            val (ready, closed) = byAuthors.partition { isOpen(it.key) }
            val (temporary, kept) = ready.partition { isTemporary(it.key) }
            val staying = temporary.take(MAX_TEMPORARY_FEED_RELAYS)
            val room = minOf(maxNew, MAX_TEMPORARY_FEED_RELAYS - staying.size)
            // One at a time, so only the ones that are used get opened.
            val new = closed.asSequence().filter { open(it.key) }.take(room).toList()
            val chosen = (kept + staying + new).associate { it.key to it.value }
            return chosen to (routed.values.flatten().toSet() - chosen.values.flatten().toSet())
        }
    }

    /**
     * Build a single REQ with multiple filters, each containing ≤[MAX_AUTHORS_PER_FILTER] authors.
     * Uses one subscription ID — no chunk subIds needed. Each template filter is expanded into
     * N copies (one per author chunk), all packed into a single REQ message.
     *
     * Example: 500 authors + 1 template → ["REQ","feed",{authors:[1..200]},{authors:[201..400]},{authors:[401..500]}]
     *
     * @param limitPerAuthor When true, each chunk's filter gets `limit = chunk.size`
     *                       (useful for kind-0 profile requests where you expect 1 event/author).
     */
    private fun sendChunkedToAll(
        subId: String,
        authors: List<String>,
        templateFilters: List<Filter>,
        limitPerAuthor: Boolean = false
    ) {
        val chunks = authors.chunked(MAX_AUTHORS_PER_FILTER)
        val allFilters = mutableListOf<Filter>()
        for (chunk in chunks) {
            for (f in templateFilters) {
                val withAuthors = f.copy(authors = chunk)
                allFilters.add(if (limitPerAuthor) withAuthors.copy(limit = chunk.size) else withAuthors)
            }
        }
        val msg = if (allFilters.size == 1) ClientMessage.req(subId, allFilters[0])
        else ClientMessage.req(subId, allFilters)
        relayPool.sendToAll(msg)
    }

    /**
     * Like [sendChunkedToAll] but sends only to top connected relays to avoid broadcast storms.
     * Used for profile metadata fetches where full-pool broadcast is wasteful.
     */
    private fun sendChunkedToTopRelays(
        subId: String,
        authors: List<String>,
        templateFilters: List<Filter>,
        limitPerAuthor: Boolean = false,
        maxRelays: Int = 10
    ) {
        val chunks = authors.chunked(MAX_AUTHORS_PER_FILTER)
        val allFilters = mutableListOf<Filter>()
        for (chunk in chunks) {
            for (f in templateFilters) {
                val withAuthors = f.copy(authors = chunk)
                allFilters.add(if (limitPerAuthor) withAuthors.copy(limit = chunk.size) else withAuthors)
            }
        }
        val msg = if (allFilters.size == 1) ClientMessage.req(subId, allFilters[0])
        else ClientMessage.req(subId, allFilters)
        relayPool.sendToTopRelays(msg, maxRelays)
    }

    /**
     * Subscribe to content from [authors] by routing to each author's write relays.
     * Accepts multiple template filters — each gets `.copy(authors=subset)` per relay group.
     *
     * Uses a unified per-relay author map: each relay gets exactly ONE REQ containing all
     * authors relevant to it (outbox-routed + fallback merged). This avoids sub ID collisions
     * where a second sendToAll would overwrite a targeted REQ on the same relay.
     *
     * Authors without known relay lists are merged into each persistent relay's author set
     * (not broadcast separately), so each relay only receives authors relevant to it.
     *
     * [indexerRelays] receive the FULL author list as a safety net — when an author's write
     * relay is down, the indexer catches their notes. Event dedup handles overlaps.
     *
     * [blockedUrls] filters write relays before placement so authors always land on reachable
     * relays within their MIN_REDUNDANCY budget.
     *
     * A chosen relay that isn't connected yet is connected first. It used to be skipped, along
     * with the posts only it has.
     *
     * [spansFor] gives the periods to ask a relay about for one author, instead of the filters' own.
     * [onAsked] is told whom each relay is asked about, and with what. At most [maxNew] relays
     * are connected to for this.
     *
     * Returns the set of relay URLs that received subscriptions.
     */
    fun subscribeByAuthors(
        subId: String,
        authors: List<String>,
        vararg templateFilters: Filter,
        indexerRelays: List<String> = emptyList(),
        blockedUrls: Set<String> = emptySet(),
        spansFor: ((relay: String, author: String) -> List<FeedCoverage.Span>)? = null,
        onAsked: (relay: String, authors: Collection<String>, filters: List<Filter>) -> Unit = { _, _, _ -> },
        maxNew: Int = MAX_NEW_FEED_RELAYS
    ): Set<String> {
        val targetedRelays = mutableSetOf<String>()
        val templateList = templateFilters.toList()

        // Build unified relay → authors map, preferring relays already in the pool.
        // Creating ephemeral connections per write-relay URL is too expensive — thousands
        // of unique URLs from kind 10002 lists across a large follow graph — so only a few
        // relays from the scoreboard are opened, see pickFeedRelays.
        val poolUrls = relayPool.getRelayUrls().toSet()
        Log.d("RLC", "[OutboxRouter] poolUrls=${poolUrls.size}, connectedCount=${relayPool.connectedCount.value}")
        val routed = mutableMapOf<String, MutableSet<String>>()
        val fallbackAuthors = mutableListOf<String>()
        val trulyUnknown = mutableListOf<String>()

        for (author in authors) {
            val writeRelays = relayListRepo.getWriteRelays(author)
            if (writeRelays != null) {
                val eligible = writeRelays.filter { it !in blockedUrls && it in poolUrls }
                if (eligible.isNotEmpty()) {
                    for (url in eligible) {
                        routed.getOrPut(url) { mutableSetOf() }.add(author)
                    }
                } else {
                    fallbackAuthors.add(author)
                }
            } else {
                fallbackAuthors.add(author)
            }
        }

        // Route fallback authors via scoreboard data (known author→relay mappings from
        // kind 10002) before dumping to pinned relays. This avoids sending 80+ author queries
        // to personal relays when the pool shrinks and write relays leave the pool.
        if (fallbackAuthors.isNotEmpty()) {
            val scoreboardRouted = relayScoreBoard?.getRelaysForAuthors(fallbackAuthors)

            if (scoreboardRouted != null && scoreboardRouted.isNotEmpty()) {
                for ((relayUrl, authors) in scoreboardRouted) {
                    if (relayUrl.isEmpty()) {
                        trulyUnknown.addAll(authors)
                    } else if (relayUrl !in blockedUrls) {
                        routed.getOrPut(relayUrl) { mutableSetOf() }.addAll(authors)
                    }
                }
            } else {
                trulyUnknown.addAll(fallbackAuthors)
            }
        }

        val (reachable, unreached) = pickFeedRelays(
            routed, relayPool::isOpen, relayPool::isTemporary, relayPool::open, maxNew
        )
        val relayToAuthors = reachable.mapValuesTo(mutableMapOf()) { it.value.toMutableSet() }
        trulyUnknown.addAll(unreached)

        // Truly unknown authors → high-coverage pinned relays only (not personal relays)
        if (trulyUnknown.isNotEmpty()) {
            val coverageCounts = relayScoreBoard?.getCoverageCounts() ?: emptyMap()
            val pinnedUrls = relayPool.getPinnedRelayUrls()
            val fallbackTargets = if (pinnedUrls.isNotEmpty()) {
                poolUrls.filter { it in pinnedUrls && (coverageCounts[it] ?: 0) >= 10 }
                    .ifEmpty { poolUrls.filter { it in pinnedUrls }.take(2) }
            } else {
                poolUrls.take(5)
            }
            for (url in fallbackTargets) {
                relayToAuthors.getOrPut(url) { mutableSetOf() }.addAll(trulyUnknown)
            }
        }

        // Indexer relay safety net: they get the FULL author list
        if (authors.isNotEmpty()) {
            for (url in indexerRelays) if (url !in blockedUrls) relayToAuthors[url] = authors.toMutableSet()
        }

        // Send one REQ per relay with its complete author set (chunked)
        for ((relayUrl, relayAuthors) in relayToAuthors) {
            val bySpan = relayAuthors.flatMap { author ->
                (spansFor?.invoke(relayUrl, author) ?: listOf(null)).map { it to author }
            }.groupBy({ it.first }, { it.second })
            val filters = bySpan.flatMap { (span, group) ->
                group.chunked(MAX_AUTHORS_PER_FILTER).flatMap { chunk ->
                    templateList.map {
                        if (span == null) it.copy(authors = chunk)
                        else it.copy(authors = chunk, since = span.since, until = span.until)
                    }
                }
            }
            onAsked(relayUrl, relayAuthors, filters)
            if (relayPool.sendToRelayOrEphemeral(relayUrl, ClientMessage.req(subId, filters))) {
                targetedRelays.add(relayUrl)
            }
        }

        val scoreboardRouted = fallbackAuthors.size - trulyUnknown.size
        Log.d("RLC", "[OutboxRouter] subscribeByAuthors($subId): ${authors.size} authors → " +
                "${relayToAuthors.size} pool relays targeted, ${fallbackAuthors.size} fallback authors " +
                "($scoreboardRouted scoreboard-routed, ${trulyUnknown.size} truly-unknown), " +
                "${indexerRelays.size} indexers")

        return targetedRelays
    }

    /**
     * Request profiles for [pubkeys] from their known write relays + general relays.
     * Large author lists are chunked to stay within relay filter limits.
     */
    fun requestProfiles(subId: String, pubkeys: List<String>) {
        // Group by write relay and send targeted requests
        val knownPubkeys = pubkeys.filter { relayListRepo.hasRelayList(it) }
        val unknownPubkeys = pubkeys.filter { !relayListRepo.hasRelayList(it) }

        val profileKinds = listOf(0, 30315)

        if (knownPubkeys.isNotEmpty()) {
            val relayToAuthors = groupAuthorsByWriteRelay(knownPubkeys)
            for ((relayUrl, relayAuthors) in relayToAuthors) {
                if (relayUrl.isEmpty()) {
                    sendChunkedToAll(subId, relayAuthors, listOf(
                        Filter(kinds = profileKinds)
                    ), limitPerAuthor = true)
                } else {
                    val f = Filter(kinds = profileKinds, authors = relayAuthors, limit = relayAuthors.size * 2)
                    relayPool.sendToRelayOrEphemeral(relayUrl, ClientMessage.req(subId, f))
                }
            }
        }

        // Fallback: send unknown pubkeys to top relays + profile indexers
        if (unknownPubkeys.isNotEmpty()) {
            sendChunkedToTopRelays(subId, unknownPubkeys, listOf(
                Filter(kinds = profileKinds)
            ), limitPerAuthor = true)
            // Also query profile-specialized relays via ephemeral connections
            val chunks = unknownPubkeys.chunked(MAX_AUTHORS_PER_FILTER)
            for (chunk in chunks) {
                val f = Filter(kinds = profileKinds, authors = chunk, limit = chunk.size * 2)
                val msg = ClientMessage.req(subId, f)
                for (url in RelayConfig.DEFAULT_INDEXER_RELAYS) {
                    relayPool.sendToRelayOrEphemeral(url, msg)
                }
            }
        }
    }


    /**
     * Subscribe to a specific user's content via their write relays.
     * Falls back to general relays when no write relays are known.
     */
    fun subscribeToUserWriteRelays(subId: String, pubkey: String, filter: Filter): Set<String> {
        val targetedRelays = mutableSetOf<String>()
        val writeRelays = relayListRepo.getWriteRelays(pubkey)

        if (writeRelays != null) {
            val msg = ClientMessage.req(subId, filter)
            for (url in writeRelays) {
                if (relayPool.sendToRelayOrEphemeral(url, msg)) {
                    targetedRelays.add(url)
                }
            }
        }

        // Fallback: if still no targeted relays found, send to all general relays
        if (targetedRelays.isEmpty()) {
            val msg = ClientMessage.req(subId, filter)
            relayPool.sendToAll(msg)
            targetedRelays.addAll(relayPool.getRelayUrls())
        }

        // Also query local relay for own notes
        if (pubkey == relayPool.localRelayUserPubkey) {
            val localUrl = relayPool.getLocalRelayUrl()
            if (localUrl != null) {
                relayPool.sendToLocalRelay(ClientMessage.req(subId, filter))
                targetedRelays.add(localUrl)
            }
        }

        return targetedRelays
    }

    /**
     * Subscribe to replies on a user's read relays (where commenters should publish).
     * Falls back to general relays when no read relays are known.
     */
    fun subscribeToUserReadRelays(subId: String, pubkey: String, filter: Filter): Set<String> {
        return subscribeToUserReadRelays(subId, pubkey, listOf(filter))
    }

    /**
     * Multi-filter variant (filters are ORed by relays in a single REQ).
     * Used for thread replies: one filter matches direct replies via lowercase
     * #e, another matches nested NIP-22 comment replies via uppercase #E root
     * scope. A single filter object would AND the two tag conditions and match
     * almost nothing, so they must be separate filters in one REQ.
     */
    fun subscribeToUserReadRelays(subId: String, pubkey: String, filters: List<Filter>): Set<String> {
        val targetedRelays = mutableSetOf<String>()
        val readRelays = relayListRepo.getReadRelays(pubkey)

        if (readRelays != null) {
            val msg = ClientMessage.req(subId, filters)
            for (url in readRelays) {
                if (relayPool.sendToRelayOrEphemeral(url, msg)) {
                    targetedRelays.add(url)
                }
            }
        }

        // Fallback: if no targeted relays found, send to all general relays
        if (targetedRelays.isEmpty()) {
            val msg = ClientMessage.req(subId, filters)
            relayPool.sendToAll(msg)
            targetedRelays.addAll(relayPool.getRelayUrls())
        }

        return targetedRelays
    }

    /**
     * Publish an event to own write relays AND the target user's read (inbox) relays.
     * Used for replies, reactions, and reposts so they reach the intended recipient.
     */
    fun publishToInbox(eventMsg: String, targetPubkey: String): Int =
        publishToInbox(eventMsg, listOf(targetPubkey))

    /**
     * Publish an event to own write relays AND the union of all target users' read (inbox)
     * relays. Inbox URLs are deduplicated across targets and against our own write relays,
     * so when multiple mentioned pubkeys share an inbox the note is only sent there once.
     */
    fun publishToInbox(eventMsg: String, targetPubkeys: Collection<String>): Int {
        var sentCount = relayPool.sendToWriteRelays(eventMsg)
        if (targetPubkeys.isEmpty()) return sentCount
        val ourWrite = relayPool.getWriteRelayUrls().toSet()
        val inboxUrls = mutableSetOf<String>()
        for (pk in targetPubkeys.toSet()) {
            val readRelays = relayListRepo.getReadRelays(pk) ?: continue
            inboxUrls.addAll(readRelays)
        }
        for (url in inboxUrls) {
            if (url in ourWrite) continue
            if (relayPool.sendToRelayOrEphemeral(url, eventMsg)) sentCount++
        }
        return sentCount
    }

    /**
     * Pick the best relay hint URL for an event authored by [pubkey].
     * Prefers a relay in both the target's inbox and our outbox,
     * then falls back to their inbox, then our outbox, then empty.
     */
    fun getRelayHint(pubkey: String): String {
        val theirInbox = relayListRepo.getReadRelays(pubkey)?.toSet() ?: emptySet()
        val ourOutbox = relayPool.getWriteRelayUrls().toSet()

        // Best: a relay in both sets
        val overlap = theirInbox.intersect(ourOutbox)
        if (overlap.isNotEmpty()) return overlap.first()

        // Next: their inbox
        if (theirInbox.isNotEmpty()) return theirInbox.first()

        // Hint tier: accumulated relay hints
        val hints = relayHintStore?.getHints(pubkey) ?: emptySet()
        if (hints.isNotEmpty()) return hints.first()

        // Fallback: our outbox
        if (ourOutbox.isNotEmpty()) return ourOutbox.first()

        return ""
    }

    /**
     * Request kind 10002 relay lists for pubkeys we don't have cached yet.
     * Returns the subscription ID if a request was sent, null otherwise.
     */
    fun requestMissingRelayLists(pubkeys: List<String>, subId: String = "relay-lists"): String? {
        val missing = relayListRepo.getMissingPubkeys(pubkeys)
        Log.d("OutboxRouter", "requestMissingRelayLists: ${pubkeys.size} total, ${pubkeys.size - missing.size} cached, ${missing.size} missing")
        if (missing.isEmpty()) return null

        sendChunkedToAll(subId, missing, listOf(Filter(kinds = listOf(10002))))
        return subId
    }

    /**
     * Bootstrap request: fetch both relay lists (kind 10002) and profiles (kind 0)
     * for all [pubkeys] in a single REQ. Profiles are fetched for all pubkeys regardless
     * of whether we already have their relay list — profile data may be missing or stale.
     *
     * Returns the subscription ID if a request was sent, null otherwise.
     */
    fun requestRelayListsAndProfiles(
        pubkeys: List<String>,
        profileRepo: io.github.letdown2491.satori.repo.ProfileRepository,
        subId: String = "relay-lists"
    ): String? {
        val missingRelayLists = relayListRepo.getMissingPubkeys(pubkeys)
        val missingProfiles = pubkeys.filter { !profileRepo.has(it) }

        // If relay lists are fully cached and recently synced, skip kind 10002 entirely —
        // only fetch missing profiles. This avoids downloading 30k+ relay-list events on
        // every startup just because profile data isn't persisted.
        if (missingRelayLists.isEmpty() && relayListRepo.isSyncFresh()) {
            Log.d("OutboxRouter", "requestRelayListsAndProfiles: relay lists fresh, " +
                    "skipping kind 10002 — fetching ${missingProfiles.size} missing profiles only")
            if (missingProfiles.isEmpty()) return null
            sendChunkedToAll(subId, missingProfiles, listOf(Filter(kinds = listOf(0))))
            return subId
        }

        val allMissing = (missingRelayLists + missingProfiles).distinct()
        Log.d("OutboxRouter", "requestRelayListsAndProfiles: ${pubkeys.size} total, " +
                "${missingRelayLists.size} missing relay lists, ${missingProfiles.size} missing profiles, " +
                "${allMissing.size} unique to fetch")
        if (allMissing.isEmpty()) return null

        sendChunkedToAll(subId, allMissing, listOf(Filter(kinds = listOf(0, 10002))))
        return subId
    }

    /**
     * Force-fetch kind 10002 relay lists for ALL [pubkeys], ignoring the local cache.
     * Used by the background refresh loop to pick up relay list changes since last sync.
     */
    fun requestAllRelayLists(pubkeys: List<String>, subId: String = "relay-lists"): String? {
        if (pubkeys.isEmpty()) return null
        Log.d("OutboxRouter", "requestAllRelayLists: force-refreshing ${pubkeys.size} relay lists")
        sendChunkedToAll(subId, pubkeys, listOf(Filter(kinds = listOf(10002))))
        return subId
    }

    /**
     * Subscribe for engagement data (reactions, zaps, replies) on events, routed to each
     * author's read (inbox) relays per NIP-65. Reactors publish to the author's inbox,
     * so we must query there instead of our own read relays.
     *
     * @param prefix Subscription ID prefix (e.g. "engage", "user-engage")
     * @param eventsByAuthor Map of authorPubkey -> list of eventIds authored by them
     * @param activeSubIds Mutable list to track created subscription IDs for later cleanup
     */
    /**
     * Returns the number of unique relays the subscription was sent to,
     * so callers can compute a meaningful EOSE count target.
     */
    fun subscribeEngagementByAuthors(
        prefix: String,
        eventsByAuthor: Map<String, List<String>>,
        activeSubIds: MutableList<String>,
        safetyNetRelays: List<String> = emptyList(),
        since: Long? = null
    ): Int {
        val targetedRelays = mutableSetOf<String>()

        // Group authors by their read (inbox) relays, opening only a few new ones (#62).
        val relayToEventIds = mutableMapOf<String, MutableList<String>>()
        val fallbackEventIds = mutableListOf<String>()
        val inboxes = mutableMapOf<String, List<String>>()

        for ((authorPubkey, eventIds) in eventsByAuthor) {
            val readRelays = relayListRepo.getReadRelays(authorPubkey)
            if (readRelays != null && readRelays.isNotEmpty()) {
                inboxes[authorPubkey] = readRelays
            } else {
                fallbackEventIds.addAll(eventIds)
            }
        }
        val (chosen, uncovered) = pickEngagementRelays(inboxes, relayPool::isOpen)
        for ((url, authors) in chosen) {
            for (author in authors) {
                relayToEventIds.getOrPut(url) { mutableListOf() }.addAll(eventsByAuthor[author].orEmpty())
            }
        }
        for (author in uncovered) fallbackEventIds.addAll(eventsByAuthor[author].orEmpty())

        // Single sub ID sent to each relevant inbox relay — each relay independently
        // tracks its own subscription, and closeOnAllRelays(prefix) cleans up all of them.
        activeSubIds.add(prefix)

        for ((relayUrl, eventIds) in relayToEventIds) {
            val uniqueIds = eventIds.distinct()
            val filters = uniqueIds.chunked(MAX_ETAGS_PER_FILTER).map { chunk ->
                Filter(kinds = listOf(1, Nip22.KIND_COMMENT, 5, 6, 7, 1018, 9735), eTags = chunk, limit = 500, since = since)
            }
            val msg = if (filters.size == 1) ClientMessage.req(prefix, filters[0])
            else ClientMessage.req(prefix, filters)
            if (relayPool.sendToRelayOrEphemeral(relayUrl, msg)) {
                targetedRelays.add(relayUrl)
            }
        }

        // Fallback: authors without known relay lists → send to our read relays
        if (fallbackEventIds.isNotEmpty()) {
            val uniqueIds = fallbackEventIds.distinct()
            val filters = uniqueIds.chunked(MAX_ETAGS_PER_FILTER).map { chunk ->
                Filter(kinds = listOf(1, Nip22.KIND_COMMENT, 5, 6, 7, 1018, 9735), eTags = chunk, limit = 500, since = since)
            }
            val msg = if (filters.size == 1) ClientMessage.req(prefix, filters[0])
            else ClientMessage.req(prefix, filters)
            relayPool.sendToReadRelays(msg)
        }

        // Safety net: send engagement queries for ALL event IDs to high-coverage relays.
        // Catches engagement from authors whose inbox relays we don't know.
        if (safetyNetRelays.isNotEmpty()) {
            val allEventIds = eventsByAuthor.values.flatten().distinct()
            if (allEventIds.isNotEmpty()) {
                val filters = allEventIds.chunked(MAX_ETAGS_PER_FILTER).map { chunk ->
                    Filter(kinds = listOf(1, Nip22.KIND_COMMENT, 5, 6, 7, 1018, 9735), eTags = chunk, limit = 500, since = since)
                }
                val msg = if (filters.size == 1) ClientMessage.req(prefix, filters[0])
                else ClientMessage.req(prefix, filters)
                for (url in safetyNetRelays) {
                    if (relayPool.sendToRelayOrEphemeral(url, msg)) {
                        targetedRelays.add(url)
                    }
                }
            }
        }

        return targetedRelays.size
    }

    private fun groupAuthorsByWriteRelay(authors: List<String>): Map<String, List<String>> {
        val result = mutableMapOf<String, MutableList<String>>()
        for (pubkey in authors) {
            val writeRelays = relayListRepo.getWriteRelays(pubkey)
            if (writeRelays != null) {
                var placed = false
                for (url in writeRelays) {
                    val list = result.getOrPut(url) { mutableListOf() }
                    if (list.size < MAX_AUTHORS_PER_FILTER) {
                        list.add(pubkey)
                        placed = true
                    }
                }
                if (!placed) {
                    // All write relays at capacity — fall back to broadcast
                    result.getOrPut("") { mutableListOf() }.add(pubkey)
                }
            } else {
                result.getOrPut("") { mutableListOf() }.add(pubkey)
            }
        }
        return result
    }
}
