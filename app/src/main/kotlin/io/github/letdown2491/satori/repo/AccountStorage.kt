package io.github.letdown2491.satori.repo

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences

/**
 * Storage for the repositories that belong to an account. During an anonymous session it only
 * exists in memory, so nothing from the session reaches the phone or the real account's data.
 *
 * Repositories keep the storage they opened, so reload them after calling [startTemporary] or
 * [stopTemporary].
 */
class AccountStorage(private val saved: Context) : ContextWrapper(saved) {
    private var temporary: MutableMap<String, SharedPreferences>? = null

    val isTemporary: Boolean
        @Synchronized get() = temporary != null

    @Synchronized
    fun startTemporary() {
        temporary = mutableMapOf()
    }

    @Synchronized
    fun stopTemporary() {
        temporary = null
    }

    @Synchronized
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        temporary?.getOrPut(name) { MemoryPreferences() } ?: saved.getSharedPreferences(name, mode)
}
