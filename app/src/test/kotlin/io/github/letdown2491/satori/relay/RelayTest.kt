package io.github.letdown2491.satori.relay

import java.util.concurrent.CountDownLatch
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

    @Test fun `a message sent while the relay hangs up waits for the next connection`() = runBlocking {
        relay.connect()
        eventually("connected") { relay.isConnected }
        val first = fake.sockets.single()
        first.listener.onClosing(first, 1000, "restarting")
        assertFalse(relay.send(event(1)))
        first.listener.onClosed(first, 1000, "restarting")
        relay.connect()
        eventually("it's sent on the next one") { fake.sockets.lastOrNull()?.received?.toList() == listOf(event(1)) }
        assertEquals(2, fake.sockets.size)
    }

    @Test fun `a relay let go before its turn to connect never does`() = runBlocking {
        val turn = CountDownLatch(1)
        // As many as connect at once
        val others = (1..4).map { Relay(RelayConfig("wss://other$it.example"), { turn.await(); fake }) }
        others.forEach { it.connect() }
        relay.connect()
        relay.disconnect()
        turn.countDown()
        eventually("the others connect") { others.all { it.isConnected } }
        delay(50)
        assertTrue(fake.to(url).isEmpty())
        others.forEach { it.disconnect() }
    }

    @Test fun `waiting for a connection isn't over because there was one before`() = runBlocking {
        relay.connect()
        eventually("connected") { relay.isConnected }
        relay.disconnect()
        assertFalse(relay.awaitConnected(100))
    }

    @Test fun `a relay that keeps hanging up is left alone for a while`() = runBlocking {
        relay.autoReconnect = false
        repeat(2) { n ->
            relay.connectWhenDue()
            eventually("connection ${n + 1}") { fake.sockets.size == n + 1 && relay.isConnected }
            fake.sockets.last().let { it.listener.onClosed(it, 1000, "") }
        }
        relay.connectWhenDue()
        delay(200)
        assertEquals(2, fake.sockets.size)
    }

    @Test fun `letting go of a relay doesn't wait for a connection being set up`() = runBlocking {
        val slow = CountDownLatch(1)
        val busy = CountDownLatch(1)
        val relay = Relay(RelayConfig("wss://slow.example"), { busy.countDown(); slow.await(); fake })
        relay.connect()
        busy.await()
        val start = System.nanoTime()
        relay.disconnect()
        assertTrue(System.nanoTime() - start < 500_000_000)
        slow.countDown()
        eventually("the connection nobody wants is closed") { fake.to("wss://slow.example").singleOrNull()?.open == false }
        delay(50)
        assertFalse(relay.isConnected)
    }

    @Test fun `a relay closed for good can't be connected again`() = runBlocking {
        relay.close()
        relay.connect()
        relay.connectWhenDue()
        delay(100)
        assertTrue(fake.sockets.isEmpty())
    }

    @Test fun `what a replaced connection still brings is ignored`() = runBlocking {
        relay.connect()
        eventually("connected") { relay.isConnected }
        val old = fake.sockets.single()
        relay.disconnect()
        relay.connect()
        eventually("connected again") { relay.isConnected && fake.sockets.size == 2 }
        val got = java.util.concurrent.CopyOnWriteArrayList<RelayMessage>()
        val reader = launch(kotlinx.coroutines.Dispatchers.Default, kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { relay.messages.collect { got += it } }
        old.says("""["EOSE","old"]""")
        fake.sockets.last().says("""["EOSE","new"]""")
        eventually("only the new one's") { got.filterIsInstance<RelayMessage.Eose>().map { it.subscriptionId } == listOf("new") }
        reader.cancel()
    }
}
