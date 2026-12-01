package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.BunkerConnection
import io.github.letdown2491.satori.nostr.BunkerLink
import io.github.letdown2491.satori.nostr.ClientMessage
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.Nip46
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.RelayMessage
import io.github.letdown2491.satori.nostr.hexToByteArray
import io.github.letdown2491.satori.nostr.toHex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Connections to a remote signer's relays. They're separate from [RelayPool], and only ever use
 * the connection's own key, so these relays never see the user's key.
 */
internal class BunkerRelays(
    connection: BunkerConnection,
    private val onEvent: (NostrEvent) -> Unit
) : BunkerLink {
    private val client = Keys.fromPrivkey(connection.clientKey.hexToByteArray())
    private val signerPubkey = connection.signerPubkey
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Guards [urls] and [open]. */
    private val lock = Any()
    private var urls = connection.relays
    private val open = HashMap<String, Connection>()

    override suspend fun send(event: NostrEvent): Boolean {
        val connections = synchronized(lock) { urls.map { url -> open.getOrPut(url) { Connection(url) } } }
        val results = Channel<Boolean>(connections.size)
        val jobs = connections.map { relay ->
            scope.launch {
                var accepted = false
                try {
                    accepted = relay.publish(event)
                } finally {
                    results.trySend(accepted)
                }
            }
        }
        try {
            repeat(connections.size) { if (results.receive()) return true }
        } catch (e: CancellationException) {
            // Such as an account switch. Don't send it late.
            jobs.forEach { it.cancel() }
            throw e
        }
        return false
    }

    override fun useRelays(relays: List<String>) = synchronized(lock) { urls = relays }

    override fun disconnect() = synchronized(lock) {
        open.values.forEach { it.close() }
        open.clear()
    }

    private inner class Connection(private val url: String) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val relay = Relay(
            RelayConfig(url),
            {
                // Tor can't reach private networks
                if (Nip46.isPrivateHost(URI(url).host.orEmpty())) HttpClientFactory.getLoopbackClient()
                else HttpClientFactory.getRelayClient()
            },
            scope
        )

        /** True once the relay is listening for replies. They aren't stored, so this must come first. */
        private val listening = MutableStateFlow(false)
        private val signedIn = MutableStateFlow(false)
        private val results = ConcurrentHashMap<String, CompletableDeferred<RelayMessage.Ok>>()
        @Volatile private var connectedAt = 0L

        init {
            collect(relay.connectionState) { connected ->
                listening.value = false
                signedIn.value = false
                if (connected) {
                    connectedAt = System.nanoTime()
                    listen()
                }
            }
            collect(relay.messages, ::onMessage)
            collect(relay.authChallenges, ::signIn)
            relay.connect()
        }

        /** Starts before returning, so nothing is missed. */
        private fun <T> collect(flow: Flow<T>, action: suspend (T) -> Unit) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { action(it) } }
        }

        private fun listen() {
            val filter = Filter(
                kinds = listOf(Nip46.KIND),
                authors = listOf(signerPubkey),
                pTags = listOf(client.pubkey.toHex()),
                // Some relays keep these events for a short time. New ones aren't limited.
                limit = 10
            )
            relay.sendIfConnected(ClientMessage.req(SUB_ID, filter))
        }

        private fun onMessage(message: RelayMessage) {
            when (message) {
                is RelayMessage.EventMsg -> if (message.subscriptionId == SUB_ID) onEvent(message.event)
                is RelayMessage.Eose -> if (message.subscriptionId == SUB_ID) listening.value = true
                is RelayMessage.Ok -> results.remove(message.eventId)?.complete(message)
                is RelayMessage.Closed -> if (message.subscriptionId == SUB_ID) {
                    listening.value = false
                    // If the relay wants a sign-in first, signIn() listens again after that
                    if (!message.message.startsWith(AUTH_REQUIRED) || signedIn.value) {
                        scope.launch {
                            delay(LISTEN_AGAIN_MS)
                            listen()
                        }
                    }
                }
                else -> {}
            }
        }

        /** Signs in to the relay with the connection's key, never the user's. */
        private fun signIn(challenge: String) {
            val event = NostrEvent.create(
                privkey = client.privkey,
                pubkey = client.pubkey,
                kind = 22242,
                content = "",
                tags = listOf(listOf("relay", url), listOf("challenge", challenge))
            )
            scope.launch {
                if (sendAndWait(event, ClientMessage.auth(event))?.accepted == true) {
                    signedIn.value = true
                    listen()
                }
            }
        }

        private suspend fun sendAndWait(event: NostrEvent, message: String): RelayMessage.Ok? {
            val result = CompletableDeferred<RelayMessage.Ok>()
            results[event.id] = result
            try {
                if (!relay.sendIfConnected(message)) return null
                return withTimeoutOrNull(RESULT_MS) { result.await() }
            } finally {
                results.remove(event.id)
            }
        }

        suspend fun publish(event: NostrEvent): Boolean {
            for (lastTry in listOf(false, true)) {
                withTimeoutOrNull(CONNECT_MS) { listening.first { it } } ?: return false
                val sentAt = System.nanoTime()
                val result = sendAndWait(event, ClientMessage.event(event))
                when {
                    result == null && (lastTry || !relay.isConnected) -> return relay.isConnected
                    // After the phone sleeps, a dead connection can still look open
                    result == null && sentAt - connectedAt > STALE_NS -> reconnect()
                    // Some relays don't answer, so it was probably sent
                    result == null -> return true
                    result.accepted -> return true
                    !result.message.startsWith(AUTH_REQUIRED) -> return false
                    else -> withTimeoutOrNull(RESULT_MS) { signedIn.first { it } } ?: return false
                }
            }
            return false
        }

        private fun reconnect() {
            listening.value = false
            signedIn.value = false
            relay.forceDisconnect()
            relay.connect()
        }

        fun close() {
            scope.cancel()
            relay.autoReconnect = false
            // Stops a connection that was requested but hasn't started yet
            relay.cooldownUntil = Long.MAX_VALUE
            relay.disconnect()
        }
    }

    private companion object {
        const val SUB_ID = "bunker"
        const val AUTH_REQUIRED = "auth-required"
        /** Tor can take a while to connect. */
        const val CONNECT_MS = 30_000L
        const val RESULT_MS = 5_000L
        const val LISTEN_AGAIN_MS = 3_000L
        const val STALE_NS = 30_000_000_000L
    }
}
