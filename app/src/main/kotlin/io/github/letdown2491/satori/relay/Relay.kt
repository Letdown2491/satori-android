package io.github.letdown2491.satori.relay

import android.util.Log
import io.github.letdown2491.satori.nostr.RelayMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class RelayFailure(val relayUrl: String, val httpCode: Int?, val message: String)

class Relay(
    config: RelayConfig,
    /** Resolved on every (re)connect so a Tor toggle's new client is picked up
     *  without recreating the Relay. */
    private val clientProvider: () -> OkHttpClient,
    private val scope: CoroutineScope? = null
) {
    /** Its address never changes, but the user can change what it's used for. */
    @Volatile var config: RelayConfig = config

    /**
     * Whether requests are kept while disconnected, to send on connecting. [RelayPool] turns this
     * off for the relays whose requests it repeats itself, so each is only sent once.
     */
    @Volatile var queuesRequests = true

    /** What to ask for on every new connection, when [queuesRequests] is off. Called while connecting, so keep it quick. */
    @Volatile var openRequests: () -> Collection<String> = { emptyList() }

    @Volatile private var webSocket: WebSocket? = null

    /** The connection being opened or in use. Guarded by [connectLock]. */
    private var attempt: Any? = null
    private val connectLock = Any()
    @Volatile var isConnected = false
        private set
    var autoReconnect = true
    /** Set to false when app is backgrounded to suppress reconnect attempts. */
    @Volatile var reconnectEnabled = true
    @Volatile var cooldownUntil: Long = 0L

    /** Connections in a row that failed or didn't last, for [retryDelayMs]. */
    @Volatile var failedInARow = 0
        private set
    @Volatile private var connectedAt = 0L

    /** Counts connections, to notice that one was replaced. */
    @Volatile var connectionId = 0
        private set

    /** Whether this relay should be connected. Off after [disconnect], so nothing under way can connect it again. */
    @Volatile private var wanted = false

    /** Let go for good, see [close]. */
    private var closed = false

    /** Before this, [connectWhenDue] waits: the relay keeps hanging up. */
    @Volatile private var retryAt = 0L

    companion object {
        private const val REQ_START = "[\"REQ\",\""
        private const val CLOSE_START = "[\"CLOSE\",\""

        private const val FIRST_RETRY_MS = 3_000L
        private const val LONGEST_RETRY_MS = 5 * 60_000L

        /** A connection that lasted this long worked, so the next retry is quick again. */
        private const val STEADY_MS = 30_000L

        /** How long to wait after the [failures]th failure in a row, counted from 0. */
        internal fun retryDelayMs(failures: Int): Long =
            (FIRST_RETRY_MS shl failures.coerceIn(0, 10)).coerceAtMost(LONGEST_RETRY_MS)

        /** Shared scheduler for non-blocking reconnect delays (avoids blocking OkHttp dispatcher threads). */
        private val reconnectScheduler = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "relay-reconnect").apply { isDaemon = true }
        }

        /** OkHttpClient.newWebSocket() can block on the shared TaskRunner lock for several
         *  seconds under contention — running it on the main thread causes ANRs. Dispatch
         *  connect() through this pool so callers (UI handlers, RelayPool.sendToRelayOrEphemeral)
         *  never wait on it. Sized to allow a few parallel connects without unbounded thread growth. */
        private val connectExecutor = Executors.newFixedThreadPool(4) { r ->
            Thread(r, "relay-connect").apply { isDaemon = true }
        }

        fun createClient(): OkHttpClient = HttpClientFactory.createRelayClient()
    }

    private val sendLock = Any()
    /** Waiting for a connection, oldest first. Guarded by [sendLock]. */
    private val pendingMessages = ArrayDeque<String>()
    private val maxPendingMessages = 50

    private val _messages = MutableSharedFlow<RelayMessage>(extraBufferCapacity = 512)
    val messages: SharedFlow<RelayMessage> = _messages

    private val _connectionState = MutableSharedFlow<Boolean>(
        replay = 1, extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val connectionState: SharedFlow<Boolean> = _connectionState

    private val _connectionErrors = MutableSharedFlow<ConsoleLogEntry>(extraBufferCapacity = 16)
    val connectionErrors: SharedFlow<ConsoleLogEntry> = _connectionErrors

    private val _failures = MutableSharedFlow<RelayFailure>(extraBufferCapacity = 16)
    val failures: SharedFlow<RelayFailure> = _failures

    private val _authChallenges = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val authChallenges: SharedFlow<String> = _authChallenges
    @Volatile var lastChallenge: String? = null
        private set

    /** Optional hooks for byte-level tracking (set by RelayPool). */
    var onBytesReceived: ((url: String, size: Int) -> Unit)? = null
    var onBytesSent: ((url: String, size: Int) -> Unit)? = null

    /** Told about every OK at once, however many events are waiting to be read from [messages]. */
    var onOk: ((RelayMessage.Ok) -> Unit)? = null

    fun connect() {
        if (want()) connectSoon()
    }

    private fun want(): Boolean = synchronized(connectLock) {
        if (!closed) wanted = true
        !closed
    }

    /** Like [connect], but a relay that keeps hanging up is left alone for a while first. */
    fun connectWhenDue() {
        if (!want()) return
        val wait = retryAt - System.currentTimeMillis()
        if (wait <= 0) connectSoon()
        else synchronized(connectLock) { if (pendingReconnectJob?.isActive != true) connectAfter(wait) }
    }

    private fun connectSoon() {
        connectExecutor.execute { connectBlocking() }
    }

    private fun connectBlocking() {
        val thisAttempt = Any()
        val request = synchronized(connectLock) {
            if (!wanted || attempt != null) return

            // Check if we're in a cooldown period
            val now = System.currentTimeMillis()
            if (now < cooldownUntil) {
                Log.d("Relay", "Skipping connect to ${config.url} — cooled down for ${(cooldownUntil - now) / 1000}s more")
                return
            }

            try {
                Request.Builder()
                    .url(config.url)
                    .header("User-Agent", "Satori/1.0 (Android; Nostr)")
                    .build()
            } catch (e: IllegalArgumentException) {
                Log.w("Relay", "Invalid relay URL: ${config.url}")
                return
            }.also { attempt = thisAttempt }
        }
        val socketId = System.nanoTime()
        Log.d("RLC", "[Relay] connect() creating ws#$socketId for ${config.url}")
        // Not under the lock: it can take seconds, and disconnect() is called on the main thread.
        val socket = try {
            clientProvider().newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    Log.d("RLC", "[Relay] ws#$socketId onOpen ${config.url} | isConnected was=$isConnected")
                    synchronized(connectLock) {
                        // Replaced or disconnected while it was opening.
                        if (attempt !== thisAttempt) {
                            webSocket.cancel()
                            return
                        }
                        this@Relay.webSocket = webSocket
                        connectedAt = System.currentTimeMillis()
                        lastChallenge = null
                        connectionId++
                        // Together, so a message sent meanwhile is either sent or in the queue.
                        synchronized(sendLock) {
                            isConnected = true
                            drainPendingMessages(webSocket)
                            if (!queuesRequests) openRequests().forEach(::send)
                        }
                    }
                    _connectionState.tryEmit(true)
                    pass(RelayMessage.Connected)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    // What a replaced connection still brings isn't an answer to the new one's requests.
                    if (this@Relay.webSocket !== webSocket) return
                    onBytesReceived?.invoke(config.url, text.length)
                    val msg = RelayMessage.parse(text) ?: return
                    if (msg is RelayMessage.Auth) {
                        if (lastChallenge != msg.challenge) {
                            lastChallenge = msg.challenge
                            _authChallenges.tryEmit(msg.challenge)
                        }
                        return
                    }
                    if (msg is RelayMessage.Ok) onOk?.invoke(msg)
                    pass(msg)
                }

                // Waiting when the buffer is full stops reading from this relay until there's room,
                // so it sends more slowly and nothing is lost.
                private fun pass(msg: RelayMessage) {
                    if (!_messages.tryEmit(msg)) runBlocking { _messages.emit(msg) }
                }

                /** The relay is hanging up, so nothing can be sent anymore. Only the goodbye is left. */
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    closed(webSocket, code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = closed(webSocket, code, reason)

                private fun closed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!isGone()) return
                    Log.d("RLC", "[Relay] ws#$socketId closed ${config.url} code=$code reason=$reason")
                    _connectionState.tryEmit(false)
                    if (code != 1000 && reconnectEnabled) {
                        _connectionErrors.tryEmit(ConsoleLogEntry(
                            relayUrl = config.url,
                            type = ConsoleLogType.CONN_CLOSED,
                            message = "Code $code: $reason"
                        ))
                    }
                    // We only ever hang up by cancelling, so this was the relay's doing, even
                    // with 1000 ("normal"), which relays send when they restart.
                    reconnect()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val current = isGone()
                    Log.e("RLC", "[Relay] ws#$socketId onFailure ${config.url}: ${t.javaClass.simpleName}: ${t.message} | httpCode=${response?.code} | isCurrent=$current")
                    if (!current) return
                    _connectionState.tryEmit(false)
                    // Suppress error emissions during force reconnect — disconnect()
                    // triggers onFailure for the torn-down socket, flooding the console.
                    if (reconnectEnabled) {
                        _connectionErrors.tryEmit(ConsoleLogEntry(
                            relayUrl = config.url,
                            type = ConsoleLogType.CONN_FAILURE,
                            message = t.message ?: t.javaClass.simpleName
                        ))
                        _failures.tryEmit(RelayFailure(config.url, response?.code, t.message ?: t.javaClass.simpleName))
                    }
                    reconnect()
                }

                /** Forgets this connection. False if it was already replaced, and then its news doesn't matter. */
                private fun isGone(): Boolean = synchronized(connectLock) {
                    if (attempt !== thisAttempt) return false
                    attempt = null
                    isConnected = false
                    this@Relay.webSocket = null
                    true
                }
            })
        } catch (e: Exception) {
            synchronized(connectLock) { if (attempt === thisAttempt) attempt = null }
            throw e
        }
        synchronized(connectLock) {
            if (attempt === thisAttempt) webSocket = socket
            else if (webSocket !== socket) socket.cancel() // let go meanwhile
        }
    }

    /** Like [send], but never queues the message for a later connection. */
    fun sendIfConnected(message: String): Boolean {
        if (!OutgoingGuard.allows(message)) return false
        val ws = webSocket ?: return false
        if (!isConnected) return false
        onBytesSent?.invoke(config.url, message.length)
        return synchronized(sendLock) { ws.send(message) }
    }

    /** Sends [message] now, or keeps it for when the relay connects. Returns whether it was sent now. */
    fun send(message: String): Boolean {
        if (!OutgoingGuard.allows(message)) return false
        // One lock for writing and queueing: OkHttp's writer isn't thread-safe, cancel() mustn't
        // race with it, and a message must not be queued just after the queue was sent.
        synchronized(sendLock) {
            val ws = webSocket
            if (ws != null && isConnected) {
                onBytesSent?.invoke(config.url, message.length)
                if (ws.send(message)) return true
            }
            queue(message)
            return false
        }
    }

    /** Sends a request after [remember]ing it, so a connection opening right now doesn't send it a second time. */
    fun request(message: String, remember: () -> Unit): Boolean = synchronized(sendLock) {
        remember()
        send(message)
    }

    /**
     * Subscriptions end with the connection, so a CLOSE only takes back a request still waiting,
     * and requests make room for posts. Before, a relay that was down filled its queue with them
     * and lost the posts.
     */
    private fun queue(message: String) {
        val request = requestKey(message)
        if (request != null) {
            pendingMessages.removeAll { requestKey(it) == request }
            if (message.startsWith(CLOSE_START) || !queuesRequests) return
        }
        if (pendingMessages.size >= maxPendingMessages) {
            val oldestRequest = pendingMessages.indexOfFirst { requestKey(it) != null }
            if (oldestRequest < 0) return
            pendingMessages.removeAt(oldestRequest)
        }
        pendingMessages.addLast(message)
    }

    /** The subscription a REQ or CLOSE is about, or null for any other message. */
    private fun requestKey(message: String): String? {
        val start = when {
            message.startsWith(REQ_START) -> REQ_START.length
            message.startsWith(CLOSE_START) -> CLOSE_START.length
            else -> return null
        }
        return message.substring(start).substringBefore('"')
    }

    suspend fun awaitConnected(timeoutMs: Long = 10_000): Boolean {
        if (isConnected) return true
        return withTimeoutOrNull(timeoutMs) {
            // The last state it gave may be from before a disconnect.
            connectionState.first { it && isConnected }
            true
        } ?: false
    }

    /** Call with [sendLock] held. */
    private fun drainPendingMessages(ws: WebSocket) {
        val count = pendingMessages.size
        while (true) {
            val message = pendingMessages.removeFirstOrNull() ?: break
            // Checked again, in case anonymous mode started after it was queued.
            if (OutgoingGuard.allows(message)) ws.send(message)
        }
        if (count > 0) Log.d("RLC", "[Relay] drainPendingMessages(${config.url}): $count msgs drained")
    }

    /** Hangs up at once, without waiting for the relay to say goodbye, and stays disconnected until [connect]. */
    fun disconnect() {
        synchronized(connectLock) {
            val ws = webSocket
            val wasConnected = isConnected
            Log.d("RLC", "[Relay] disconnect() ${config.url} | wasConnected=$wasConnected hasSocket=${ws != null}")
            wanted = false
            isConnected = false
            attempt = null
            webSocket = null
            pendingReconnect?.cancel(false)
            pendingReconnect = null
            pendingReconnectJob?.cancel()
            pendingReconnectJob = null
            // Acquire sendLock before cancel() to ensure no in-flight send() or
            // drainPendingMessages() is using the WebSocket when we tear it down.
            // Without this, cancel() can null OkHttp's internal writer mid-send → NPE.
            if (ws != null) {
                synchronized(sendLock) { ws.cancel() }
            }
        }
    }

    /** [disconnect]s for good: a reconnect already under way in another thread can't bring it back. */
    fun close() {
        synchronized(connectLock) { closed = true }
        disconnect()
    }

    /** Reset backoff state — call when user explicitly reconnects */
    fun resetBackoff() {
        cooldownUntil = 0L
        failedInARow = 0
        retryAt = 0L
    }

    @Volatile private var pendingReconnect: ScheduledFuture<*>? = null
    @Volatile private var pendingReconnectJob: Job? = null

    private fun reconnect(): Unit = synchronized(connectLock) {
        if (connectedAt > 0 && System.currentTimeMillis() - connectedAt >= STEADY_MS) failedInARow = 0
        connectedAt = 0
        val wait = retryDelayMs(failedInARow++)
        // Anyone may hang up once.
        retryAt = if (failedInARow > 1) System.currentTimeMillis() + wait else 0L
        if (!wanted || !autoReconnect || !reconnectEnabled) return
        // Up to a fifth more, so relays that dropped together don't all come back at once.
        connectAfter(maxOf(wait + Random.nextLong(wait / 5), cooldownUntil - System.currentTimeMillis()))
    }

    /** Call with [connectLock] held. [disconnect] calls it off. */
    private fun connectAfter(delayMs: Long) {
        if (scope != null) {
            pendingReconnectJob?.cancel()
            pendingReconnectJob = scope.launch {
                delay(delayMs)
                connectSoon()
            }
        } else {
            // Fallback for relays created without a scope — use scheduler instead of
            // blocking a thread from the shared OkHttp dispatcher pool
            pendingReconnect?.cancel(false)
            pendingReconnect = reconnectScheduler.schedule(::connectSoon, delayMs, TimeUnit.MILLISECONDS)
        }
    }
}
