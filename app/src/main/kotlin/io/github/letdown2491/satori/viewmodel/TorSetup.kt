package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.relay.TorManager

/**
 * Whether to ask about Tor before signing in or creating an account (#34), and what that
 * screen shows. Kept free of Android so it can be tested.
 */
object TorSetup {
    /**
     * True when sign-in or setup has to wait for the Tor screen: either nobody has been asked
     * on this phone yet, or Tor is on but not ready, so nothing would connect.
     *
     * @param asked the question was answered before, on this phone.
     * @param hasAccounts someone is signed in already, such as when adding an account or after
     *   an update. They're never interrupted by the question.
     */
    fun needed(asked: Boolean, hasAccounts: Boolean, torEnabled: Boolean, state: TorManager.State): Boolean =
        (torEnabled && state !is TorManager.State.On) || (!asked && !hasAccounts)

    sealed interface Screen {
        /** Explain Tor and offer both choices. */
        data object Ask : Screen
        data class Starting(val percent: Int) : Screen
        /** Tor is ready: carry on to sign-in or setup. */
        data object Ready : Screen
        /** Tor didn't start. Offer to try again, or to continue without it. Never continue on our own. */
        data object Failed : Screen
    }

    fun screen(torEnabled: Boolean, state: TorManager.State): Screen = when {
        !torEnabled -> Screen.Ask
        state is TorManager.State.On -> Screen.Ready
        state is TorManager.State.Error -> Screen.Failed
        state is TorManager.State.Starting -> Screen.Starting(state.bootstrapPercent)
        // Turned on but the daemon hasn't reported yet, or it's still stopping from before.
        else -> Screen.Starting(0)
    }
}
