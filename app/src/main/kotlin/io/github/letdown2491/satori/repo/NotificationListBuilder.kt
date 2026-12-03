package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.FlatNotificationItem
import io.github.letdown2491.satori.nostr.NotificationGroup
import io.github.letdown2491.satori.nostr.NotificationSummary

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
        val summary: NotificationSummary
    )

    fun build(
        groups: Collection<NotificationGroup>,
        flat: List<FlatNotificationItem>,
        nowSeconds: Long,
        isBlocked: (String) -> Boolean
    ): Result {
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
        val sortedFlat = flat.filter { !isBlocked(it.actorPubkey) }
            .sortedByDescending { it.timestamp }
            .take(MAX_FLAT_ITEMS)

        return Result(sorted, sortedFlat, summary(groups, nowSeconds - SUMMARY_WINDOW_SECONDS, isBlocked))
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
