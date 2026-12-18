package io.github.letdown2491.satori.relay

import android.util.Log
import io.github.letdown2491.satori.util.Foreground
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow

/**
 * Manages relay lifecycle in response to app lifecycle events and network changes.
 *
 * Extracted from FeedViewModel so that relay reconnection works regardless of
 * which screen is active. Previously, the lifecycle observer lived in FeedScreen's
 * DisposableEffect — meaning pauses/resumes while on Notifications, DMs, or any
 * other screen were silently ignored.
 *
 * Call [start] once after relays are initialized, and [stop] on account switch. It follows
 * [foreground] from then on, so a pause that came before [start], as when the app is started
 * while the phone is locked, still puts the relays in their background state (#43).
 */
class RelayLifecycleManager(
    /** The network's state, as [ConnectivityFlow.observe] gives it. */
    private val connectivity: () -> Flow<ConnectivityStatus>,
    private val relayPool: RelayPool,
    private val scope: CoroutineScope,
    private val foreground: Foreground = Foreground.app,
    /** How long a reconnect waits for relays before subscribing again. */
    private val connectTimeoutMs: Long = 5_000,
    private val onReconnected: (force: Boolean) -> Unit
) {
    private var connectivityJob: Job? = null
    private var foregroundJob: Job? = null
    private var reconnectJob: Job? = null

    /** The network changed while the app was in the background: reconnect in full on return. */
    @Volatile private var networkChangedAway = false
    @Volatile private var started = false
    @Volatile private var lastReconnectMs = 0L
    @Volatile private var lastReconnectForce = false

    /** Suppress network-change reconnects until this time (prevents double reconnect after resume). */
    @Volatile private var resumeReconnectUntilMs = 0L

    companion object {
        private const val TAG = "RelayLifecycleMgr"
        private const val FORCE_THRESHOLD_MS = 30_000L
        private const val DEBOUNCE_MS = 5_000L
        /** How long after a resume to suppress network-change-triggered reconnects. */
        private const val RESUME_SUPPRESSION_MS = 10_000L
    }

    /**
     * Begin observing network connectivity changes. Call once after relay pool
     * is initialized (e.g. after initRelays).
     */
    fun start() {
        if (started) return
        started = true

        connectivityJob = scope.launch {
            var lastNetworkId: Long? = null
            var initialEmission = true
            connectivity().collect { status ->
                when (status) {
                    is ConnectivityStatus.Active -> {
                        if (initialEmission) {
                            // Record initial network state without triggering reconnect —
                            // initRelays() already handles initial relay connections.
                            Log.d(TAG, "Initial network state: handle=${status.networkId}")
                            lastNetworkId = status.networkId
                            initialEmission = false
                        } else if (!foreground.inFront.value) {
                            // In the background nothing reconnects; the return does it (#43).
                            if (lastNetworkId != status.networkId) networkChangedAway = true
                            Log.d(TAG, "Network now ${status.networkId}, reconnect left for the return")
                            lastNetworkId = status.networkId
                        } else if (lastNetworkId != null && lastNetworkId != status.networkId) {
                            // Suppress network-change reconnects shortly after resume —
                            // ConnectivityFlow often fires 2-5s after resume, causing a
                            // second reconnect that tears down connections just established.
                            val now = System.currentTimeMillis()
                            if (now < resumeReconnectUntilMs) {
                                Log.d(TAG, "Network changed ($lastNetworkId → ${status.networkId}), suppressed (within resume window)")
                                lastNetworkId = status.networkId
                            } else {
                                Log.d(TAG, "Network changed ($lastNetworkId → ${status.networkId}), requesting reconnect")
                                lastNetworkId = status.networkId
                                reconnect(force = true)
                            }
                        } else if (lastNetworkId == null) {
                            Log.d(TAG, "Network restored, requesting reconnect")
                            lastNetworkId = status.networkId
                            reconnect(force = false)
                        }
                    }
                    is ConnectivityStatus.Off -> {
                        Log.d(TAG, "Network lost")
                        lastNetworkId = null
                        initialEmission = false
                    }
                }
            }
        }

        foregroundJob = scope.launch {
            var wasInFront: Boolean? = null
            foreground.inFront.collect { inFront ->
                val before = wasInFront
                wasInFront = inFront
                when {
                    // Includes the first value: started while already in the background.
                    !inFront -> onAppPause()
                    before == false -> onAppResume(foreground.awayMs())
                }
            }
        }
    }

    /**
     * App moved to background. Records health sessions, marks the pool inactive so dropped
     * relays aren't retried, and closes what only the screen needs (#43). A reconnect under way
     * is stopped, so it can't subscribe feeds again once the app has gone.
     */
    private fun onAppPause() {
        if (!started) return
        Log.d("RLC", "[Lifecycle] onAppPause — connectedCount=${relayPool.connectedCount.value}")
        reconnectJob?.cancel()
        lastReconnectMs = 0L
        relayPool.appIsActive = false
        relayPool.healthTracker?.closeAllSessions()
        relayPool.quietForBackground()
    }

    /**
     * App returned to foreground. Reconnects relays based on pause duration.
     * Long pause (≥30s): force reconnect all + full re-subscribe.
     * Short pause (<30s): lightweight reconnect + resume existing subscriptions.
     */
    private fun onAppResume(pausedMs: Long) {
        if (!started) return
        val force = pausedMs >= FORCE_THRESHOLD_MS || networkChangedAway
        networkChangedAway = false
        Log.d("RLC", "[Lifecycle] onAppResume — paused ${pausedMs/1000}s, force=$force, connectedCount=${relayPool.connectedCount.value}")
        // Set suppression window to prevent network-change reconnects from
        // firing shortly after this resume and causing a double reconnect.
        resumeReconnectUntilMs = System.currentTimeMillis() + RESUME_SUPPRESSION_MS
        reconnect(force = force)
    }

    /**
     * Central reconnect entry point. Debounces rapid calls (e.g. ON_RESUME +
     * ConnectivityFlow firing within milliseconds of each other) and cancels
     * any in-flight reconnect job before starting a new one.
     *
     * Owns appIsActive lifecycle: sets false before reconnect, restores true
     * in finally block to guarantee it's restored even on cancellation.
     */
    private fun reconnect(force: Boolean) {
        if (!started) return
        val now = System.currentTimeMillis()
        if (now - lastReconnectMs < DEBOUNCE_MS) {
            // Allow force to upgrade a debounced non-force reconnect.
            // If the in-flight reconnect was non-force and this one is force,
            // cancel it and proceed with force. Otherwise, drop as before.
            if (force && !lastReconnectForce) {
                Log.d("RLC", "[Lifecycle] upgrading debounced reconnect to force")
                reconnectJob?.cancel()
            } else {
                Log.d("RLC", "[Lifecycle] reconnect debounced (${now - lastReconnectMs}ms since last, force=$force, lastForce=$lastReconnectForce)")
                return
            }
        }
        lastReconnectMs = now
        lastReconnectForce = force

        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            // Lifecycle manager owns appIsActive — set false before reconnect,
            // restore in finally to guarantee it's set even on cancellation.
            relayPool.appIsActive = false
            if (force) {
                relayPool.healthTracker?.closeAllSessions()
            } else {
                relayPool.healthTracker?.discardAllSessions()
            }
            try {
                if (force) {
                    Log.d("RLC", "[Lifecycle] → forceReconnectAll()")
                    relayPool.forceReconnectAll()
                } else {
                    Log.d("RLC", "[Lifecycle] → reconnectAll()")
                    relayPool.reconnectAll()
                }
                val minCount = if (force) 3 else 1
                Log.d("RLC", "[Lifecycle] awaiting $minCount relays...")
                relayPool.awaitAnyConnected(minCount = minCount, timeoutMs = connectTimeoutMs)
                Log.d("RLC", "[Lifecycle] await done — setting appIsActive=true, connectedCount=${relayPool.connectedCount.value}")
            } finally {
                // Not if the app went to the background meanwhile: that pause stands.
                if (started && foreground.inFront.value) relayPool.appIsActive = true
            }
            currentCoroutineContext().ensureActive()
            if (!started || !foreground.inFront.value) return@launch
            Log.d("RLC", "[Lifecycle] → onReconnected(force=$force)")
            onReconnected(force)
            Log.d("RLC", "[Lifecycle] onReconnected complete, connectedCount=${relayPool.connectedCount.value}")
        }
    }

    /**
     * Stop observing. Call on account switch or cleanup.
     */
    fun stop() {
        started = false
        connectivityJob?.cancel()
        foregroundJob?.cancel()
        reconnectJob?.cancel()
        networkChangedAway = false
        relayPool.appIsActive = false
        lastReconnectMs = 0L
        lastReconnectForce = false
        resumeReconnectUntilMs = 0L
    }

    suspend fun stopAndJoin() {
        val jobs = listOfNotNull(connectivityJob, foregroundJob, reconnectJob)
        stop()
        jobs.joinAll()
        connectivityJob = null
        foregroundJob = null
        reconnectJob = null
    }
}
