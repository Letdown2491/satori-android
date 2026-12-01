package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Nip22
import io.github.letdown2491.satori.nostr.Nip10
import android.content.Context
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.NostrEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class MuteRepository(private val context: Context, pubkeyHex: String? = null) {
    private var prefs: SharedPreferences =
        context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)

    private val _blockedPubkeys = MutableStateFlow<Set<String>>(emptySet())
    val blockedPubkeys: StateFlow<Set<String>> = _blockedPubkeys

    private val _mutedWords = MutableStateFlow<Set<String>>(emptySet())
    val mutedWords: StateFlow<Set<String>> = _mutedWords

    private val _mutedThreads = MutableStateFlow<Set<String>>(emptySet())
    val mutedThreads: StateFlow<Set<String>> = _mutedThreads

    private var blockedSet = HashSet<String>()
    private var wordSet = HashSet<String>()
    private var threadSet = HashSet<String>()
    private var lastUpdated: Long = 0

    init {
        loadFromPrefs()
    }

    /**
     * Replaces the saved list. [privateTags] must be the decrypted private entries of this
     * version. If they can't be decrypted, don't call this: the last complete version stays.
     */
    @Synchronized
    fun loadFromEvent(event: NostrEvent, privateTags: List<List<String>>) {
        if (!needsLoading(event)) return
        val entries = (event.tags + privateTags).filter { it.size >= 2 }
        blockedSet = entries.filter { it[0] == "p" }.mapTo(HashSet()) { it[1] }
        wordSet = entries.filter { it[0] == "word" }.mapTo(HashSet()) { it[1].lowercase() }
        _blockedPubkeys.value = blockedSet.toSet()
        _mutedWords.value = wordSet.toSet()
        lastUpdated = event.created_at
        saveToPrefs()
    }

    /** Applies public entries while the private ones can't be read. The list stays incomplete. */
    @Synchronized
    fun addPublicMutes(event: NostrEvent) {
        for (tag in event.tags.filter { it.size >= 2 }) {
            if (tag[0] == "p") blockedSet.add(tag[1])
            if (tag[0] == "word") wordSet.add(tag[1].lowercase())
        }
        _blockedPubkeys.value = blockedSet.toSet()
        _mutedWords.value = wordSet.toSet()
        saveToPrefs()
    }

    fun needsLoading(event: NostrEvent): Boolean =
        event.kind == Nip51.KIND_MUTE_LIST && event.created_at > lastUpdated

    fun isBlocked(pubkey: String): Boolean = blockedSet.contains(pubkey)

    /**
     * True if [event] matches any muted word or hashtag rule:
     *  - a muted word entered with a leading "#" matches the event's lowercase
     *    `t` tag values (the "#" stripped), or appears literally in the content;
     *  - any other muted word is matched as a case-insensitive substring of the
     *    content.
     *
     * Hashtags are usually carried in `t` tags rather than the raw text, so
     * checking the content alone misses tag-based hashtags like "#657".
     */
    fun isEventMuted(event: NostrEvent): Boolean {
        if (wordSet.isEmpty()) return false
        val lowerContent = event.content.lowercase()
        val hashtags: Set<String> =
            if (wordSet.any { it.startsWith("#") }) {
                event.tags.asSequence()
                    .filter { it.size >= 2 && it[0] == "t" }
                    .mapTo(HashSet()) { it[1].lowercase() }
            } else {
                emptySet()
            }
        for (word in wordSet) {
            if (word.startsWith("#")) {
                val tag = word.substring(1)
                if (tag.isNotEmpty() && tag in hashtags) return true
                if (lowerContent.contains(word)) return true
            } else if (lowerContent.contains(word)) {
                return true
            }
        }
        return false
    }

    fun muteThread(rootEventId: String) {
        threadSet.add(rootEventId)
        _mutedThreads.value = threadSet.toSet()
        saveToPrefs()
    }

    fun unmuteThread(rootEventId: String) {
        threadSet.remove(rootEventId)
        _mutedThreads.value = threadSet.toSet()
        saveToPrefs()
    }

    fun isThreadMuted(rootEventId: String): Boolean = threadSet.contains(rootEventId)

    /** Comments (NIP-22) name their thread in an uppercase E tag, so that's checked first. */
    fun isInMutedThread(event: NostrEvent): Boolean = isThreadMuted(
        Nip22.getRootScopeId(event) ?: Nip10.getRootId(event) ?: Nip10.getReplyTarget(event) ?: event.id
    )

    fun getBlockedPubkeys(): Set<String> = blockedSet.toSet()

    fun getMutedWords(): Set<String> = wordSet.toSet()

    fun clear(clearPersisted: Boolean) {
        _blockedPubkeys.value = emptySet()
        _mutedWords.value = emptySet()
        _mutedThreads.value = emptySet()
        blockedSet = HashSet()
        wordSet = HashSet()
        threadSet = HashSet()
        lastUpdated = 0
        if (clearPersisted) prefs.edit().clear().apply()
    }

    fun reload(pubkeyHex: String?) {
        clear(clearPersisted = false)
        prefs = context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)
        loadFromPrefs()
    }

    private fun saveToPrefs() {
        prefs.edit()
            .putStringSet("blocked_pubkeys", blockedSet.toSet())
            .putStringSet("muted_words", wordSet.toSet())
            .putStringSet("muted_threads", threadSet.toSet())
            .putLong(KEY_COMPLETE, lastUpdated)
            .apply()
    }

    private fun loadFromPrefs() {
        lastUpdated = prefs.getLong(KEY_COMPLETE, 0)
        val pubkeys = prefs.getStringSet("blocked_pubkeys", null)
        if (pubkeys != null) {
            blockedSet = HashSet(pubkeys)
            _blockedPubkeys.value = blockedSet.toSet()
        }
        val words = prefs.getStringSet("muted_words", null)
        if (words != null) {
            wordSet = HashSet(words)
            _mutedWords.value = wordSet.toSet()
        }
        val threads = prefs.getStringSet("muted_threads", null)
        if (threads != null) {
            threadSet = HashSet(threads)
            _mutedThreads.value = threadSet.toSet()
        }
    }

    companion object {
        // Not "mute_updated": older versions set that even when decryption had failed
        private const val KEY_COMPLETE = "mute_complete_updated"
        private fun prefsName(pubkeyHex: String?): String =
            if (pubkeyHex != null) "satori_mutes_$pubkeyHex" else "satori_mutes"
    }
}
