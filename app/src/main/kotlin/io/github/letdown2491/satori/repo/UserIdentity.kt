package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.nostr.toHex
import io.github.letdown2491.satori.relay.RelayConfig

/** The current anonymous session, if there is one. It's only kept in memory. */
class AnonymousIdentity {
    class Session(val keypair: Keys.Keypair, val name: String) {
        val pubkeyHex: String = keypair.pubkey.toHex()
    }

    @Volatile var session: Session? = null
}

/**
 * Who the user is acting as: the anonymous key during an anonymous session, otherwise the
 * signed-in account. Use this for anything sent to relays or signed. To choose which saved
 * data to open, use the account in [AccountStore] instead.
 */
class UserIdentity(private val account: AccountStore, private val anonymous: AnonymousIdentity) {
    val isAnonymous: Boolean get() = anonymous.session != null
    val anonymousName: String? get() = anonymous.session?.name

    val pubkeyHex: String? get() {
        val session = anonymous.session
        return if (session != null) session.pubkeyHex else account.activePubkey
    }

    val keypair: Keys.Keypair? get() {
        anonymous.session?.let { return it.keypair }
        val privHex = account.activePrivkey ?: return null
        val pubHex = account.activePubkey ?: return null
        return Keys.Keypair(privHex.hexToByteArray(), pubHex.hexToByteArray())
    }

    val signingMode: SigningMode get() =
        if (isAnonymous) SigningMode.LOCAL else account.signingMode

    /**
     * True if [pubkeyHex] is the signed-in account and can change its saved settings. Always
     * false during an anonymous session, so neither key can change them.
     */
    fun ownsAccountSettings(pubkeyHex: String): Boolean =
        !isAnonymous && pubkeyHex == account.activePubkey

    /** An account's own relays could identify it, so an anonymous session never uses them. */
    fun relays(saved: List<RelayConfig>): List<RelayConfig> =
        if (isAnonymous) RelayConfig.DEFAULTS else saved

    /** For optional relays and media servers, which can also identify the account. */
    fun <T> accountOnly(saved: List<T>): List<T> = if (isAnonymous) emptyList() else saved
}
