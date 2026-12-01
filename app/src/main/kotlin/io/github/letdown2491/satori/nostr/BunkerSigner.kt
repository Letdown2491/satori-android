package io.github.letdown2491.satori.nostr

import io.github.letdown2491.satori.relay.BunkerRelays
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/** Sends requests to a remote signer and receives its replies. */
interface BunkerLink {
    /** Connects if needed and listens for replies before sending. Returns false if no relay took it. */
    suspend fun send(event: NostrEvent): Boolean

    /** Uses [relays] for new requests. Replies to earlier ones can still arrive. */
    fun useRelays(relays: List<String>)

    /** Closes every connection. The next request opens them again. */
    fun disconnect()
}

/** [sent] is false if the request never reached a relay, so asking again can't show it twice. */
class SignerUnavailableException(val sent: Boolean) :
    Exception(if (sent) "Your signer didn't reply" else "Couldn't reach your signer's relays")

/** The signer's own error text. NIP-46 doesn't define error codes. */
class BunkerErrorException(message: String) : Exception(message)

/** A page the signer wants the user to open. The app asks before opening it. */
object BunkerApproval {
    private val _url = MutableStateFlow<String?>(null)
    val url: StateFlow<String?> = _url

    /** Returns false for anything but a normal secure web page. */
    internal fun show(url: String): Boolean {
        val uri = try { URI(url) } catch (_: Exception) { return false }
        if (uri.scheme?.lowercase() != "https" || uri.host == null) return false
        _url.value = url
        return true
    }

    fun dismiss() {
        _url.value = null
    }

    internal fun dismiss(url: String) {
        _url.compareAndSet(url, null)
    }
}

/**
 * One connection to a remote signer (NIP-46). It connects when there's something to send and
 * disconnects when idle.
 */
