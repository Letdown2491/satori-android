package io.github.letdown2491.satori.repo

import androidx.core.content.edit
import android.content.Context

class InterfacePreferences(context: Context) {
    enum class MediaLayoutStyle(val key: String) {
        GALLERY("gallery"),
        STACK("stack");

        companion object {
            fun fromKey(key: String?): MediaLayoutStyle =
                values().firstOrNull { it.key == key } ?: GALLERY
        }
    }

    /** How the notifications list renders each row. */
    enum class NotificationFeedStyle(val key: String) {
        /**
         * Every row renders its detail (referenced note, zap message, poll,
         * reply composer) inline without a tap — the default.
         */
        EXPANDED("expanded"),

        /** One-line rows; tapping opens a single row at a time (accordion). */
        COMPACT("compact");

        companion object {
            fun fromKey(key: String?): NotificationFeedStyle =
                values().firstOrNull { it.key == key } ?: EXPANDED
        }
    }

    private val prefs = context.getSharedPreferences("satori_settings", Context.MODE_PRIVATE)

    fun getAccentColor(): Int = prefs.getInt("accent_color", 0xFFFF9800.toInt())
    fun setAccentColor(colorInt: Int) = prefs.edit { putInt("accent_color", colorInt) }

    fun isLargeText(): Boolean = prefs.getBoolean("large_text", false)
    fun setLargeText(enabled: Boolean) = prefs.edit { putBoolean("large_text", enabled) }

    fun isNewNotesButtonHidden(): Boolean = prefs.getBoolean("new_notes_button_hidden", false)
    fun setNewNotesButtonHidden(hidden: Boolean) = prefs.edit { putBoolean("new_notes_button_hidden", hidden) }

    /**
     * Satori unless a theme was chosen. Accent colors only work with "custom", so
     * someone who saved one without choosing a theme stays on "custom".
     */
    fun getTheme(): String = prefs.getString("theme", null)
        ?: if (prefs.contains("accent_color")) "custom" else "satori"
    fun setTheme(theme: String) = prefs.edit { putString("theme", theme) }

    /** Also read attestations from, and publish vouches to, Attestr's relay (#81). Off by default. */
    fun isAttestrRelayEnabled(): Boolean = prefs.getBoolean("attestr_relay", false)
    fun setAttestrRelayEnabled(enabled: Boolean) = prefs.edit { putBoolean("attestr_relay", enabled) }

    fun isClientTagEnabled(): Boolean = prefs.getBoolean("client_tag_enabled", true)
    fun setClientTagEnabled(enabled: Boolean) = prefs.edit { putBoolean("client_tag_enabled", enabled) }

    fun isAutoLoadMedia(): Boolean = prefs.getBoolean("auto_load_media", true)
    fun setAutoLoadMedia(enabled: Boolean) = prefs.edit { putBoolean("auto_load_media", enabled) }

    fun isVideoAutoPlay(): Boolean = prefs.getBoolean("video_auto_play", true)
    fun setVideoAutoPlay(enabled: Boolean) = prefs.edit { putBoolean("video_auto_play", enabled) }

    fun getMediaLayoutStyle(): MediaLayoutStyle =
        MediaLayoutStyle.fromKey(prefs.getString("media_layout_style", null))
    fun setMediaLayoutStyle(style: MediaLayoutStyle) =
        prefs.edit { putString("media_layout_style", style.key) }

    /**
     * Display density of the notifications list. Defaults to
     * [NotificationFeedStyle.EXPANDED] so the feed reads end-to-end without
     * tapping every row; the user can flip back to the accordion from the
     * notifications top bar or from interface settings.
     */
    fun getNotificationFeedStyle(): NotificationFeedStyle =
        NotificationFeedStyle.fromKey(prefs.getString(KEY_NOTIFICATION_FEED_STYLE, null))
    fun setNotificationFeedStyle(style: NotificationFeedStyle) =
        prefs.edit { putString(KEY_NOTIFICATION_FEED_STYLE, style.key) }

    fun getLanguage(): String = prefs.getString("language", "system") ?: "system"
    fun setLanguage(language: String) = prefs.edit { putString("language", language) }

    fun isZapBoltIcon(): Boolean = prefs.getBoolean("zap_bolt_icon", true)
    fun setZapBoltIcon(enabled: Boolean) = prefs.edit { putBoolean("zap_bolt_icon", enabled) }

    fun isLiveStreamsHidden(): Boolean = prefs.getBoolean("live_streams_hidden", false)
    fun setLiveStreamsHidden(hidden: Boolean) = prefs.edit { putBoolean("live_streams_hidden", hidden) }

    fun isPostUndoTimerEnabled(): Boolean = prefs.getBoolean("post_undo_timer_enabled", true)
    fun setPostUndoTimerEnabled(enabled: Boolean) = prefs.edit { putBoolean("post_undo_timer_enabled", enabled) }

