package io.github.letdown2491.satori.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.letdown2491.satori.repo.InterfacePreferences

/**
 * True when the lightning-bolt drawable should be used in place of the Bitcoin
 * (₿) symbol anywhere a zap icon is rendered. Respects the user's explicit
 * preference.
 */
@Composable
fun useBoltIcon(): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) { InterfacePreferences(context) }
    return prefs.isZapBoltIcon()
}