class BunkerClient(
    private val connection: BunkerConnection,
    private val replyTimeoutMs: Long = 120_000,
    private val approvalTimeoutMs: Long = 300_000,
    createLink: (BunkerConnection, (NostrEvent) -> Unit) -> BunkerLink = ::BunkerRelays
) {
    private class Waiting {
        val reply = CompletableDeferred<Nip46.Reply>()
        @Volatile var approvalUrl: String? = null
    }

    private val client = Keys.fromPrivkey(connection.clientKey.hexToByteArray())
    private val conversationKey =
        Nip44.getConversationKey(client.privkey, connection.signerPubkey.hexToByteArray())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Requests waiting for a reply, by ID. Also the lock for closing idle connections. */
    private val waiting = HashMap<String, Waiting>()
    private val link = createLink(connection, ::onEvent)

    /** Returns the signer's result, or throws if it refuses, doesn't reply or can't be reached. */
    suspend fun request(
        method: String,
        params: List<String> = emptyList(),
        timeoutMs: Long = replyTimeoutMs
    ): String? {
        val id = ByteArray(16).also(random::nextBytes).toHex()
        val request = Waiting()
        synchronized(waiting) { waiting[id] = request }
        try {
            val event = NostrEvent.create(
                privkey = client.privkey,
                pubkey = client.pubkey,
                kind = Nip46.KIND,
                content = Nip44.encrypt(Nip46.request(id, method, params), conversationKey),
                tags = listOf(listOf("p", connection.signerPubkey))
            )
            if (!link.send(event)) throw SignerUnavailableException(sent = false)
            val reply = withTimeoutOrNull(timeoutMs) { request.reply.await() }
                // The user may still be approving it in their browser
                ?: request.approvalUrl?.let { withTimeoutOrNull(approvalTimeoutMs) { request.reply.await() } }
                ?: throw SignerUnavailableException(sent = true)
            reply.error?.let { throw BunkerErrorException(it) }
            return reply.result
        } finally {
            request.approvalUrl?.let(BunkerApproval::dismiss)
            synchronized(waiting) { waiting.remove(id) }
            disconnectWhenIdle()
        }
    }

    private fun onEvent(event: NostrEvent) {
        if (event.kind != Nip46.KIND || event.pubkey != connection.signerPubkey) return
        if (event.tags.none { it.size >= 2 && it[0] == "p" && it[1] == client.pubkey.toHex() }) return
        if (!event.verifySignature()) return
        val reply = try {
            Nip46.parseReply(Nip44.decrypt(event.content, conversationKey))
        } catch (_: Exception) {
            null
        } ?: return
        val request = synchronized(waiting) { waiting[reply.id] } ?: return
        val url = reply.approvalUrl
        if (url != null && BunkerApproval.show(url)) request.approvalUrl = url
        else request.reply.complete(reply)
    }

    /**
     * Asks which relays the signer wants to use, and uses them from now on. Returns them if they
     * changed. Signers that don't support this are ignored.
     */
    suspend fun switchRelays(): List<String>? {
        val relays = try {
            Nip46.parseRelays(request("switch_relays", timeoutMs = SWITCH_RELAYS_TIMEOUT_MS))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        link.useRelays(relays)
        return relays
    }

    fun launch(work: suspend () -> Unit) {
        scope.launch { work() }
    }

    fun disconnect() {
        link.disconnect()
        BunkerApproval.dismiss()
    }

    private fun disconnectWhenIdle() {
        scope.launch {
            delay(IDLE_MS)
            synchronized(waiting) { if (waiting.isEmpty()) link.disconnect() }
        }
    }

    class SignedIn(val userPubkey: String, val connection: BunkerConnection)

    companion object {
        private const val IDLE_MS = 60_000L
        private const val SWITCH_RELAYS_TIMEOUT_MS = 5_000L
        private const val LOGOUT_TIMEOUT_MS = 10_000L
        private val random = SecureRandom()

        /** Connects with a new key made only for this connection. */
        suspend fun signIn(
            uri: Nip46.BunkerUri,
            createClient: (BunkerConnection) -> BunkerClient = { BunkerClient(it) }
        ): SignedIn {
            val key = Keys.generate()
            var connection = BunkerConnection(uri.signerPubkey, uri.relays, key.privkey.toHex())
            val client = createClient(connection)
            var connected = false
            try {
                val result = client.request("connect", Nip46.connectParams(uri))
                if (result != "ack" && (uri.secret == null || result != uri.secret)) {
                    throw SignerMismatchException("Unexpected reply to connect")
                }
                connected = true
                client.switchRelays()?.let { connection = connection.copy(relays = it) }
                // This can be different from the signer's own key
                val userPubkey = client.request("get_public_key")?.trim()?.lowercase()
                if (userPubkey == null || !Nip46.isPubkey(userPubkey)) {
                    throw SignerMismatchException("Signer did not return a public key")
                }
                return SignedIn(userPubkey, connection)
            } catch (e: Exception) {
                if (connected) client.launch { client.logOut() } else client.disconnect()
                throw e
            }
        }

        /** Tells the signer this connection has ended, without waiting. Delete it first. */
        fun logOut(connection: BunkerConnection) {
            val client = BunkerClient(connection)
            client.launch { client.logOut() }
        }
    }

    /** Optional for the signer, so failures are ignored. */
    private suspend fun logOut() {
        try {
            request("logout", timeoutMs = LOGOUT_TIMEOUT_MS)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            link.disconnect()
        }
    }
}

/** Signs and encrypts with a remote signer. [onRelaysChanged] should save the signer's new relays. */
class BunkerSigner(
    override val pubkeyHex: String,
    private val client: BunkerClient,
    private val onRelaysChanged: (List<String>) -> Unit
) : NostrSigner {
    private val askedForRelays = AtomicBoolean(false)

    override suspend fun signEvent(
        kind: Int,
        content: String,
        tags: List<List<String>>,
        createdAt: Long
    ): NostrEvent {
        val unsigned = NostrEvent.createUnsigned(pubkeyHex, kind, content, tags, createdAt)
        val result = request("sign_event", listOf(Nip46.eventToSign(unsigned)))
        val signed = try {
            NostrEvent.fromJson(result)
        } catch (_: IllegalArgumentException) {
            throw SignerMismatchException("Signer did not return an event (kind=$kind)")
        }
        return checkSignedEvent(unsigned, signed)
    }

    override suspend fun nip44Encrypt(plaintext: String, peerPubkeyHex: String): String =
        checkEncrypted(request("nip44_encrypt", listOf(peerPubkeyHex, plaintext)))

    override suspend fun nip44Decrypt(ciphertext: String, peerPubkeyHex: String): String =
        // Don't ask the user about something that can't be decrypted
        request("nip44_decrypt", listOf(peerPubkeyHex, checkEncrypted(ciphertext)))

    private suspend fun request(method: String, params: List<String>): String {
        val result = try {
            client.request(method, params)
        } catch (e: BunkerErrorException) {
            // A failed decryption may only mean that one message is damaged. Treating it as
            // declined would stop the rest from being decrypted.
            if (method == "nip44_decrypt" && !DECLINED.containsMatchIn(e.message.orEmpty())) throw e
            throw SignerRejectedException("Signer refused $method")
        }
        if (askedForRelays.compareAndSet(false, true)) {
            client.launch { client.switchRelays()?.let(onRelaysChanged) }
        }
        return result ?: throw SignerMismatchException("Signer returned nothing for $method")
    }

    /** Closes the connection now instead of when it's idle. It opens again if needed. */
    fun disconnect() = client.disconnect()

    private companion object {
        val DECLINED = Regex(
            "reject|den(y|ied)|declin|refus|cancel|permission|unauthori[sz]ed|not (allowed|authori[sz]ed)",
            RegexOption.IGNORE_CASE
        )
    }
}
