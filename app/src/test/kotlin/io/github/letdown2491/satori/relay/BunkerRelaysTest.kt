package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.nostr.BunkerConnection
import io.github.letdown2491.satori.nostr.Keys
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.nostr.toHex
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class BunkerRelaysTest {
    private val client = Keys.generate()
    private val signer = Keys.generate()
    private val servers = mutableListOf<LocalRelay>()
    private val links = mutableListOf<BunkerRelays>()

    @After fun close() {
        links.forEach { it.disconnect() }
        servers.forEach { it.close() }
    }

    /** A relay on this computer. [onMessage] answers each message it gets. */
    private class LocalRelay(private val onMessage: LocalRelay.(Connection, JsonArray) -> Unit) {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val url = "ws://127.0.0.1:${server.localPort}"
        val received = CopyOnWriteArrayList<JsonArray>()
        val connections = CopyOnWriteArrayList<Connection>()
        var onConnect: (Connection) -> Unit = {}

        val types get() = received.map { it[0].jsonPrimitive.content }

        class Connection(val socket: Socket) {
            fun send(text: String) = synchronized(this) {
                val data = text.toByteArray()
                val out = socket.getOutputStream()
                out.write(0x81)
                if (data.size < 126) out.write(data.size)
                else out.write(byteArrayOf(126, (data.size shr 8).toByte(), data.size.toByte()))
                out.write(data)
                out.flush()
            }
        }

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = try { server.accept() } catch (_: Exception) { break }
                    thread(isDaemon = true) { try { serve(socket) } catch (_: Exception) { socket.close() } }
                }
            }
        }

        private fun serve(socket: Socket) {
            val input = DataInputStream(socket.getInputStream())
            var key = ""
            while (true) {
                @Suppress("DEPRECATION") val line = input.readLine()
                if (line.isNullOrEmpty()) break
                if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) key = line.substringAfter(':').trim()
            }
            val accept = MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray())
            socket.getOutputStream().write(
                ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: ${Base64.getEncoder().encodeToString(accept)}\r\n\r\n").toByteArray()
            )
            val connection = Connection(socket)
            connections += connection
            onConnect(connection)
            while (true) {
                val type = input.readUnsignedByte() and 0x0f
                var length = input.readUnsignedByte() and 0x7f
                if (length == 126) length = input.readUnsignedShort()
                val mask = ByteArray(4).also(input::readFully)
                val data = ByteArray(length).also(input::readFully)
                for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
                if (type != 1) continue
                val message = Json.parseToJsonElement(String(data)).jsonArray
                received += message
                onMessage(connection, message)
            }
        }

        fun close() {
            server.close()
            connections.forEach { it.socket.close() }
        }
    }

    private fun relay(onMessage: LocalRelay.(LocalRelay.Connection, JsonArray) -> Unit) =
        LocalRelay(onMessage).also { servers += it }

    private fun link(vararg urls: String, onEvent: (NostrEvent) -> Unit = {}) = BunkerRelays(
        BunkerConnection(signer.pubkey.toHex(), urls.toList(), client.privkey.toHex()), onEvent
    ).also { links += it }

    private fun event(from: Keys.Keypair = client, to: Keys.Keypair = signer) = NostrEvent.create(
        from.privkey, from.pubkey, 24133, "encrypted", listOf(listOf("p", to.pubkey.toHex()))
    )

    private val JsonArray.type get() = this[0].jsonPrimitive.content
    private val JsonArray.eventId get() = this[1].jsonObject.getValue("id").jsonPrimitive.content
    private val JsonArray.subId get() = this[1].jsonPrimitive.content

    private fun LocalRelay.Connection.ok(message: JsonArray, accepted: Boolean = true, text: String = "") =
        send("""["OK","${message.eventId}",$accepted,"$text"]""")

    @Test fun `it listens for replies before sending`() = runBlocking {
        val reply = event(from = signer, to = client)
        val server = relay { connection, message ->
            when (message.type) {
                "REQ" -> {
                    Thread.sleep(200)
                    assertFalse("It sent before the relay was listening", "EVENT" in types)
                    connection.send("""["EOSE","${message.subId}"]""")
                }
                "EVENT" -> {
                    connection.ok(message)
                    val subId = received.first { it.type == "REQ" }.subId
                    connection.send("""["EVENT","$subId",${reply.toJson()}]""")
                }
            }
        }
        val replies = CopyOnWriteArrayList<NostrEvent>()
        assertTrue(withTimeout(10_000) { link(server.url) { replies += it }.send(event()) })
        withTimeout(5_000) { while (replies.isEmpty()) delay(10) }

        assertEquals(reply.id, replies.single().id)
        assertEquals(listOf("REQ", "EVENT"), server.types)
        val filter = server.received[0][2].jsonObject
        assertEquals("[24133]", filter["kinds"].toString())
        assertEquals("""["${signer.pubkey.toHex()}"]""", filter["authors"].toString())
        assertEquals("""["${client.pubkey.toHex()}"]""", filter["#p"].toString())
    }

    @Test fun `it signs in to relays with the connection's own key`() = runBlocking {
        var signedIn = false
        val server = relay { connection, message ->
            when (message.type) {
                "REQ" ->
                    if (signedIn) connection.send("""["EOSE","${message.subId}"]""")
                    else connection.send("""["CLOSED","${message.subId}","auth-required: sign in first"]""")
                "AUTH" -> {
                    signedIn = true
                    connection.ok(message)
                }
                "EVENT" -> connection.ok(message, signedIn, "auth-required: sign in first")
            }
        }
        server.onConnect = { it.send("""["AUTH","the challenge"]""") }
        assertTrue(withTimeout(15_000) { link(server.url).send(event()) })

        val auth = NostrEvent.fromJson(server.received.first { it.type == "AUTH" }[1].toString())
        assertEquals(22242, auth.kind)
        assertEquals(client.pubkey.toHex(), auth.pubkey)
        assertTrue(auth.verifySignature())
        assertTrue(listOf("challenge", "the challenge") in auth.tags)
        assertTrue(listOf("relay", server.url) in auth.tags)
    }

    @Test fun `one working relay is enough, but a refusal from all of them isn't`() = runBlocking {
        fun server(accepts: Boolean) = relay { connection, message ->
            when (message.type) {
                "REQ" -> connection.send("""["EOSE","${message.subId}"]""")
                "EVENT" -> connection.ok(message, accepts, "blocked: not allowed")
            }
        }
        val refuses = server(false)
        val accepts = server(true)
        assertTrue(withTimeout(10_000) { link(refuses.url, accepts.url).send(event()) })
        assertFalse(withTimeout(10_000) { link(refuses.url).send(event()) })
    }

    @Test fun `it listens again after losing the connection`() = runBlocking {
        val server = relay { connection, message ->
            when (message.type) {
                "REQ" -> connection.send("""["EOSE","${message.subId}"]""")
                "EVENT" -> connection.ok(message)
            }
        }
        val link = link(server.url)
        assertTrue(withTimeout(10_000) { link.send(event()) })
        server.connections.single().socket.close()
        withTimeout(15_000) { while (server.types.count { it == "REQ" } < 2) delay(20) }
        assertTrue(withTimeout(10_000) { link.send(event()) })
    }

    @Test fun `it reconnects after disconnecting, but only when asked to send`() = runBlocking {
        val server = relay { connection, message ->
            when (message.type) {
                "REQ" -> connection.send("""["EOSE","${message.subId}"]""")
                "EVENT" -> connection.ok(message)
            }
        }
        val link = link(server.url)
        assertTrue(withTimeout(10_000) { link.send(event()) })
        link.disconnect()
        // Longer than the usual wait before reconnecting
        delay(4_000)
        assertEquals(1, server.connections.size)

        assertTrue(withTimeout(10_000) { link.send(event()) })
        assertEquals(2, server.connections.size)
    }
}
