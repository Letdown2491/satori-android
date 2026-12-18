package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.BlossomAddress
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding a picture from a dead Blossom server on the poster's other servers (#82, NIP-B7). */
class BlossomHealerTest {
    // The picture's bytes and their real SHA-256, so the check is the real one.
    private val picture = "a picture".toByteArray()
    private val hash = io.github.letdown2491.satori.nostr.Blossom.sha256Hex(picture)
    private val kept = mutableMapOf<String, ByteArray>()
    private val keep: suspend (String, ByteArray) -> String? = { name, bytes -> kept[name] = bytes; "file:///copies/$name" }
    private val dead = "https://dead.example/$hash.jpg"

    private fun healer(
        serversOf: suspend (String) -> List<String>,
        download: suspend (String) -> ByteArray?,
        keep: suspend (String, ByteArray) -> String?,
        stillKept: (String) -> Boolean = { true },
    ) = BlossomHealer(serversOf, CheckedCopies(download, keep, stillKept))

    @Test fun `only a link whose last part is a hash is a Blossom address`() {
        assertEquals(hash to ".jpg", BlossomAddress.target(dead))
        assertEquals(hash to "", BlossomAddress.target("https://cdn.example/media/$hash"))
        assertEquals(hash to ".png", BlossomAddress.target("https://x.example/${hash.uppercase()}.PNG"))
        assertNull(BlossomAddress.target("https://x.example/photo.jpg"))
        assertNull(BlossomAddress.target("https://x.example/${hash.dropLast(1)}.jpg"))
        assertNull(BlossomAddress.target("https://x.example/$hash.j-pg"))
        assertNull(BlossomAddress.target("https://x.example/$hash/"))
        assertNull(BlossomAddress.target("not a url"))
    }

    @Test fun `alternates keep the server order, leave out the dead link, and stop at five`() {
        val servers = listOf(
            "https://one.example/", "https://dead.example", "http://plain.example", "https://two.example",
            "https://one.example", "https://3.example", "https://4.example", "https://5.example", "https://6.example"
        )
        assertEquals(
            listOf(
                "https://one.example/$hash.jpg", "https://two.example/$hash.jpg", "https://3.example/$hash.jpg",
                "https://4.example/$hash.jpg", "https://5.example/$hash.jpg"
            ),
            BlossomAddress.alternates(dead, servers)
        )
        assertTrue(BlossomAddress.alternates("https://x.example/photo.jpg", servers).isEmpty())
    }

    @Test fun `a copy counts only when it hashes to the address, and those bytes are shown`() = runBlocking {
        val tried = mutableListOf<String>()
        val healer = healer(
            serversOf = { listOf("https://liar.example", "https://good.example") },
            download = { url -> tried += url; if ("good" in url) picture else "another picture".toByteArray() },
            keep = keep
        )
        assertEquals("file:///copies/$hash.jpg", healer.heal(dead, "author"))
        assertEquals(listOf("https://liar.example/$hash.jpg", "https://good.example/$hash.jpg"), tried)
        assertTrue(picture.contentEquals(kept["$hash.jpg"]))
        // Found once, then remembered.
        assertEquals("file:///copies/$hash.jpg", healer.heal(dead, "author"))
        assertEquals(2, tried.size)
    }

    @Test fun `a link that isn't a hash isn't looked for`() = runBlocking {
        var asked = false
        val healer = healer(serversOf = { asked = true; listOf("https://a.example") }, download = { picture }, keep = keep)
        assertNull(healer.heal("https://x.example/photo.jpg", "author"))
        assertTrue(!asked)
    }

    @Test fun `a miss isn't tried again for a while`() = runBlocking {
        var lookups = 0
        val healer = healer(serversOf = { lookups++; listOf("https://a.example") }, download = { null }, keep = keep)
        assertNull(healer.heal(dead, "author"))
        assertNull(healer.heal(dead, "author"))
        assertEquals(1, lookups)
    }

    @Test fun `the same picture failing twice at once is looked for once`() = runBlocking {
        var downloads = 0
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val healer = healer(
            serversOf = { listOf("https://good.example") },
            download = { downloads++; gate.await(); picture },
            keep = keep
        )
        val first = async { healer.heal(dead, "author") }
        val second = async { healer.heal(dead, "author") }
        kotlinx.coroutines.yield()
        gate.complete(Unit)
        assertEquals("file:///copies/$hash.jpg", first.await())
        assertEquals("file:///copies/$hash.jpg", second.await())
        assertEquals(1, downloads)
    }

    @Test fun `a copy Android cleared away is looked for again`() = runBlocking {
        var downloads = 0
        var there = true
        val healer = healer(
            serversOf = { listOf("https://good.example") },
            download = { downloads++; picture },
            keep = keep,
            stillKept = { there }
        )
        healer.heal(dead, "author")
        there = false
        assertEquals("file:///copies/$hash.jpg", healer.heal(dead, "author"))
        assertEquals(2, downloads)
    }

    @Test fun `when the one searching is cancelled, the others look again`() = runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var downloads = 0
        val healer = healer(
            serversOf = { listOf("https://good.example") },
            download = { downloads++; if (downloads == 1) gate.await(); picture },
            keep = keep
        )
        val first = async { healer.heal(dead, "author") }
        kotlinx.coroutines.yield()
        val second = async { healer.heal(dead, "author") }
        kotlinx.coroutines.yield()
        first.cancel()
        assertEquals("file:///copies/$hash.jpg", second.await())
    }
}
