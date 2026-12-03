package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.ml.Lookalike
import io.github.letdown2491.satori.ml.Templates
import io.github.letdown2491.satori.nostr.Nip22
import io.github.letdown2491.satori.nostr.NostrEvent

/**
 * The spam checks that need only one note: lookalike letters and the same message from many
 * accounts. They cover new keys the classifier can't score yet. Notes from you, people you follow
 * and people you've marked as not spam are never checked, and nothing is checked while the spam
 * filter is off.
 */
class SpamSignals(
    private val safetyPrefs: SafetyPreferences,
    private val contactRepo: ContactRepository,
    private val selfPubkey: () -> String?,
) {
    enum class Reason { LOOKALIKE, TEMPLATE }

    private val templates = Templates()

    /**
     * Checks a note or comment and returns why it is spam, or null. Each check also records the
     * note for the template signal, so call it on every note a surface receives. Checking the
     * same note again is safe.
     */
    fun check(event: NostrEvent): Reason? {
        if (event.kind != 1 && event.kind != Nip22.KIND_COMMENT) return null
        if (!safetyPrefs.spamFilterEnabled.value) return null
        val pubkey = event.pubkey
        if (pubkey == selfPubkey() || contactRepo.isFollowing(pubkey) || safetyPrefs.isSpamSafelisted(pubkey)) return null
        val key = Templates.key(event.content)
        val template = key != null && templates.record(key, pubkey)
        return when {
            Lookalike.isLookalike(event.content) -> Reason.LOOKALIKE
            template -> Reason.TEMPLATE
            else -> null
        }
    }

    fun clear() = templates.clear()
}
