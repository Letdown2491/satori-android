package io.github.letdown2491.satori.repo

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.letdown2491.satori.ml.Lookalike
import io.github.letdown2491.satori.ml.RepeatPosters
import io.github.letdown2491.satori.ml.Templates
import io.github.letdown2491.satori.nostr.Nip22
import io.github.letdown2491.satori.nostr.NostrEvent

/**
 * The spam checks, as desktop's are (#63): lookalike letters, the same message from many
 * accounts, and one account sending the same long message again and again. Notes from you, people
 * you follow and people you've marked as not spam are never checked, and nothing is checked while
 * the spam filter is off. Who was hidden for repeating is kept in [ledger] across restarts, so
 * their replies don't show until relays send enough repeats again.
 */
class SpamSignals(
    private val safetyPrefs: SafetyPreferences,
    private val contactRepo: ContactRepository,
    private val ledger: SharedPreferences? = null,
    private val selfPubkey: () -> String?,
) {
    enum class Reason { LOOKALIKE, TEMPLATE, REPEATS }

    private val templates = Templates()
    private val repeatPosters = RepeatPosters().apply {
        restore(ledger?.getStringSet(KEY_HIDDEN, null).orEmpty())
    }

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
        val wasHidden = repeatPosters.isHidden(pubkey)
        val repeats = repeatPosters.observe(event.id, pubkey, event.content, event.tags)
        if (repeats && !wasHidden) saveLedger()
        return when {
            Lookalike.isLookalike(event.content) -> Reason.LOOKALIKE
            template -> Reason.TEMPLATE
            repeats -> Reason.REPEATS
            else -> null
        }
    }

    private fun saveLedger() {
        val prefs = ledger ?: return
        prefs.edit { putStringSet(KEY_HIDDEN, repeatPosters.hidden()) }
    }

    fun clear() = templates.clear()

    private companion object {
        const val KEY_HIDDEN = "hidden"
    }
}
