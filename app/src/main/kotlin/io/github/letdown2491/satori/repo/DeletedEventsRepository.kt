package io.github.letdown2491.satori.repo

import android.content.Context
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.NostrEvent

/** Posts, drafts and sets deleted on this phone, saved for each account. */
class DeletedEventsRepository(
    private val prefsFor: (String) -> SharedPreferences,
    pubkeyHex: String? = null
) {
    constructor(context: Context, pubkeyHex: String? = null) :
        this({ name -> context.getSharedPreferences(name, Context.MODE_PRIVATE) }, pubkeyHex)

    private var prefs: SharedPreferences = prefsFor(prefsName(pubkeyHex))

    private var deletedIds = HashSet<String>()
    private var deletedAddresses = HashSet<String>()

    init {
        loadFromPrefs()
    }

    fun markDeleted(eventId: String) {
        if (deletedIds.add(eventId)) saveIdsToPrefs()
    }

    fun isDeleted(eventId: String): Boolean = deletedIds.contains(eventId)

    /** Mark an addressable event coordinate as deleted. Coord format: "kind:pubkey:dTag". */
    fun markDeletedAddress(coord: String) {
        if (deletedAddresses.add(coord)) saveAddressesToPrefs()
    }

    fun markDeletedAddress(kind: Int, pubkey: String, dTag: String) =
        markDeletedAddress(addressCoord(kind, pubkey, dTag))

    fun isAddressDeleted(coord: String): Boolean = deletedAddresses.contains(coord)

    fun isAddressDeleted(kind: Int, pubkey: String, dTag: String): Boolean =
        deletedAddresses.contains(addressCoord(kind, pubkey, dTag))

    /** Check whether an event should be treated as deleted. For addressable events (30000-39999),
     *  derive the coord from the event's own d-tag. */
    fun isEventDeleted(event: NostrEvent): Boolean {
        if (deletedIds.contains(event.id)) return true
        if (event.kind in 30000..39999) {
            val dTag = event.tags.firstOrNull { it.size >= 2 && it[0] == "d" }?.get(1) ?: ""
            return deletedAddresses.contains(addressCoord(event.kind, event.pubkey, dTag))
        }
        return false
    }

    /**
     * Forgets the list in memory. The saved list is only erased if [clearPersisted] is true,
     * when the account's data is meant to be deleted.
     */
    fun clear(clearPersisted: Boolean = false) {
        deletedIds = HashSet()
        deletedAddresses = HashSet()
        if (clearPersisted) prefs.edit().clear().apply()
    }

    /** Opens another account's list. The current account's saved list is kept. */
    fun reload(pubkeyHex: String?) {
        clear()
        prefs = prefsFor(prefsName(pubkeyHex))
        loadFromPrefs()
    }

    private fun saveIdsToPrefs() {
        prefs.edit()
            .putStringSet("deleted_event_ids", deletedIds.toSet())
            .apply()
    }

    private fun saveAddressesToPrefs() {
        prefs.edit()
            .putStringSet("deleted_event_addresses", deletedAddresses.toSet())
            .apply()
    }

    private fun loadFromPrefs() {
        prefs.getStringSet("deleted_event_ids", null)?.let { deletedIds = HashSet(it) }
        prefs.getStringSet("deleted_event_addresses", null)?.let { deletedAddresses = HashSet(it) }
    }

    companion object {
        fun addressCoord(kind: Int, pubkey: String, dTag: String): String = "$kind:$pubkey:$dTag"

        private fun prefsName(pubkeyHex: String?): String =
            if (pubkeyHex != null) "satori_deleted_events_$pubkeyHex" else "satori_deleted_events"
    }
}
