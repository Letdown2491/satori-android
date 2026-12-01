package io.github.letdown2491.satori.nostr

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class BunkerTest {
    private val signerKey = Keys.generate()
    private val userKey = Keys.generate()
    private val signerPubkey = signerKey.pubkey.toHex()
    private val userPubkey = userKey.pubkey.toHex()
    private val relay = "wss://relay.example.com"

    private class Request(val id: String, val method: String, val params: List<String>, val from: String)

    /** A remote signer with a different key from the user's. [answer] returns a result or throws its error. */
    private inner class FakeSigner(
        var answer: suspend (Request) -> String? = { defaultAnswer(it) }
    ) {
        val requests = CopyOnWriteArrayList<Request>()
        var relays = listOf(relay)
        var online = true
        var disconnects = 0
        private lateinit var receive: (NostrEvent) -> Unit

        fun client(connection: BunkerConnection, timeout: Long = 2_000) =
            BunkerClient(connection, timeout, approvalTimeoutMs = 2_000) { _, onEvent ->
                receive = onEvent
                object : BunkerLink {
                    override suspend fun send(event: NostrEvent): Boolean {
                        if (!online) return false
                        assertTrue(event.verifySignature())
                        assertEquals(24133, event.kind)
                        assertEquals(listOf(listOf("p", signerPubkey)), event.tags)
                        val json = Json.parseToJsonElement(
                            Nip44.decrypt(event.content, sharedKey(event.pubkey))
                        ).jsonObject
                        val request = Request(
                            json.getValue("id").jsonPrimitive.content,
                            json.getValue("method").jsonPrimitive.content,
                            json.getValue("params").jsonArray.map { it.jsonPrimitive.content },
                            event.pubkey
                        )
                        requests += request
                        try {
                            answer(request)?.let { reply(request, it) }
                        } catch (e: IllegalStateException) {
                            reply(request, null, e.message)
                        }
                        return true
                    }

                    override fun useRelays(relays: List<String>) {
                        this@FakeSigner.relays = relays
                    }

                    override fun disconnect() {
                        disconnects++
                    }
                }
            }

        private fun sharedKey(peer: String) =
            Nip44.getConversationKey(signerKey.privkey, peer.hexToByteArray())

        fun reply(
            to: Request,
            result: String?,
            error: String? = null,
            id: String = to.id,
            signedBy: Keys.Keypair = signerKey,
            recipient: String = to.from,
            change: (NostrEvent) -> NostrEvent = { it }
        ) {
            val json = buildJsonObject {
                put("id", JsonPrimitive(id))
                put("result", result?.let(::JsonPrimitive) ?: JsonNull)
                if (error != null) put("error", JsonPrimitive(error))
            }
            val content = Nip44.encrypt(json.toString(), sharedKey(to.from))
            receive(
                change(
                    NostrEvent.create(
                        signedBy.privkey, signedBy.pubkey, 24133, content, listOf(listOf("p", recipient))
                    )
                )
            )
        }
    }

    private fun defaultAnswer(request: Request): String? = when (request.method) {
        "connect" -> "ack"
        "get_public_key" -> userPubkey
        "switch_relays" -> "null"
        "sign_event" -> sign(request.params[0], userKey)
        "logout" -> "ack"
        else -> error("unsupported method")
    }

    private fun sign(json: String, key: Keys.Keypair, content: String? = null): String {
        val event = Json.parseToJsonElement(json).jsonObject
        return NostrEvent.create(
            key.privkey,
            key.pubkey,
            event.getValue("kind").jsonPrimitive.content.toInt(),
            content ?: event.getValue("content").jsonPrimitive.content,
            event.getValue("tags").jsonArray.map { tag -> tag.jsonArray.map { it.jsonPrimitive.content } },
            event.getValue("created_at").jsonPrimitive.content.toLong()
        ).toJson()
    }

    private fun connection() = BunkerConnection(signerPubkey, listOf(relay), Keys.generate().privkey.toHex())

    private fun uri(secret: String? = "s3cret") = Nip46.BunkerUri(signerPubkey, listOf(relay), secret)

    private suspend inline fun <reified T : Throwable> assertFails(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw e
        }
        throw AssertionError("Expected ${T::class.simpleName}")
    }

    @Test fun `links keep their relays and secret`() {
        val link = Nip46.parseUri(
            " bunker://$signerPubkey?relay=wss%3A%2F%2Fa.example&relay=wss://b.example:8443/path&secret=a%2Bb+c%3D "
        )!!
        assertEquals(signerPubkey, link.signerPubkey)
        assertEquals(listOf("wss://a.example", "wss://b.example:8443/path"), link.relays)
        assertEquals("a+b+c=", link.secret)
        assertNull(Nip46.parseUri("bunker://$signerPubkey?relay=wss://a.example")!!.secret)
    }

    @Test fun `links that can't be used are refused`() {
        for (text in listOf(
            "bunker://$signerPubkey",
            "bunker://$signerPubkey?relay=",
            "bunker://$signerPubkey?relay=https://a.example",
            "bunker://abc?relay=wss://a.example",
            "nostrconnect://$signerPubkey?relay=wss://a.example",
            signerPubkey
        )) assertNull(text, Nip46.parseUri(text))
    }

    @Test fun `unencrypted relays are only used on private networks or Tor`() {
        val usable = listOf("ws://192.168.1.5:7777", "ws://localhost:80", "ws://100.100.1.1", "ws://abc.onion")
        val refused = listOf("ws://relay.example.com", "ws://8.8.8.8", "ws://10.example.com", "ws://172.32.0.1")
        assertEquals(usable, Nip46.usableRelays(usable + refused))
    }

    @Test fun `signing in sends app details and uses the user's key`() = runBlocking {
        val signer = FakeSigner { if (it.method == "connect") "s3cret" else defaultAnswer(it) }
        val result = BunkerClient.signIn(uri()) { signer.client(it) }

        assertEquals(userPubkey, result.userPubkey)
        assertNotEquals(signerPubkey, result.userPubkey)
        assertEquals(signerPubkey, result.connection.signerPubkey)
        assertEquals(listOf("connect", "switch_relays", "get_public_key"), signer.requests.map { it.method })
        val (remote, secret, permissions, metadata) = signer.requests[0].params
        assertEquals(signerPubkey, remote)
        assertEquals("s3cret", secret)
        assertTrue("sign_event:1," in permissions && "nip44_decrypt" in permissions)
        val details = Json.parseToJsonElement(metadata).jsonObject
        assertEquals(setOf("name", "url", "image"), details.keys)
        assertEquals("Satori", details.getValue("name").jsonPrimitive.content)
        // Each connection has its own key, and nothing that's saved includes the secret
        val saved = Json.encodeToString(BunkerConnection.serializer(), result.connection)
        assertFalse("s3cret" in saved)
        assertFalse(result.connection.clientKey in result.connection.toString())
        assertNotEquals(
            result.connection.clientKey,
            BunkerClient.signIn(uri()) { signer.client(it) }.connection.clientKey
        )
    }

    @Test fun `details keep their place when the link has no secret`() = runBlocking {
        val signer = FakeSigner()
        BunkerClient.signIn(uri(secret = null)) { signer.client(it) }
        assertEquals(4, signer.requests[0].params.size)
        assertEquals("", signer.requests[0].params[1])
    }

    @Test fun `the signer's new relays are saved and used`() = runBlocking {
        val signer = FakeSigner {
            if (it.method == "switch_relays") """["wss://new.example","http://bad.example"]""" else defaultAnswer(it)
        }
        val result = BunkerClient.signIn(uri()) { signer.client(it) }
        assertEquals(listOf("wss://new.example"), result.connection.relays)
        assertEquals(listOf("wss://new.example"), signer.relays)
    }

    @Test fun `sign-in works if the signer can't switch relays`() = runBlocking {
        val signer = FakeSigner { if (it.method == "switch_relays") error("unknown method") else defaultAnswer(it) }
        assertEquals(listOf(relay), BunkerClient.signIn(uri()) { signer.client(it) }.connection.relays)
    }

    @Test fun `sign-in fails if connect is refused or returns the wrong secret`() = runBlocking {
        val wrong = FakeSigner { if (it.method == "connect") "another secret" else defaultAnswer(it) }
        assertFails<SignerMismatchException> { BunkerClient.signIn(uri()) { wrong.client(it) } }
        val refused = FakeSigner { error("invalid secret") }
        assertFails<BunkerErrorException> { BunkerClient.signIn(uri()) { refused.client(it) } }
        for (signer in listOf(wrong, refused)) {
            assertEquals(listOf("connect"), signer.requests.map { it.method })
            assertEquals(1, signer.disconnects)
        }
    }

    @Test fun `a failed sign-in ends the connection`() = runBlocking {
        val signer = FakeSigner { if (it.method == "get_public_key") "not a key" else defaultAnswer(it) }
        assertFails<SignerMismatchException> { BunkerClient.signIn(uri()) { signer.client(it) } }
        withTimeout(2_000) { while (signer.requests.last().method != "logout") delay(10) }
    }

    @Test fun `only the signer's own reply to this request counts`() = runBlocking {
        val signer = FakeSigner { null }
        val client = signer.client(connection())
        val result = async(start = CoroutineStart.UNDISPATCHED) { client.request("ping") }
        val request = signer.requests.single()
        signer.reply(request, "fake", signedBy = Keys.generate())
        signer.reply(request, "fake", id = "another request")
        signer.reply(request, "fake", recipient = userPubkey)
        signer.reply(request, "fake") { it.copy(sig = "0".repeat(128)) }
        signer.reply(request, "fake") { it.copy(kind = 1) }
        signer.reply(request, "pong")
        assertEquals("pong", result.await())
    }

    @Test fun `an approval page is shown until the real reply arrives`() = runBlocking {
        val signer = FakeSigner { null }
        // The normal time limit is short, so this also checks that it waits longer for approval
        val client = signer.client(connection(), timeout = 50)
        val result = async(start = CoroutineStart.UNDISPATCHED) { client.request("connect") }
        val request = signer.requests.single()
        signer.reply(request, "auth_url", "https://signer.example/approve")
        assertEquals("https://signer.example/approve", BunkerApproval.url.value)
        delay(200)
        assertTrue(result.isActive)
        signer.reply(request, "ack")
        assertEquals("ack", result.await())
        assertNull(BunkerApproval.url.value)
    }

    @Test fun `only secure web pages can be opened`() = runBlocking {
        for (url in listOf("http://signer.example", "intent://x#Intent;end", "javascript:alert(1)", "https:", "file:///a")) {
            val signer = FakeSigner { null }
            val client = signer.client(connection())
            val result = async(start = CoroutineStart.UNDISPATCHED) { runCatching { client.request("connect") } }
            signer.reply(signer.requests.single(), "auth_url", url)
            assertTrue(url, result.await().exceptionOrNull() is BunkerErrorException)
            assertNull(BunkerApproval.url.value)
        }
    }

    @Test fun `being offline is different from getting no reply`() = runBlocking {
        val silent = FakeSigner { null }
        assertTrue(assertFails<SignerUnavailableException> { silent.client(connection(), 50).request("ping") }.sent)
        val offline = FakeSigner().apply { online = false }
        assertFalse(assertFails<SignerUnavailableException> { offline.client(connection()).request("ping") }.sent)
    }

    @Test fun `a reply after the request was cancelled does nothing`() = runBlocking {
        val signer = FakeSigner { null }
        val client = signer.client(connection())
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            client.request("ping")
            fail("The request was cancelled")
        }
        job.cancelAndJoin()
        signer.reply(signer.requests.single(), "pong")
    }

    private fun signer(fake: FakeSigner, onRelays: (List<String>) -> Unit = {}) =
        BunkerSigner(userPubkey, fake.client(connection()), onRelays)

    @Test fun `signed events are checked against the request`() = runBlocking {
        val tags = listOf(listOf("t", "nostr"))
        val event = signer(FakeSigner()).signEvent(1, "line one\n\"two\"", tags, 1_700_000_000)
        assertEquals("line one\n\"two\"", event.content)
        assertEquals(tags, event.tags)
        assertEquals(userPubkey, event.pubkey)

        for (answer in listOf<(String) -> String>(
            { sign(it, userKey, content = "something else") },
            { sign(it, Keys.generate()) },
            { "not an event" }
        )) {
            val fake = FakeSigner { answer(it.params[0]) }
            assertFails<SignerMismatchException> { signer(fake).signEvent(1, "hello", emptyList(), 1) }
        }
    }

    @Test fun `a refusal counts as declined, but a damaged message doesn't`() = runBlocking {
        val refuses = signer(FakeSigner { error("no") })
        assertFails<SignerRejectedException> { refuses.signEvent(1, "hello", emptyList(), 1) }
        assertFails<SignerRejectedException> { refuses.nip44Encrypt("hello", userPubkey) }

        val encrypted = Nip44.encrypt("hello", ByteArray(32) { 1 })
        val denied = signer(FakeSigner { error("Permission denied") })
        assertFails<SignerRejectedException> { denied.nip44Decrypt(encrypted, signerPubkey) }
        val damaged = signer(FakeSigner { error("invalid MAC") })
        assertFails<BunkerErrorException> { damaged.nip44Decrypt(encrypted, signerPubkey) }
        Unit
    }

    @Test fun `later relay changes are saved`() = runBlocking {
        val fake = FakeSigner {
            if (it.method == "switch_relays") """["wss://new.example"]""" else defaultAnswer(it)
        }
        val saved = CopyOnWriteArrayList<List<String>>()
        val signer = signer(fake) { saved += it }
        repeat(2) { signer.signEvent(1, "hello", emptyList(), 1) }
        withTimeout(2_000) { while (saved.isEmpty()) delay(10) }
        assertEquals(listOf(listOf("wss://new.example")), saved)
        assertEquals(1, fake.requests.count { it.method == "switch_relays" })
    }
}
