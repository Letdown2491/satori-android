package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Nip02
import io.github.letdown2491.satori.nostr.NostrEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

class ContactRepository(private val context: Context, pubkeyHex: String? = null) {
    private var prefs: SharedPreferences =
        context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _followList = MutableStateFlow<List<Nip02.FollowEntry>>(emptyList())
    val followList: StateFlow<List<Nip02.FollowEntry>> = _followList

    private var followSet = HashSet<String>()
    private var lastUpdated: Long = 0

    /** The follow list as last published. [followList] is this with [pending] applied. */
    private var confirmed: List<Nip02.FollowEntry> = emptyList()

    /** A follow or unfollow that is still being saved, and the save it belongs to. */
    private class Pending(val following: Boolean, val token: Long)
    private val pending = HashMap<String, Pending>()
    private var nextToken = 0L

    init {
        loadFromPrefs()
    }

    @Synchronized
    fun updateFromEvent(event: NostrEvent) {
        if (event.kind != 3) return
        if (event.created_at <= lastUpdated) return
        val entries = Nip02.parseFollowList(event)
        confirmed = entries
        lastUpdated = event.created_at
        publish()
        saveToPrefs(entries)
    }

    /**
     * Shows [pubkeys] as followed or unfollowed straight away, while the change is saved. Saving
     * takes a few seconds, because the newest list is loaded from relays first. Returns the token
     * to pass to [settle] once the save is done. Pending changes are never saved on the phone.
     */
    @Synchronized
    fun showPending(pubkeys: Set<String>, following: Boolean): Long {
        val token = ++nextToken
        for (pubkey in pubkeys) pending[pubkey] = Pending(following, token)
        publish()
        return token
    }

    /**
     * Drops the pending change made with [token], whether its save worked or not: the published
     * list is shown from then on. A later change to the same accounts stays pending.
     */
    @Synchronized
    fun settle(token: Long) {
        if (pending.values.removeIf { it.token == token }) publish()
    }

    private fun publish() {
        val entries = if (pending.isEmpty()) confirmed else {
            val unfollowed = pending.filterValues { !it.following }.keys
            val kept = confirmed.filter { it.pubkey !in unfollowed }
            val shown = kept.mapTo(HashSet()) { it.pubkey }
            kept + pending.filter { it.value.following && it.key !in shown }.keys.map { Nip02.FollowEntry(it) }
        }
        followSet = HashSet(entries.map { it.pubkey })
        _followList.value = entries
    }

    fun isFollowing(pubkey: String): Boolean = followSet.contains(pubkey)

    fun getFollowList(): List<Nip02.FollowEntry> = _followList.value

    @Synchronized
    fun clear(clearPersisted: Boolean) {
        _followList.value = emptyList()
        followSet = HashSet()
        confirmed = emptyList()
        pending.clear()
        lastUpdated = 0
        if (clearPersisted) prefs.edit { clear() }
    }

    fun reload(pubkeyHex: String?) {
        clear(clearPersisted = false)
        prefs = context.getSharedPreferences(prefsName(pubkeyHex), Context.MODE_PRIVATE)
        loadFromPrefs()
    }

    private fun saveToPrefs(entries: List<Nip02.FollowEntry>) {
        val serializable = entries.map { SerializableFollow(it.pubkey, it.relayHint, it.petname) }
        prefs.edit {
            putString("follows", json.encodeToString(serializable))
            putLong("follows_updated", lastUpdated)
        }
    }

    private fun loadFromPrefs() {
        lastUpdated = prefs.getLong("follows_updated", 0)
        val str = prefs.getString("follows", null) ?: return
        try {
            val serializable = json.decodeFromString<List<SerializableFollow>>(str)
            confirmed = serializable.map { Nip02.FollowEntry(it.pubkey, it.relayHint, it.petname) }
            publish()
        } catch (_: Exception) {}
    }

    @Serializable
    private data class SerializableFollow(
        val pubkey: String,
        val relayHint: String? = null,
        val petname: String? = null
    )

    companion object {
        private fun prefsName(pubkeyHex: String?): String =
            if (pubkeyHex != null) "satori_contacts_$pubkeyHex" else "satori_contacts"
    }
}
