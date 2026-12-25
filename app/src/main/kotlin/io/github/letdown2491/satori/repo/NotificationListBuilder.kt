package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.FlatNotificationItem
import io.github.letdown2491.satori.nostr.NotificationGroup
import io.github.letdown2491.satori.nostr.NotificationSummary
import io.github.letdown2491.satori.nostr.NotificationType

/**
 * Builds the notification lists shown on screen from a snapshot of the saved groups. It has no
 * state and takes no lock, so [NotificationRepository] can run it without blocking new
 * notifications.
 */
internal object NotificationListBuilder {
    const val MAX_GROUPS = 200
    const val MAX_FLAT_ITEMS = 500
    const val RECENT_WINDOW_SECONDS = 600L // 10 minutes
    const val SUMMARY_WINDOW_SECONDS = 86400L // 24 hours

    class Result(
        val groups: List<NotificationGroup>,
        val flat: List<FlatNotificationItem>,
        val summary: NotificationSummary,
        /** Items from outside your network, kept apart so the screen can fold them (#63). */
        val outside: List<FlatNotificationItem> = emptyList()
    )

    /**
     * Whether [item] waits behind the "outside your network" row, as desktop's notifications tier
     * does. Zaps are paid for, and a group chat is one you joined, so those always show.
     */
    fun startsFolded(item: FlatNotificationItem, isOutside: (String) -> Boolean): Boolean =
        item.type in FOLDABLE && item.groupChatId == null && isOutside(item.actorPubkey)

    private val FOLDABLE = setOf(
        NotificationType.REPLY, NotificationType.QUOTE, NotificationType.MENTION,
        NotificationType.REACTION, NotificationType.REPOST
    )

    fun build(
        allGroups: Collection<NotificationGroup>,
        flat: List<FlatNotificationItem>,
        nowSeconds: Long,
        isOutside: (String) -> Boolean = { false },
        isBlocked: (String) -> Boolean
    ): Result {
        val (outside, shown) = flat.filter { !isBlocked(it.actorPubkey) }
            .partition { startsFolded(it, isOutside) }
        val groups = withoutFolded(allGroups, outside)
        val recentCutoff = nowSeconds - RECENT_WINDOW_SECONDS
        val result = mutableListOf<NotificationGroup>()

        for (group in groups) {
            when (group) {
                is NotificationGroup.ReactionGroup -> {
                    val recentReactions = mutableMapOf<String, MutableList<String>>()
                    val olderReactions = mutableMapOf<String, MutableList<String>>()
                    val recentTimestamps = mutableMapOf<String, Long>()
                    val olderTimestamps = mutableMapOf<String, Long>()

                    for ((emoji, pubkeys) in group.reactions) {
                        for (pk in pubkeys) {
                            if (isBlocked(pk)) continue
                            val ts = group.reactionTimestamps[pk] ?: 0L
                            if (ts >= recentCutoff) {
                                recentReactions.getOrPut(emoji) { mutableListOf() }.add(pk)
                                recentTimestamps[pk] = ts
                            } else {
                                olderReactions.getOrPut(emoji) { mutableListOf() }.add(pk)
                                olderTimestamps[pk] = ts
                            }
                        }
                    }

                    val recentZaps = group.zapEntries.filter { it.createdAt >= recentCutoff && !isBlocked(it.pubkey) }
                    val olderZaps = group.zapEntries.filter { it.createdAt < recentCutoff && !isBlocked(it.pubkey) }

                    if (recentReactions.isNotEmpty() || recentZaps.isNotEmpty()) {
                        val ts = maxOf(
                            recentTimestamps.values.maxOrNull() ?: 0L,
                            recentZaps.maxOfOrNull { it.createdAt } ?: 0L
                        )
                        result.add(group.copy(
                            groupId = "${group.groupId}:recent",
                            reactions = recentReactions,
                            reactionTimestamps = recentTimestamps,
                            zapEntries = recentZaps,
                            latestTimestamp = ts
                        ))
                    }
                    if (olderReactions.isNotEmpty() || olderZaps.isNotEmpty()) {
                        val ts = maxOf(
                            olderTimestamps.values.maxOrNull() ?: 0L,
                            olderZaps.maxOfOrNull { it.createdAt } ?: 0L
                        )
                        result.add(group.copy(
                            reactions = olderReactions,
                            reactionTimestamps = olderTimestamps,
                            zapEntries = olderZaps,
                            latestTimestamp = ts
                        ))
                    }
                }
                is NotificationGroup.ReplyNotification -> if (!isBlocked(group.senderPubkey)) result.add(group)
                is NotificationGroup.QuoteNotification -> if (!isBlocked(group.senderPubkey)) result.add(group)
                is NotificationGroup.MentionNotification -> if (!isBlocked(group.senderPubkey)) result.add(group)
            }
        }

        val sorted = result.sortedByDescending { it.latestTimestamp }.take(MAX_GROUPS)
        val dayAgo = nowSeconds - SUMMARY_WINDOW_SECONDS
        val summary = summary(groups, dayAgo, isBlocked)
        // Zaps to a profile or a stream, and all Scruple zaps, are only rows. The others were counted from their groups.
        val rowZaps = shown.filter { it.timestamp >= dayAgo && (it.zapGrains > 0 || it.type == NotificationType.PROFILE_ZAP) }
        return Result(
            sorted, newest(shown),
            summary.copy(
                zapCount = summary.zapCount + rowZaps.size,
                zapSats = summary.zapSats + rowZaps.sumOf { it.zapSats },
                zapGrains = rowZaps.sumOf { it.zapGrains }
            ),
            newest(outside)
        )
    }