    fun getPostUndoTimerSeconds(): Int {
        val stored = prefs.getInt("post_undo_timer_seconds", 10)
        return if (stored in postUndoTimerOptions) stored else 10
    }
    fun setPostUndoTimerSeconds(seconds: Int) = prefs.edit { putInt("post_undo_timer_seconds", seconds) }

    fun isPostUndoTimerForReplies(): Boolean = prefs.getBoolean("post_undo_timer_for_replies", false)
    fun setPostUndoTimerForReplies(enabled: Boolean) = prefs.edit { putBoolean("post_undo_timer_for_replies", enabled) }

    // ── Instant (a.k.a. quick) zaps ─────────────────────────────────────────
    // Hold-to-zap on the post-card fires immediately at the configured
    // amount when enabled; tap still opens the composer.
    //
    // Keys are scoped per-account via activePubkey (companion object) so
    // switching accounts never inherits the previous account's values.
    // Call reload(pubkey) on every account switch to update the scope.

    private fun quickZapKey(base: String): String =
        activePubkey?.let { "${base}_$it" } ?: base

    fun isQuickZapEnabled(): Boolean = prefs.getBoolean(quickZapKey("quick_zap_enabled"), false)
    fun setQuickZapEnabled(enabled: Boolean) =
        prefs.edit { putBoolean(quickZapKey("quick_zap_enabled"), enabled) }

    fun getQuickZapAmountSats(): Long =
        prefs.getLong(quickZapKey("quick_zap_amount_sats"), 21L).coerceIn(1L, QUICK_ZAP_MAX_SATS)
    fun setQuickZapAmountSats(amount: Long) {
        // Hard clamp at 10K sats so an instant zap never bypasses the soft
        // confirmation dialog in the ZapSheet (which fires at >10K).
        val clamped = amount.coerceIn(1L, QUICK_ZAP_MAX_SATS)
        prefs.edit { putLong(quickZapKey("quick_zap_amount_sats"), clamped) }
    }

    fun getQuickZapMessage(): String = prefs.getString(quickZapKey("quick_zap_message"), "") ?: ""
    fun setQuickZapMessage(message: String) =
        prefs.edit { putString(quickZapKey("quick_zap_message"), message) }

    /**
     * Update the active account scope for instant-zap keys. Call on every
     * account switch AND at initial app launch. On the very first call with
     * a non-null pubkey (activePubkey was null), migrates any values that
     * were stored under the old unscoped keys so existing settings survive
     * the upgrade to per-account storage.
     */
    fun reload(pubkey: String?) {
        val wasNull = activePubkey == null
        activePubkey = pubkey
        if (wasNull && pubkey != null) migrateGlobalIfNeeded(pubkey)
    }

    private fun migrateGlobalIfNeeded(pubkey: String) {
        val migKey = "quick_zap_migrated_v1_$pubkey"
        if (prefs.getBoolean(migKey, false)) return
        prefs.edit {
            putBoolean(migKey, true)
            if (!prefs.contains("quick_zap_amount_sats_$pubkey") && prefs.contains("quick_zap_amount_sats"))
                putLong("quick_zap_amount_sats_$pubkey", prefs.getLong("quick_zap_amount_sats", 21L))
            if (!prefs.contains("quick_zap_enabled_$pubkey") && prefs.contains("quick_zap_enabled"))
                putBoolean("quick_zap_enabled_$pubkey", prefs.getBoolean("quick_zap_enabled", false))
            if (!prefs.contains("quick_zap_message_$pubkey") && prefs.contains("quick_zap_message"))
                prefs.getString("quick_zap_message", null)?.let { putString("quick_zap_message_$pubkey", it) }
        }
    }

    companion object {
        /** Shared across all InterfacePreferences instances — updated by reload(). */
        @Volatile var activePubkey: String? = null
        val postUndoTimerOptions = listOf(5, 10, 15, 20, 30)
        const val QUICK_ZAP_MAX_SATS = 10_000L

        /**
         * Pref key backing [NotificationFeedStyle]. Public so observers can
         * filter their `OnSharedPreferenceChangeListener` callbacks by it.
         */
        const val KEY_NOTIFICATION_FEED_STYLE = "notification_feed_style"
    }

    /** Reset all interface preferences to defaults (called on full logout). */
    fun reset() {
        prefs.edit {
            remove("accent_color")
            remove("theme")
            remove("large_text")
            remove("new_notes_button_hidden")
            remove("zap_bolt_icon")
            remove("dark_theme")
            remove("balance_hidden")
            remove("live_streams_hidden")
            remove("post_undo_timer_enabled")
            remove("post_undo_timer_seconds")
            remove("post_undo_timer_for_replies")
            remove("media_layout_style")
            remove(KEY_NOTIFICATION_FEED_STYLE)
        }
    }
}
