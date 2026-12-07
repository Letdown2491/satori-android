package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Remembers what a screen showed before the first unpublished change, per account and kind.
 * Publishing applies the difference from this, and incoming events don't replace the draft.
 */
class ListDrafts(context: Context, pubkey: String?) {
    private val prefs = context.getSharedPreferences("list_drafts_${pubkey.orEmpty()}", Context.MODE_PRIVATE)

    fun shown(kind: Int): List<List<String>>? =
        prefs.getString(kind.toString(), null)?.let { Json.decodeFromString<List<List<String>>>(it) }

    fun hasDraft(kind: Int): Boolean = prefs.contains(kind.toString())

    /** Keeps the first value until the draft is published. */
    fun begin(kind: Int, shown: List<List<String>>) {
        if (!hasDraft(kind)) prefs.edit { putString(kind.toString(), Json.encodeToString(shown)) }
    }

    fun clear(kind: Int) = prefs.edit {
        remove(kind.toString())
        remove(publishedKey(kind))
    }

    /**
     * Remembers the newest published version that arrived while there was a draft, so it can be
     * shown if the draft is discarded. Relays may not send it again this session.
     */
    fun notePublished(kind: Int, event: io.github.letdown2491.satori.nostr.NostrEvent) {
        if (!hasDraft(kind)) return
        val current = published(kind)
        if (current != null && current.created_at >= event.created_at) return
        prefs.edit { putString(publishedKey(kind), Json.encodeToString(event)) }
    }

    fun published(kind: Int): io.github.letdown2491.satori.nostr.NostrEvent? =
        prefs.getString(publishedKey(kind), null)?.let {
            try { Json.decodeFromString<io.github.letdown2491.satori.nostr.NostrEvent>(it) } catch (_: Exception) { null }
        }

    private fun publishedKey(kind: Int) = "${kind}_published"
}
