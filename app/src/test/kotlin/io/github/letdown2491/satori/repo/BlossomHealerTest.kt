package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.BlossomAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding a picture from a dead Blossom server on the poster's other servers (#82, NIP-B7). */
class BlossomHealerTest {
    private val hash = "b1674191a88ec5cdd733e4240a81803105dc412d6c6708d53ab94fc248f4f553"
    private val dead = "https://dead.example/$hash.jpg"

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

    @Test fun `a copy counts only when it hashes to the address`() = runBlocking {
        val tried = mutableListOf<String>()
        val healer = BlossomHealer(
            serversOf = { listOf("https://liar.example", "https://good.example") },
            hashOf = { url -> tried += url; if ("good" in url) hash else "0".repeat(64) }
        )
        assertEquals("https://good.example/$hash.jpg", healer.heal(dead, "author"))
        assertEquals(listOf("https://liar.example/$hash.jpg", "https://good.example/$hash.jpg"), tried)
        // Found once, then remembered.
        assertEquals("https://good.example/$hash.jpg", healer.heal(dead, "author"))
        assertEquals(2, tried.size)
    }

    @Test fun `a link that isn't a hash isn't looked for`() = runBlocking {
        var asked = false
        val healer = BlossomHealer(serversOf = { asked = true; listOf("https://a.example") }, hashOf = { hash })
        assertNull(healer.heal("https://x.example/photo.jpg", "author"))
        assertTrue(!asked)
    }

    @Test fun `a miss isn't tried again for a while`() = runBlocking {
        var lookups = 0
        val healer = BlossomHealer(serversOf = { lookups++; listOf("https://a.example") }, hashOf = { null })
        assertNull(healer.heal(dead, "author"))
        assertNull(healer.heal(dead, "author"))
        assertEquals(1, lookups)
    }
}
