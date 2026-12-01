package io.github.letdown2491.satori.repo

import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import java.util.concurrent.CopyOnWriteArraySet

/** Preferences that are never written to the phone. */
class MemoryPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any>()
    private val listeners = CopyOnWriteArraySet<OnSharedPreferenceChangeListener>()

    private fun read(key: String): Any? = synchronized(values) { values[key] }

    override fun getAll(): MutableMap<String, *> = synchronized(values) { HashMap(values) }
    override fun getString(key: String, defValue: String?): String? = read(key) as String? ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        (read(key) as Set<*>?)?.mapTo(HashSet()) { it as String } ?: defValues
    override fun getInt(key: String, defValue: Int): Int = read(key) as Int? ?: defValue
    override fun getLong(key: String, defValue: Long): Long = read(key) as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = read(key) as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = read(key) as Boolean? ?: defValue
    override fun contains(key: String): Boolean = read(key) != null
    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        listeners += listener
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        listeners -= listener
    }

    private inner class Editor : SharedPreferences.Editor {
        /** A null value removes the key. */
        private val changes = mutableMapOf<String, Any?>()
        private var clear = false

        private fun put(key: String, value: Any?) = apply { changes[key] = value }

        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values?.toSet())
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = put(key, null)
        override fun clear() = apply { clear = true }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            synchronized(values) {
                if (clear) values.clear()
                for ((key, value) in changes) if (value == null) values.remove(key) else values[key] = value
            }
            for (key in changes.keys) for (l in listeners) l.onSharedPreferenceChanged(this@MemoryPreferences, key)
        }
    }
}
