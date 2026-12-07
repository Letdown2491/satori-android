package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Device-level Tor preference. Deliberately NOT per-account: the toggle must work
 * before login and survive logout/account switches.
 */
object TorPreferences {
    private const val PREFS_NAME = "satori_tor"
    private const val KEY_ENABLED = "tor_enabled"
    private const val KEY_ASKED = "tor_asked"

    private lateinit var prefs: SharedPreferences

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _enabled.value = prefs.getBoolean(KEY_ENABLED, false)
    }

    fun isEnabled(): Boolean = _enabled.value

    /** The Tor question during setup was answered on this phone (#34). */
    fun wasAsked(): Boolean = prefs.getBoolean(KEY_ASKED, false)

    fun markAsked() {
        prefs.edit { putBoolean(KEY_ASKED, true) }
    }

    fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        prefs.edit { putBoolean(KEY_ENABLED, enabled) }
    }
}
