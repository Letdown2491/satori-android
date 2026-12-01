package io.github.letdown2491.satori.ui.util

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * True when the lightning-bolt drawable should be used in place of the Bitcoin
 * (₿) symbol anywhere a zap icon is rendered. Respects the user's explicit
 * preference.
 */
@Composable
fun useBoltIcon(): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("satori_settings", Context.MODE_PRIVATE)
    }
    return prefs.getBoolean("zap_bolt_icon", false)
}
