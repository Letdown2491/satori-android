package io.github.letdown2491.satori.repo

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
        if (!hasDraft(kind)) prefs.edit().putString(kind.toString(), Json.encodeToString(shown)).apply()
    }

    fun clear(kind: Int) = prefs.edit().remove(kind.toString()).apply()
}
