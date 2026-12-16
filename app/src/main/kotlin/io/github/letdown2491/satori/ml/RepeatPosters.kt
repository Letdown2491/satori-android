package io.github.letdown2491.satori.ml

/**
 * The repeat-poster spam signal: an account that sends the same long message [DUPLICATES_TO_HIDE]
 * times is hidden. Messages are compared with their tags, so the same reply to different posts
 * isn't counted as a repeat. A key already seen from anyone counts as a repeat for whoever sends
 * it again.
 *
 * Shared with satori-desktop (`crates/core/src/dedup.rs`, after Amethyst's AntiSpamFilter). Keep
 * the two in step.
 */
class RepeatPosters {
    /** Recent message keys, oldest first. */
    private val recent = LinkedHashSet<Long>()
    /** Notes already counted, so checking a note again changes nothing. */
    private val counted = LinkedHashSet<String>()
    /** Repeats per account, oldest-recorded first. */
    private val repeats = LinkedHashMap<String, Int>()

    /**
     * Counts a note and returns true if its author is now hidden. The caller leaves out you,
     * your follows and people marked as not spam.
     */
    @Synchronized
    fun observe(id: String, author: String, content: String, tags: List<List<String>>): Boolean {
        if (content.codePointCount(0, content.length) < MIN_CONTENT_LENGTH) return isHiddenLocked(author)
        if (!counted.add(id)) return isHiddenLocked(author)
        trim(counted, NOTES_KEPT)
        val key = key(content, tags)
        if (!recent.add(key)) {
            if (author !in repeats && repeats.size >= POSTERS_KEPT) {
                repeats.remove(repeats.keys.first())
            }
            repeats[author] = (repeats[author] ?: 0) + 1
        }
        trim(recent, KEYS_KEPT)
        return isHiddenLocked(author)
    }

    @Synchronized
    fun isHidden(author: String): Boolean = isHiddenLocked(author)

    /** The accounts hidden now, to keep across restarts. */
    @Synchronized
    fun hidden(): Set<String> = repeats.filterValues { it >= DUPLICATES_TO_HIDE }.keys.toSet()

    /** Hides [authors] again after a restart. */
    @Synchronized
    fun restore(authors: Collection<String>) {
        for (author in authors) {
            if (author !in repeats && repeats.size >= POSTERS_KEPT) break
            repeats[author] = maxOf(repeats[author] ?: 0, DUPLICATES_TO_HIDE)
        }
    }

    private fun isHiddenLocked(author: String) = (repeats[author] ?: 0) >= DUPLICATES_TO_HIDE

    private fun <T> trim(set: LinkedHashSet<T>, cap: Int) {
        while (set.size > cap) set.remove(set.first())
    }

    companion object {
        /** Repeats before an account is hidden (Amethyst's Spammer.shouldHide). */
        const val DUPLICATES_TO_HIDE = 5
        /** Shorter messages never count, so "GM" every morning is fine (Amethyst's floor). */
        const val MIN_CONTENT_LENGTH = 60
        /** Message keys remembered (Amethyst's 2000). */
        private const val KEYS_KEPT = 2000
        /** Accounts tracked (Amethyst's 1000). */
        private const val POSTERS_KEPT = 1000
        /** Note ids remembered, so a note checked twice counts once. */
        private const val NOTES_KEPT = 4000

        /** The message with its tags, so identical replies to different posts differ. */
        fun key(content: String, tags: List<List<String>>): Long {
            var h = -0x340d631b7bdddcdbL // FNV-1a 64 offset basis
            fun add(s: String) {
                for (b in s.toByteArray(Charsets.UTF_8)) {
                    h = h xor (b.toLong() and 0xff)
                    h *= 0x100000001b3L
                }
                // A separator, so ["ab"] and ["a", "b"] differ.
                h = h xor 0xff
                h *= 0x100000001b3L
            }
            add(content)
            for (tag in tags) {
                for (part in tag) add(part)
                add("\u0000")
            }
            return h
        }
    }
}
