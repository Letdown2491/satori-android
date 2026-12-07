package io.github.letdown2491.satori.ui.component

import androidx.compose.runtime.compositionLocalOf

/**
 * Whether the account can sign, so it can post, react, follow or change anything it publishes.
 * False for an account signed in with only a public key. Anon Mode has its own key, so it can.
 */
val LocalCanSign = compositionLocalOf { true }
