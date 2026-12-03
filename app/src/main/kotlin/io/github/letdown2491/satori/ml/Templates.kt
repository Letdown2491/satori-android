package io.github.letdown2491.satori.ml

/**
 * The template spam signal: the same message from [AUTHORS_TO_FLAG] or more accounts. It catches
 * bots that post from many fresh keys, which per-author checks can't see.
 *
 * Messages are compared by [key]: lookalikes folded, links cut to their host, and everything but
 * letters dropped, so changing a referral code or a few letters doesn't make a new message.
 *
 * Shared with satori-desktop (`crates/core/src/filter.rs`, D110). Keep the two in step.
 */
class Templates {
    private val authors = LinkedHashMap<Long, MutableSet<String>>()

    /**
     * Records that [author] sent the message with [key] and returns true if it is now flagged.
     * Recording the same author again changes nothing, so a note can be checked more than once.
     */
    @Synchronized
    fun record(key: Long, author: String): Boolean {
        val list = authors.getOrPut(key) {
            if (authors.size >= CAP) authors.remove(authors.keys.first())
            HashSet()
        }
        if (list.size < AUTHORS_KEPT) list.add(author)
        return list.size >= AUTHORS_TO_FLAG
    }

    @Synchronized
    fun clear() = authors.clear()

    companion object {
        /** Distinct accounts sending one message before it is flagged. */
        const val AUTHORS_TO_FLAG = 3
        /** Letters a message needs before it can be a template. Short greetings collide innocently. */
        const val MIN_LETTERS = 40
        /** Messages tracked. The oldest is forgotten first. */
        private const val CAP = 4000
        /** Accounts remembered per message. Only the count up to the flag matters. */
        private const val AUTHORS_KEPT = 8

        private val URL_PREFIX = Regex("^https?://")

        /** The message's template key, or null if it is too short to be one. */
        fun key(content: String): Long? {
            val parts = ArrayList<String>()
            var letters = 0
            for (token in Lookalike.fold(content).split(Regex("\\s+"))) {
                if (URL_PREFIX.containsMatchIn(token)) {
                    val host = token.replace(URL_PREFIX, "").split('/', '?', '#').first()
                    parts.add("<$host>")
                    continue
                }
                val word = token.filter { it in 'a'..'z' }
                if (word.isNotEmpty()) {
                    letters += word.length
                    parts.add(word)
                }
            }
            if (letters < MIN_LETTERS) return null
            return fnv1a64(parts.joinToString(" "))
        }

        private fun fnv1a64(s: String): Long {
            var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
            for (b in s.toByteArray(Charsets.UTF_8)) {
                h = h xor (b.toLong() and 0xff)
                h *= 0x100000001b3L
            }
            return h
        }
    }
}
