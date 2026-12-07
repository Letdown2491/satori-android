package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context

/** Addresses include the pubkey, so one file safely holds every account. */
class RevisionPreferences(context: Context) : RevisionStore {
    private val prefs = context.getSharedPreferences("replaceable_revisions", Context.MODE_PRIVATE)

    override fun newest(address: String): Long? =
        if (prefs.contains(address)) prefs.getLong(address, 0) else null

    @Synchronized
    override fun forget(address: String) = prefs.edit { remove(address) }

    @Synchronized
    override fun record(address: String, createdAt: Long) {
        if (createdAt > (newest(address) ?: Long.MIN_VALUE)) {
            prefs.edit { putLong(address, createdAt) }
        }
    }
}
