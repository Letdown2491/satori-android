package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.RelayMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class RelayTest {
    private val url = "wss://relay.example"
    private val fake = FakeRelays()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val relay = Relay(RelayConfig(url), { fake }, scope)

    @After fun close() {
        relay.disconnect()
        scope.cancel()
    }

    private fun event(n: Int) = """["EVENT",{"n":$n}]"""

    @Test fun `posts keep their place in the queue however many requests are opened and closed`() = runBlocking {
        relay.send(event(1))
        repeat(60) { relay.send("""["REQ","s$it",{}]"""); relay.send("""["CLOSE","s$it"]""") }
        relay.send("""["REQ","kept",{}]""")
        relay.send(event(2))

        relay.connect()

        eventually("the queue is sent") { fake.sockets.singleOrNull()?.received?.size == 3 }
        assertEquals(listOf(event(1), """["REQ","kept",{}]""", event(2)), fake.sockets.single().received.toList())
    }

    @Test fun `a full queue drops a request before a post`() = runBlocking {
        repeat(50) { relay.send("""["REQ","s$it",{}]""") }
        relay.send(event(1))
        relay.connect()
        eventually("the post is sent") { fake.sockets.singleOrNull()?.received?.contains(event(1)) == true }
    }

    @Test fun `nothing is lost when messages arrive faster than they're read`() = runBlocking {
        val read = AtomicInteger()
        val reader = scope.launch { relay.messages.collect { if (it is RelayMessage.Notice) { if (read.get() == 0) delay(200); read.incrementAndGet() } } }
        relay.connect()
        eventually("connected") { relay.isConnected }
        launch(Dispatchers.IO) { repeat(2000) { fake.sockets.single().says("""["NOTICE","$it"]""") } }.join()
        eventually("every message is read") { read.get() == 2000 }
        reader.cancel()
    }

    @Test fun `when a relay says goodbye we answer, and connect again`() = runBlocking {
        relay.connect()
        eventually("connected") { relay.isConnected }
        val first = fake.sockets.single()
        first.listener.onClosing(first, 1000, "restarting")
        assertTrue(first.closedByUs)
        first.listener.onClosed(first, 1000, "restarting")
        assertFalse(relay.isConnected)
        repeat(45) { if (fake.sockets.size < 2) delay(100) }
        assertEquals(2, fake.sockets.size)
    }

    @Test fun `each failure waits longer, up to five minutes`() {
        val waits = (0..12).map { Relay.retryDelayMs(it) }
        assertEquals(listOf(3_000L, 6_000L, 12_000L, 24_000L), waits.take(4))
        assertEquals(waits.sorted(), waits)
        assertEquals(300_000L, waits.last())
    }
}