    private fun newest(items: List<FlatNotificationItem>) =
        items.sortedByDescending { it.timestamp }.take(MAX_FLAT_ITEMS)

    /** [groups] without what [folded] holds, so the 24-hour counts match the rows on screen. */
    private fun withoutFolded(
        groups: Collection<NotificationGroup>,
        folded: List<FlatNotificationItem>
    ): Collection<NotificationGroup> {
        if (folded.isEmpty()) return groups
        // A reply, quote or mention has the same id as its group.
        val ids = folded.mapTo(HashSet()) { it.id }
        val reactions = folded
            .filter { it.type == NotificationType.REACTION || it.type == NotificationType.REPOST }
            .mapTo(HashSet()) { Triple(it.referencedEventId, it.actorPubkey, it.emoji ?: NotificationGroup.REPOST_EMOJI) }
        return groups.mapNotNull { group ->
            if (group !is NotificationGroup.ReactionGroup) return@mapNotNull group.takeIf { it.groupId !in ids }
            group.copy(
                reactions = group.reactions.mapValues { (emoji, pubkeys) ->
                    pubkeys.filter { Triple(group.referencedEventId, it, emoji) !in reactions }
                }.filterValues { it.isNotEmpty() }
            )
        }
    }

    /** Counts for the last 24 hours, from the groups before they're split. */
    private fun summary(
        groups: Collection<NotificationGroup>,
        cutoff: Long,
        isBlocked: (String) -> Boolean
    ): NotificationSummary {
        var replyCount = 0
        var reactionCount = 0
        var zapCount = 0
        var zapSats = 0L
        var repostCount = 0
        var mentionCount = 0
        var quoteCount = 0

        for (group in groups) {
            when (group) {
                is NotificationGroup.ReactionGroup -> {
                    for ((emoji, pubkeys) in group.reactions) {
                        for (pk in pubkeys) {
                            if (isBlocked(pk)) continue
                            val ts = group.reactionTimestamps[pk] ?: 0L
                            if (ts >= cutoff) {
                                when (emoji) {
                                    NotificationGroup.REPOST_EMOJI -> repostCount++
                                    NotificationGroup.ZAP_EMOJI -> {} // counted from zapEntries below
                                    else -> reactionCount++
                                }
                            }
                        }
                    }
                    for (zap in group.zapEntries) {
                        if (isBlocked(zap.pubkey)) continue
                        if (zap.createdAt >= cutoff) {
                            zapCount++
                            zapSats += zap.sats
                        }
                    }
                }
                is NotificationGroup.ReplyNotification ->
                    if (!isBlocked(group.senderPubkey) && group.latestTimestamp >= cutoff) replyCount++
                is NotificationGroup.QuoteNotification ->
                    if (!isBlocked(group.senderPubkey) && group.latestTimestamp >= cutoff) quoteCount++
                is NotificationGroup.MentionNotification ->
                    if (!isBlocked(group.senderPubkey) && group.latestTimestamp >= cutoff) mentionCount++
            }
        }

        return NotificationSummary(
            replyCount = replyCount,
            reactionCount = reactionCount,
            zapCount = zapCount,
            zapSats = zapSats,
            repostCount = repostCount,
            mentionCount = mentionCount,
            quoteCount = quoteCount
        )
    }
}

/**
 * Decides when the next rebuild may run. The first one after a quiet spell runs right away,
 * so a single notification appears quickly. During a burst, rebuilds are at least
 * [minIntervalMs] apart, and the caller always runs one more after the last signal.
 */
internal class RebuildThrottle(private val minIntervalMs: Long) {
    private var lastRunMs: Long? = null

    /** How long to wait before running a rebuild at [nowMs]. */
    fun waitBefore(nowMs: Long): Long {
        val last = lastRunMs ?: return 0
        return (last + minIntervalMs - nowMs).coerceAtLeast(0)
    }

    fun ran(nowMs: Long) {
        lastRunMs = nowMs
    }
}
