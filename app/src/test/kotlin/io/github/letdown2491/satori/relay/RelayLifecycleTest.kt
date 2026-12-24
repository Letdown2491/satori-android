package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.util.Foreground
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** Pausing and resuming the relays with the app (#43). */
class RelayLifecycleTest {
    private var clock = 1_000_000L
    private val foreground = Foreground(now = { clock })
    private val network = MutableStateFlow<ConnectivityStatus>(ConnectivityStatus.Active(1, isMobile = false))
    private val pool = RelayPool()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val reconnects: MutableList<Boolean> = Collections.synchronizedList(mutableListOf())

    private val manager = RelayLifecycleManager(
        connectivity = { network },
        relayPool = pool,
        scope = scope,
        foreground = foreground,
        connectTimeoutMs = 10,
        onReconnected = { force -> reconnects += force },
    )

    @After fun close() {
        manager.stop()
        scope.cancel()
    }

    /** Lets the manager's coroutines catch up. */
    private suspend fun settle() = delay(150)

    private suspend fun away(ms: Long) {
        foreground.left()
        eventually("paused") { !pool.appIsActive }
        settle()
        clock += ms
        foreground.entered()
        settle()
    }

    @Test fun `a pause before startup finishes still counts`() = runBlocking {
        pool.appIsActive = true // as startup sets it
        manager.start() // the app is already in the background
        settle()
        assertFalse(pool.appIsActive)
        assertEquals(emptyList<Boolean>(), reconnects)

        foreground.entered()
        eventually("reconnected") { reconnects.toList() == listOf(true) }
        assertTrue(pool.appIsActive)
    }

    @Test fun `a short pause reconnects lightly, a long one in full`() = runBlocking {
        foreground.entered()
        manager.start()
        settle()

        away(5_000)
        assertEquals(listOf(false), reconnects)

        delay(5_100) // past the reconnect debounce
        away(60_000)
        assertEquals(listOf(false, true), reconnects)
    }

    @Test fun `a network change in the background waits for the return`() = runBlocking {
        foreground.entered()
        manager.start()
        settle()

        foreground.left()
        eventually("paused") { !pool.appIsActive }
        settle()
        network.value = ConnectivityStatus.Active(2, isMobile = true)
        settle()
        assertEquals(emptyList<Boolean>(), reconnects)

        clock += 1_000 // a short pause, but the network changed
        foreground.entered()
        eventually("reconnected") { reconnects.toList() == listOf(true) }
    }

    @Test fun `after an account switch nothing reconnects`() = runBlocking {
        foreground.entered()
        manager.start()
        settle()
        manager.stopAndJoin()

        away(60_000)
        network.value = ConnectivityStatus.Active(3, isMobile = false)
        settle()
        assertEquals(emptyList<Boolean>(), reconnects)
        assertFalse(pool.appIsActive)
    }
}
