package io.github.letdown2491.satori.relay

import org.junit.Assert.assertNotNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.CountDownLatch
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.Keys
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
        val since = health.getBadRelayMarkedAt(a)!!
        assertEquals(60L, (since + 24 * 60 * 60 * 1000L - System.currentTimeMillis() + 30_000) / 60_000)
    }

    // Receiving DMs

    @Test fun `DMs are only asked for from the DM relays`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        pool.updateDmRelays(listOf(b))
        connected(a, b)
        pool.requestDms(myDms)
        eventually("the DM relay is asked") { fake.to(b).singleOrNull()?.requests("dms")?.size == 1 }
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
        eventually("we sign in") { fake.to(a).singleOrNull()?.received.orEmpty().any { it.startsWith("[\"AUTH\"") } }
        delay(100)
        assertFalse(pool.isAuthenticated(a))
    }

    // Found in the 1.10.0 audit

    private val signIn = NostrEvent.createUnsigned(me, 22242, "", emptyList(), 2)

    @Test fun `a relay chosen while it's being opened for something else still has one connection`() = runBlocking {
        repeat(200) { n ->
            val url = "wss://race$n.example"
            val start = CountDownLatch(1)
            val jobs = listOf<() -> Unit>(
                { pool.open(url) }, { pool.updateRelays(listOf(RelayConfig(url))) }, { pool.updateDmRelays(listOf(url)) }
            ).map { launch(Dispatchers.IO) { start.await(); it() } }
            start.countDown()
            jobs.joinAll()
            connected(url)
            assertEquals(1, fake.to(url).size)
            assertEquals(0, pool.getEphemeralCount())
        }
    }

    @Test fun `a message sent while relays reconnect waits for them`() = runBlocking {
        answering()
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        pool.forceReconnectAll()
        assertEquals(setOf(a), pool.deliver(listOf(a), post))
    }

    @Test fun `a message lost with its connection is sent again on the next`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        var lost = false
        answering { socket, _ -> if (!lost) { lost = true; socket.drops(); "[]" } else null }
        assertEquals(setOf(a), pool.deliver(listOf(a), post))
        assertEquals(2, fake.to(a).size)
    }

    @Test fun `an unreachable relay is known at once, not after the full wait`() = runBlocking {
        fake.refuse = { 0 }
        assertNotNull(withTimeoutOrNull(3_000) { pool.deliver(listOf(a), post) })
    }

    @Test fun `a refused sign-in ends the wait`() = runBlocking {
        pool.setAuthSigner { _, _ -> signIn }
        pool.setPinnedRelays(setOf(a))
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        fake.onMessage = { socket, text ->
            if (text.startsWith("[\"AUTH\"")) socket.says("""["OK","${signIn.id}",false,"restricted: members only"]""")
            else if (text.startsWith("[\"EVENT\"")) {
                socket.says("""["AUTH","challenge"]""")
                socket.says("""["OK","${post.id}",false,"auth-required: sign in"]""")
            }
        }
        assertEquals(emptySet<String>(), withTimeoutOrNull(3_000) { pool.deliver(listOf(a), post) })
    }

    @Test fun `the time the user takes to approve a sign-in doesn't count, and each relay gets its turn`() = runBlocking {
        pool.setAuthSigner { _, _ -> signIn }
        fake.onMessage = { socket, text ->
            when {
                text.startsWith("[\"AUTH\"") -> { socket.says("""["OK","${signIn.id}",true,""]""") }
                text.startsWith("[\"EVENT\"") && socket.received.any { it.startsWith("[\"AUTH\"") } ->
                    socket.says("""["OK","${post.id}",true,""]""")
                text.startsWith("[\"EVENT\"") -> {
                    socket.says("""["AUTH","challenge"]""")
                    socket.says("""["OK","${post.id}",false,"auth-required: sign in"]""")
                }
            }
        }
        val delivery = async(Dispatchers.Default) { pool.deliver(listOf(a, b), post, timeoutMs = 500) }
        eventually("the user is asked") { pool.pendingAuthRequest.value != null }
        delay(800)
        val first = pool.pendingAuthRequest.value!!
        pool.approveAuth(first)
        eventually("then about the other") { pool.pendingAuthRequest.value?.relayUrl.let { it != null && it != first.relayUrl } }
        pool.approveAuth(pool.pendingAuthRequest.value!!)
        assertEquals(setOf(a, b), delivery.await())
    }

    @Test fun `nothing before the sign-in doesn't mean there are no DMs`() = runBlocking {
        pool.setAuthSigner { _, _ -> signIn }
        pool.updateDmRelays(listOf(a))
        connected(a)
        val signingIn = CompletableDeferred<Unit>()
        pool.setAuthSigner { _, _ -> signingIn.await(); signIn }
        val socket = fake.to(a).single()
        val answers = CopyOnWriteArrayList<RelayEose>()
        val reader = launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { pool.relayEoses.collect { answers += it } }
        socket.says("""["AUTH","challenge"]""")
        pool.requestDms(myDms)
        socket.says("""["EOSE","dms"]""")
        eventually("answered") { answers.size == 1 }
        assertFalse(answers.single().complete)
        pool.requestDms(myDms)
        assertTrue(socket.requests("dms").none { "since" in it })

        fake.onMessage = { s, text -> if (text.startsWith("[\"AUTH\"")) s.says("""["OK","${signIn.id}",true,""]""") }
        signingIn.complete(Unit)
        eventually("asked again, for everything") { socket.requests("dms").size == 3 }
        assertTrue(socket.requests("dms").none { "since" in it })
        reader.cancel()
    }

    @Test fun `a request to a relay that isn't connected yet is sent once it is`() = runBlocking {
        val refused = CountDownLatch(1)
        fake.refuse = { refused.countDown(); 0 }
        pool.updateRelays(listOf(RelayConfig(a)))
        withContext(Dispatchers.IO) { refused.await() }
        pool.sendToWriteRelays("""["REQ","drafts",{}]""")
        pool.sendToAllRelays("""["REQ","votes",{}]""")
        fake.refuse = { null }
        // As when the network returns
        pool.reconnectAll()
        connected(a)
        eventually("both are sent") { fake.to(a).lastOrNull()?.run { requests("drafts").size == 1 && requests("votes").size == 1 } == true }
    }

    @Test fun `a closed subscription doesn't come back with the next connection`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        pool.sendToAll("""["REQ","x",{}]""")
        pool.sendToAll("""["CLOSE","x"]""")
        pool.sendToAll("""["REQ","dms",{}]""")
        fake.to(a).single().let { it.listener.onClosed(it, 1000, "") }
        withTimeoutOrNull(5_000) { while (fake.to(a).size < 2) delay(20) } // It retries after three
        eventually("the open one is asked for again") { fake.to(a).size == 2 && fake.to(a).last().requests("dms").size == 1 }
        assertTrue(fake.to(a).last().requests("x").isEmpty())
    }

    @Test fun `a relay that was let go forgets its requests`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        pool.sendToRelay(a, """["REQ","feed-1",{}]""")
        pool.updateRelays(emptyList())
        pool.open(a)
        connected(a)
        delay(50)
        assertTrue(fake.to(a).last().received.isEmpty())
    }

    @Test fun `only a relay the user didn't choose is dropped for what it doesn't support`() = runBlocking {
        pool.setPinnedRelays(setOf(a))
        pool.updateRelays(listOf(RelayConfig(a), RelayConfig(b)))
        connected(a, b)
        for (url in listOf(a, b)) repeat(3) { fake.to(url).single().says("""["NOTICE","unsupported message"]""") }
        eventually("the other is dropped") { !pool.isOpen(b) }
        delay(50)
        assertTrue(pool.isRelayConnected(a))
    }

    @Test fun `looking at a relay's feed never drops a DM relay`() = runBlocking {
        pool.updateDmRelays(listOf(a))
        connected(a)
        pool.disconnectTemporary(a)
        assertTrue(pool.isRelayConnected(a))
    }

    @Test fun `once there are DM relays the others stop getting DMs, until there are none again`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        pool.requestDms(myDms)
        pool.updateDmRelays(listOf(b))
        val general = fake.to(a).single()
        assertTrue("""["CLOSE","dms"]""" in general.received)
        pool.updateDmRelays(emptyList())
        assertEquals(2, general.requests("dms").size)
    }

    @Test fun `a temporary relay that brings new posts to Home is connected again`() = runBlocking {
        pool.sendToRelayOrEphemeral(a, """["REQ","feed-1",{}]""")
        pool.sendToRelayOrEphemeral(b, """["REQ","x",{}]""")
        eventually("both are asked") {
            fake.to(a).singleOrNull()?.requests("feed-1")?.size == 1 && fake.to(b).singleOrNull()?.requests("x")?.size == 1
        }
        for (url in listOf(a, b)) fake.to(url).single().let { it.listener.onClosed(it, 1000, "") }
        withTimeoutOrNull(5_000) { while (fake.to(a).size < 2) delay(20) }
        eventually("asked again") { fake.to(a).size == 2 && fake.to(a).last().requests("feed-1").size == 1 }
        assertEquals(1, fake.to(b).size)
    }

    @Test fun `a page waits for half the relays, not just the quickest`() = runBlocking {
        val subs = SubscriptionManager(pool)
        val urls = (1..4).map { "wss://r$it.example" }
        pool.updateRelays(urls.map { RelayConfig(it) })
        connected(*urls.toTypedArray())
        fun answers(url: String) = fake.to(url).single().says("""["EOSE","more"]""")
        val page = launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { subs.awaitHalf("more", asked = 4) }
        answers(urls[0])
        delay(200)
        assertTrue(page.isActive)
        answers(urls[1])
        assertNotNull(withTimeoutOrNull(1_000) { page.join() })
        // The rest get a little time, not the whole wait.
        val slow = launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { subs.awaitHalf("more", asked = 4, graceMs = 100) }
        answers(urls[0])
        assertNotNull(withTimeoutOrNull(1_000) { slow.join() })
    }

    @Test fun `an empty answer that was already on its way when signing in isn't the whole answer`() = runBlocking {
        pool.setAuthSigner { _, _ -> signIn }
        pool.setPinnedRelays(setOf(a))
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        val socket = fake.to(a).single()
        val answers = CopyOnWriteArrayList<RelayEose>()
        val reader = launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { pool.relayEoses.collect { answers += it } }
        pool.sendToAll("""["REQ","feed-1",{}]""")
        fake.onMessage = { s, text -> if (text.startsWith("[\"AUTH\"")) s.says("""["OK","${signIn.id}",true,""]""") }
        socket.says("""["AUTH","challenge"]""")
        eventually("signed in") { pool.isAuthenticated(a) }
        socket.says("""["EOSE","feed-1"]""")
        eventually("asked once more") { socket.requests("feed-1").size == 2 && answers.size == 1 }
        assertFalse(answers.single().complete)
        socket.says("""["EOSE","feed-1"]""")
        eventually("now it counts") { answers.size == 2 && answers.last().complete }
        assertEquals(2, socket.requests("feed-1").size)
        reader.cancel()
    }

    @Test fun `a message still connecting when the network changes is sent on the new connection`() = runBlocking {
        answering()
        val stuck = CountDownLatch(1)
        fake.refuse = { stuck.await(); null }
        val delivery = async(Dispatchers.Default) { pool.deliver(listOf(a), post) }
        eventually("connecting") { fake.to(a).size == 1 }
        fake.refuse = { null }
        pool.reconnectAll()
        assertEquals(setOf(a), withTimeoutOrNull(3_000) { delivery.await() })
        stuck.countDown()
    }

    // Coming back from a signer app reconnects every relay, just as an edit checks them.
    private fun lookupDuring(reconnect: () -> Unit) = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        fun isLookup(text: String) = text.startsWith("[\"REQ\",\"query-")
        val asked = async(Dispatchers.Default) { pool.query(listOf(a, b), Filter(kinds = listOf(10022)), 2_000) }
        eventually("both are asked") { listOf(a, b).all { url -> fake.to(url).any { it.received.any(::isLookup) } } }
        fake.onMessage = { socket, text -> if (isLookup(text)) socket.says("""["EOSE","${text.split('"')[3]}"]""") }
        reconnect()
        val replies = asked.await()
        assertEquals(setOf(a, b), replies.filterValues { it.complete }.keys)
    }

    @Test fun `a lookup under way when relays reconnect is asked again`() = lookupDuring { pool.reconnectAll() }

    @Test fun `a lookup under way when the network changes is asked again`() = lookupDuring { pool.forceReconnectAll() }

    @Test fun `what a relay sent before the connection was lost still counts`() = runBlocking {
        val signed = Keys.generate().let { NostrEvent.create(it.privkey, it.pubkey, 1059, "hello") }
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        fun query(text: String) = text.split('"')[3].takeIf { it.startsWith("query-") }
        val asked = async(Dispatchers.Default) { pool.query(listOf(a), Filter(kinds = listOf(1059)), 2_000) }
        eventually("asked") { fake.to(a).any { it.received.any { text -> query(text) != null } } }
        val first = fake.to(a).last()
        first.says("""["EVENT","${first.received.firstNotNullOf(::query)}",${signed.toJson()}]""")
        fake.onMessage = { socket, text -> query(text)?.let { socket.says("""["EOSE","$it"]""") } }
        delay(100)
        pool.reconnectAll()
        val reply = asked.await().getValue(a)
        assertTrue(reply.complete)
        assertEquals(listOf(signed.id), reply.events.map { it.id })
    }

    // Sending without saying who we are

    @Test fun `an unnamed event gets its own connection, which never signs in and is closed after`() = runBlocking {
        pool.updateRelays(listOf(RelayConfig(a)))
        connected(a)
        answering()
        val ours = fake.to(a).single()
        val asked = async(Dispatchers.Default) { pool.deliverUnnamed(listOf(a), post) }
        assertEquals(setOf(a), asked.await())
        val unnamed = fake.to(a).single { it !== ours }
        assertTrue(ours.received.none { it.startsWith("[\"EVENT\"") })
        assertEquals(1, unnamed.received.size)
        assertFalse(unnamed.open)
        assertTrue(ours.open)
    }

    @Test fun `an unnamed event isn't signed in for, and doesn't count where it was refused`() = runBlocking {
        val keys = Keys.generate()
        var signIns = 0
        pool.setAuthSigner { _, _ -> signIns++; NostrEvent.create(keys.privkey, keys.pubkey, 22242, "") }
        fake.onMessage = { socket, text ->
            if (text.startsWith("[\"EVENT\"")) {
                socket.says("""["AUTH","challenge"]""")
                socket.says("""["OK","${post.id}",false,"auth-required: sign in"]""")
            }
        }
        assertEquals(emptySet<String>(), pool.deliverUnnamed(listOf(a), post, timeoutMs = 500))
        assertTrue(fake.to(a).all { socket -> socket.received.none { "AUTH" in it } })
        assertEquals(0, signIns)
    }

    @Test fun `with nobody asked there's nothing to wait for`() = runBlocking {
        assertNotNull(withTimeoutOrNull(1_000) { SubscriptionManager(pool).awaitHalf("more", asked = 0) })
    }
}
