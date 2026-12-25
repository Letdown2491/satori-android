package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.FlatNotificationItem
import io.github.letdown2491.satori.nostr.NotificationGroup
import io.github.letdown2491.satori.nostr.NotificationType
import io.github.letdown2491.satori.nostr.ZapEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationListBuilderTest {
    private val now = 1_000_000L
    private val nobodyBlocked: (String) -> Boolean = { false }

    private fun reply(id: String, from: String, at: Long) =
        NotificationGroup.ReplyNotification("reply:$id", from, id, "post", latestTimestamp = at)

    private fun flat(id: String, from: String, at: Long) =
        FlatNotificationItem(id, NotificationType.REPLY, from, "post", at)

    @Test fun `groups and items are sorted newest first`() {
        val groups = listOf(reply("a", "alice", now - 30), reply("b", "bob", now - 10), reply("c", "carol", now - 20))
        val items = listOf(flat("a", "alice", now - 30), flat("b", "bob", now - 10))
        val built = NotificationListBuilder.build(groups, items, now, isBlocked = nobodyBlocked)
        assertEquals(listOf("reply:b", "reply:c", "reply:a"), built.groups.map { it.groupId })
        assertEquals(listOf("b", "a"), built.flat.map { it.id })
    }

    @Test fun `lists keep only the newest up to their limits`() {
        val groups = (1..250).map { reply("$it", "p$it", now - it) }
        val items = (1..600).map { flat("$it", "p$it", now - it) }
        val built = NotificationListBuilder.build(groups, items, now, isBlocked = nobodyBlocked)
        assertEquals(NotificationListBuilder.MAX_GROUPS, built.groups.size)
        assertEquals("reply:1", built.groups.first().groupId)
        assertEquals(NotificationListBuilder.MAX_FLAT_ITEMS, built.flat.size)
        assertEquals("500", built.flat.last().id)
    }

    @Test fun `muted people are left out everywhere, including the summary`() {
        val reactions = NotificationGroup.ReactionGroup(
            groupId = "react:post",
            referencedEventId = "post",
            reactions = mapOf("+" to listOf("alice", "mallory")),
            reactionTimestamps = mapOf("alice" to now - 5, "mallory" to now - 5),
            zapEntries = listOf(ZapEntry("mallory", 100, "", now - 5), ZapEntry("alice", 21, "", now - 5)),
            latestTimestamp = now - 5
        )
        val groups = listOf(reactions, reply("m", "mallory", now - 1))
        val items = listOf(flat("m", "mallory", now - 1), flat("a", "alice", now - 2))
        val built = NotificationListBuilder.build(groups, items, now) { it == "mallory" }

        val group = built.groups.single() as NotificationGroup.ReactionGroup
        assertEquals(listOf("alice"), group.reactions["+"])
        assertEquals(listOf("alice"), group.zapEntries.map { it.pubkey })
        assertEquals(listOf("a"), built.flat.map { it.id })
        assertEquals(1, built.summary.reactionCount)
        assertEquals(1, built.summary.zapCount)
        assertEquals(21L, built.summary.zapSats)
        assertEquals(0, built.summary.replyCount)
    }

    @Test fun `scruple zaps are counted for a day and kept apart from sats`() {
        fun zap(id: String, from: String, at: Long, grains: Long) =
            FlatNotificationItem(id, NotificationType.ZAP, from, "post", at, zapGrains = grains)
        val sats = NotificationGroup.ReactionGroup(
            groupId = "react:post", referencedEventId = "post", reactions = emptyMap(),
            zapEntries = listOf(ZapEntry("alice", 21, "", now - 5)), latestTimestamp = now - 5
        )
        val items = listOf(
            zap("a", "alice", now - 5, 10_000), zap("b", "bob", now - 50, 500),
            zap("old", "bob", now - NotificationListBuilder.SUMMARY_WINDOW_SECONDS - 1, 7), zap("m", "mallory", now - 5, 9)
        )
        val summary = NotificationListBuilder.build(listOf(sats), items, now) { it == "mallory" }.summary
        assertEquals(21L, summary.zapSats)
        assertEquals(10_500L, summary.zapGrains)
        assertEquals(3, summary.zapCount)
    }

    @Test fun `zaps to a profile are counted, and zaps to a post only once`() {
        val post = NotificationGroup.ReactionGroup(
            groupId = "react:post", referencedEventId = "post", reactions = emptyMap(),
            zapEntries = listOf(ZapEntry("alice", 21, "", now - 5)), latestTimestamp = now - 5
        )
        val items = listOf(
            FlatNotificationItem("a", NotificationType.ZAP, "alice", "post", now - 5, zapSats = 21),
            FlatNotificationItem("b", NotificationType.PROFILE_ZAP, "bob", "me", now - 5, zapSats = 1_000),
            FlatNotificationItem("c", NotificationType.PROFILE_ZAP, "carol", "me", now - 5, zapGrains = 500)
        )
        val summary = NotificationListBuilder.build(listOf(post), items, now, isBlocked = nobodyBlocked).summary
        assertEquals(1_021L, summary.zapSats)
        assertEquals(500L, summary.zapGrains)
        assertEquals(3, summary.zapCount)
    }

    @Test fun `people outside your network are kept apart, and out of the summary`() {
        val reactions = NotificationGroup.ReactionGroup(
            groupId = "reactions:post",
            referencedEventId = "post",
            reactions = mapOf(
                "+" to listOf("alice", "stranger"),
                NotificationGroup.REPOST_EMOJI to listOf("stranger"),
                NotificationGroup.ZAP_EMOJI to listOf("stranger")
            ),
            reactionTimestamps = mapOf("alice" to now - 5, "stranger" to now - 5),
            zapEntries = listOf(ZapEntry("stranger", 100, "", now - 5)),
            latestTimestamp = now - 5
        )
        fun item(id: String, type: NotificationType, from: String, emoji: String? = null, group: String? = null) =
            FlatNotificationItem(id, type, from, "post", now - 5, emoji = emoji, groupChatId = group)
        val groups = listOf(reactions, reply("s", "stranger", now - 1), reply("a", "alice", now - 2), reply("g", "stranger", now - 3))
        val items = listOf(
            item("reply:s", NotificationType.REPLY, "stranger"),
            item("reply:a", NotificationType.REPLY, "alice"),
            item("reply:g", NotificationType.REPLY, "stranger", group = "room"),
            item("r1", NotificationType.REACTION, "stranger", emoji = "+"),
            item("r2", NotificationType.REPOST, "stranger"),
            item("z", NotificationType.ZAP, "stranger")
        )
        val built = NotificationListBuilder.build(groups, items, now, isOutside = { it == "stranger" }, isBlocked = nobodyBlocked)

        assertEquals(setOf("reply:s", "r1", "r2"), built.outside.map { it.id }.toSet())
        assertEquals(setOf("reply:a", "reply:g", "z"), built.flat.map { it.id }.toSet())
        assertEquals(2, built.summary.replyCount)
        assertEquals(1, built.summary.reactionCount)
        assertEquals(0, built.summary.repostCount)
        assertEquals(1, built.summary.zapCount)
    }

    @Test fun `muted people outside your network aren't in the folded row either`() {
        val items = listOf(flat("m", "mallory", now - 1))
        val built = NotificationListBuilder.build(emptyList(), items, now, isOutside = { true }) { it == "mallory" }
        assertTrue(built.outside.isEmpty())
        assertTrue(built.flat.isEmpty())
    }

    @Test fun `reactions are split into recent and older groups`() {
        val group = NotificationGroup.ReactionGroup(
            groupId = "react:post",
            referencedEventId = "post",
            reactions = mapOf("+" to listOf("new", "old")),
            reactionTimestamps = mapOf("new" to now - 60, "old" to now - 3600),
            latestTimestamp = now - 60
        )
        val built = NotificationListBuilder.build(listOf(group), emptyList(), now, isBlocked = nobodyBlocked)
        assertEquals(listOf("react:post:recent", "react:post"), built.groups.map { it.groupId })
        assertEquals(listOf(now - 60, now - 3600), built.groups.map { it.latestTimestamp })
    }

    @Test fun `the summary only counts the last 24 hours`() {
        val groups = listOf(reply("new", "alice", now - 60), reply("old", "bob", now - 2 * 86400))
        val built = NotificationListBuilder.build(groups, emptyList(), now, isBlocked = nobodyBlocked)
        assertEquals(1, built.summary.replyCount)
        assertEquals(2, built.groups.size)
    }

    @Test fun `the first rebuild after a quiet spell runs right away`() {
        val throttle = RebuildThrottle(250)
        assertEquals(0, throttle.waitBefore(1_000))
        throttle.ran(1_000)
        assertEquals(0, throttle.waitBefore(1_300))
    }

    @Test fun `rebuilds during a burst are spaced out`() {
        val throttle = RebuildThrottle(250)
        throttle.ran(1_000)
        assertEquals(234, throttle.waitBefore(1_016))
        throttle.ran(1_250)
        val wait = throttle.waitBefore(1_266)
        assertTrue(wait in 1..250)
    }

    @Test fun `grains are totalled apart from sats`() {
        val zap = FlatNotificationItem("a", NotificationType.ZAP, "alice", "post", now, zapGrains = 10_000)
        val merged = zap.copy(mergedZaps = listOf(zap.copy(id = "b", zapGrains = 5_000)))
        assertEquals(15_000L, merged.totalZapGrains)
        assertEquals(0L, merged.totalZapSats)
    }
}
