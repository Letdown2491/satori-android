package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent

/**
 * The direct replies found for each post, so the count under a post can leave out replies that
 * are muted, likely spam or deleted, and change when those settings do (#38).
 *
 * Each reply is kept with its event when there is one, so it can be checked again later. A post
 * keeps at most [perParent] replies with their events. Replies past that are still counted, but
 * without being checked. At most [maxParents] posts are kept, the least recently used going first.
 */
class ReplyLedger(private val maxParents: Int = 15000, private val perParent: Int = 200) {
    private class Replies {
        /** Reply ID to its event, or null when only the ID is known. */
        val checked = LinkedHashMap<String, NostrEvent?>()
        /** IDs counted without their event, past [perParent]. */
        val unchecked = HashSet<String>()
    }

    private val parents = object : LinkedHashMap<String, Replies>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Replies>?) = size > maxParents
    }
    /** Replies deleted by their authors, so a relay sending one again doesn't count it. */
    private val deleted = HashSet<String>()

    /** Adds a reply to [parentId]. Returns false if it was already counted or was deleted. */
    @Synchronized
    fun add(parentId: String, replyId: String, reply: NostrEvent?): Boolean {
        if (replyId in deleted) return false
        val replies = parents.getOrPut(parentId) { Replies() }
        if (replyId in replies.checked) {
            // Keep the event if it arrives after the ID.
            if (reply != null && replies.checked[replyId] == null) replies.checked[replyId] = reply
            return false
        }
        if (replyId in replies.unchecked) return false
        if (replies.checked.size < perParent) replies.checked[replyId] = reply
        else replies.unchecked += replyId
        return true
    }

    /** A reply was deleted: it stops counting, and won't count again. */
    @Synchronized
    fun remove(replyId: String): Boolean {
        deleted += replyId
        var changed = false
        for (replies in parents.values) {
            if (replies.checked.containsKey(replyId)) {
                replies.checked.remove(replyId)
                changed = true
            }
            if (replies.unchecked.remove(replyId)) changed = true
        }
        return changed
    }

    /**
     * How many replies [parentId] has that [visible] allows. Replies known only by ID, and those
     * past the limit, are counted as they can't be checked.
     */
    @Synchronized
    fun count(parentId: String, visible: (NostrEvent) -> Boolean): Int {
        val replies = parents[parentId] ?: return 0
        return replies.checked.values.count { it == null || visible(it) } + replies.unchecked.size
    }

    @Synchronized
    fun clear() {
        parents.clear()
        deleted.clear()
    }
}
