package io.github.letdown2491.satori.relay

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.repo.FakePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class RelayPoolTest {
    private val a = "wss://a.example"
    private val b = "wss://b.example"
    private val me = "1".repeat(64)
    private val fake = FakeRelays()
    private val pool = RelayPool(clientProvider = { fake }).apply { appIsActive = true }
    private val post = NostrEvent.createUnsigned(me, 1059, "hello", emptyList(), 1)
    private val myDms = Filter(kinds = listOf(1059), pTags = listOf(me))

    @After fun close() = pool.disconnectAll()

    private fun health() = RelayHealthTracker(object : ContextWrapper(null) {
        private val prefs = FakePrefs()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    } as Context, "account").also { pool.healthTracker = it }

    private suspend fun connected(vararg urls: String) =
        eventually("connected to ${urls.toList()}") { urls.all(pool::isRelayConnected) }

    private fun FakeRelays.Socket.requests(subId: String) = received.filter { it.startsWith("""["REQ","$subId"""") }

    /** Relays that accept every post, except as [answer] says. */
    private fun answering(answer: (FakeRelays.Socket, String) -> String? = { _, _ -> null }) {
        fake.onMessage = { socket, text ->
            if (text.startsWith("[\"EVENT\"")) {
                socket.says(answer(socket, text) ?: """["OK","${post.id}",true,""]""")
            }
        }
    }

    // One connection per address

    @Test fun `a relay used for posts and DMs has one connection, and both are read`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        pool.sendToRelay(a, """["REQ","feed-1",{}]""")
        pool.updateDmRelays(listOf(a))
        pool.requestDms(myDms)
        val socket = fake.to(a).single()
        eventually("both requests are sent") { socket.requests("feed-1").size == 1 && socket.requests("dms").size == 1 }

        val answers = CopyOnWriteArrayList<RelayEose>()
        val reader = launch(Dispatchers.Default) { pool.relayEoses.collect { answers += it } }
        delay(50)
        socket.says("""["EOSE","feed-1"]""")
        socket.says("""["EOSE","dms"]""")
        eventually("both answers are read") { answers.size == 2 }
        reader.cancel()
    }

    @Test fun `giving up one use of a relay keeps it for the other`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        pool.updateDmRelays(listOf(a))
        pool.ensureGroupRelay(a)
        connected(a)
        pool.requestDms(myDms)
        pool.sendToRelay(a, """["REQ","feed-1",{}]""")

        pool.updateDmRelays(emptyList())
        pool.removeGroupRelay(a)

        val socket = fake.to(a).single()
        assertTrue(pool.isRelayConnected(a))
        assertTrue("""["CLOSE","dms"]""" in socket.received)
        assertFalse("""["CLOSE","feed-1"]""" in socket.received)
        pool.updateRelays(emptyList())
        assertFalse(pool.isOpen(a))
    }

    @Test fun `a temporary connection is kept once the relay is chosen`() = runBlocking {
        pool.sendToRelayOrEphemeral(a, """["REQ","x",{}]""")
        connected(a)
        pool.updateRelays(listOf(RelayConfig(a, write = false)))
        assertEquals(0, pool.getEphemeralCount())
        assertEquals(1, fake.to(a).size)
        assertEquals(1, pool.connectedCount.value)
    }

    @Test fun `turning off write applies right away`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a), RelayConfig(b)))
        connected(a, b)
        pool.updateRelays(listOf(RelayConfig(a, write = false), RelayConfig(b)))
        assertEquals(listOf(b), pool.getWriteRelayUrls())
        assertEquals(1, pool.sendToWriteRelays("""["EVENT",{}]"""))
        assertEquals(1, fake.to(a).size)
    }

    @Test fun `each request is sent once when a relay connects`() = runBlocking {
        pool.sendToRelayOrEphemeral(a, """["REQ","x",{}]""")
        connected(a)
        delay(100)
        assertEquals(1, fake.to(a).single().requests("x").size)
    }

    @Test fun `a temporary relay that hung up is connected again when needed`() = runBlocking {
        pool.sendToRelayOrEphemeral(a, """["REQ","x",{}]""")
        connected(a)
        val first = fake.to(a).single()
        first.listener.onClosed(first, 1000, "idle")
        eventually("seen as gone") { !pool.isRelayConnected(a) }
        pool.sendToRelayOrEphemeral(a, """["REQ","y",{}]""")
        eventually("asked on a new connection") { fake.to(a).lastOrNull()?.requests("y")?.size == 1 }
        assertEquals(2, fake.to(a).size)
    }

    // Relays that fail

    @Test fun `the user's own relay survives a server error, another one rests`() = runBlocking {
        val health = health()
        fake.refuse = { 503 }
        pool.setPinnedRelays(setOf(a))
        pool.updateRelays(listOf(RelayConfig(a), RelayConfig(b)))
        eventually("the other relay is marked") { health.isBad(b) }
        delay(50)
        assertFalse(health.isBad(a))
        pool.updateRelays(listOf(RelayConfig(a), RelayConfig(b)))
        assertEquals(listOf(a), pool.getRelayUrls())
        assertEquals(setOf(b), pool.getExcludedUrls())
    }

    @Test fun `the user's own relay is used even if an older version marked it bad`() {
        health().onServerError(a, 500)
        pool.setPinnedRelays(setOf(a))
        pool.updateRelays(listOf(RelayConfig(a)))
        assertEquals(listOf(a), pool.getRelayUrls())
    }

    @Test fun `an unreachable relay rests for an hour`() {
        val health = health()
        health.onUnreachable(a)
        assertTrue(health.isBad(a))
        assertEquals("Couldn't connect", health.getBadRelayReason(a))
    }

    // Receiving DMs

    @Test fun `DMs are only asked for from the DM relays`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        pool.updateDmRelays(listOf(b))
        connected(a, b)
        pool.requestDms(myDms)
        eventually("the DM relay is asked") { fake.to(b).single().requests("dms").size == 1 }
        assertTrue(fake.to(a).single().requests("dms").isEmpty())
    }

    @Test fun `without DM relays every relay is asked`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        pool.requestDms(myDms)
        assertEquals(1, fake.to(a).single().requests("dms").size)
    }

    @Test fun `a DM relay that didn't answer is asked for everything again`() = runBlocking {
        pool.updateDmRelays(listOf(a, b))
        connected(a, b)
        pool.requestDms(myDms)
        val answered = fake.to(a).single()
        answered.says("""["EOSE","dms"]""")
        delay(100)
        pool.requestDms(myDms)
        assertTrue("since" in answered.requests("dms").last())
        assertFalse("since" in fake.to(b).single().requests("dms").last())
    }

    @Test fun `a new DM relay is asked right away, for everything`() = runBlocking {
        pool.updateDmRelays(listOf(a))
        pool.requestDms(myDms)
        pool.updateDmRelays(listOf(a, b))
        eventually("asked") { fake.to(b).singleOrNull()?.requests("dms")?.size == 1 }
        assertFalse("since" in fake.to(b).single().requests("dms").single())
    }

    // Sending DMs

    @Test fun `a message counts as delivered only where it was accepted`() = runBlocking {
        answering { socket, _ -> if (socket.url == b) """["OK","${post.id}",false,"blocked: no"]""" else null }
        assertEquals(setOf(a), pool.deliver(listOf(a, b), post))
    }

    @Test fun `a message no relay could be reached for isn't delivered, now or later`() = runBlocking {
        fake.refuse = { 0 }
        assertEquals(emptySet<String>(), pool.deliver(listOf(a), post, timeoutMs = 300))
        fake.refuse = { null }
        pool.clearCooldown(a)
        pool.sendToRelayOrEphemeral(a, """["REQ","x",{}]""")
        connected(a)
        delay(50)
        assertTrue(fake.to(a).last().received.none { it.startsWith("[\"EVENT\"") })
    }

    @Test fun `silence isn't delivery`() = runBlocking {
        assertEquals(emptySet<String>(), pool.deliver(listOf(a), post, timeoutMs = 300))
    }

    @Test fun `a relay that wants a sign-in gets one, then the message`() = runBlocking {
        val signIn = NostrEvent.createUnsigned(me, 22242, "", emptyList(), 2)
        pool.setAuthSigner { _, _ -> signIn }
        pool.setPinnedRelays(setOf(a))
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        var signedIn = false
        fake.onMessage = { socket, text ->
            when {
                text.startsWith("[\"AUTH\"") -> { signedIn = true; socket.says("""["OK","${signIn.id}",true,""]""") }
                text.startsWith("[\"EVENT\"") && signedIn -> socket.says("""["OK","${post.id}",true,""]""")
                text.startsWith("[\"EVENT\"") -> {
                    socket.says("""["AUTH","challenge"]""")
                    socket.says("""["OK","${post.id}",false,"auth-required: sign in"]""")
                }
            }
        }
        assertEquals(setOf(a), pool.deliver(listOf(a), post))
    }

    // Signing in

    @Test fun `sign-in only counts once the relay accepts it, and refused requests are repeated`() = runBlocking {
        val signIn = NostrEvent.createUnsigned(me, 22242, "", emptyList(), 2)
        pool.setAuthSigner { _, _ -> signIn }
        pool.setPinnedRelays(setOf(a))
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        pool.sendToRelay(a, """["REQ","feed-1",{}]""")
        pool.sendToRelay(a, """["REQ","open",{}]""")
        val socket = fake.to(a).single()
        socket.says("""["CLOSED","feed-1","auth-required: sign in"]""")
        socket.says("""["AUTH","challenge"]""")
        eventually("we sign in") { socket.received.any { it.startsWith("[\"AUTH\"") } }
        assertFalse(pool.isAuthenticated(a))

        socket.says("""["OK","${signIn.id}",true,""]""")

        eventually("accepted") { pool.isAuthenticated(a) }
        eventually("asked again") { socket.requests("feed-1").size == 2 }
        assertEquals(1, socket.requests("open").size)
    }

    @Test fun `a refused sign-in isn't a sign-in`() = runBlocking {
        val signIn = NostrEvent.createUnsigned(me, 22242, "", emptyList(), 2)
        pool.setAuthSigner { _, _ -> signIn }
        pool.setPinnedRelays(setOf(a))
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        fake.onMessage = { socket, text ->
            if (text.startsWith("[\"AUTH\"")) socket.says("""["OK","${signIn.id}",false,"restricted: members only"]""")
        }
        fake.to(a).single().says("""["AUTH","challenge"]""")
        eventually("we sign in") { fake.to(a).single().received.any { it.startsWith("[\"AUTH\"") } }
        delay(100)
        assertFalse(pool.isAuthenticated(a))
    }
}
