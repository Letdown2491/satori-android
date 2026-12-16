package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent

/**
 * Whether a reply is likely spam, in one place so that threads and the reply counts under posts
 * always leave out the same replies (#38). The checks need only the reply itself: lookalike
 * letters and the same message from many accounts (`SpamSignals`), as desktop's do.
 */
class ReplyRules(private val spamSignals: SpamSignals?) {
    fun likelySpam(event: NostrEvent): Boolean = spamSignals?.check(event) != null
}
