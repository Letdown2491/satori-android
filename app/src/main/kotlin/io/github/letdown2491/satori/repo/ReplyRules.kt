package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.ml.NSpamClassifier
import io.github.letdown2491.satori.nostr.NostrEvent

/**
 * Whether a reply is likely spam, in one place so that threads and the reply counts under posts
 * always leave out the same replies (#38).
 */
class ReplyRules(
    private val safetyPrefs: SafetyPreferences?,
    private val contactRepo: ContactRepository?,
    private val spamSignals: SpamSignals?,
    private val classifier: () -> NSpamClassifier?,
    private val authorCache: SpamAuthorCache?,
    /** How many of an author's posts are cached, which decides whether a score is stale. */
    private val authorNoteCount: (String) -> Int,
    private val currentUser: () -> String?
) {
    enum class Spam {
        NO,
        YES,
        /** The spam filter would check this author, but they haven't been scored yet. */
        UNSCORED
    }

    fun likelySpam(event: NostrEvent): Spam {
        if (spamSignals?.check(event) != null) return Spam.YES
        if (safetyPrefs?.spamFilterEnabled?.value != true || classifier() == null) return Spam.NO
        if (event.pubkey == currentUser() ||
            contactRepo?.isFollowing(event.pubkey) == true ||
            safetyPrefs.isSpamSafelisted(event.pubkey)
        ) return Spam.NO
        val score = authorCache?.get(event.pubkey, authorNoteCount(event.pubkey)) ?: return Spam.UNSCORED
        return if (score >= SPAM_SCORE) Spam.YES else Spam.NO
    }

    companion object {
        /** An author scoring at least this is likely a spammer. */
        const val SPAM_SCORE = 0.7f
    }
}
