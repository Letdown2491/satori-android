package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.Blossom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Resolving a `blossom:` link to the bytes that were checked (#83). */
class BlossomUriResolverTest {
    private val picture = "a picture".toByteArray()
    private val hash = Blossom.sha256Hex(picture)
    private val kept = mutableMapOf<String, ByteArray>()
    private val keep: suspend (String, ByteArray) -> String? = { name, bytes ->
        kept[name] = bytes
        "file:///copies/$name"
    }

    private fun resolver(
        servers: List<String> = listOf("https://one.example"),
        fetch: suspend (String) -> ByteArray? = { picture },
        stillKept: (String) -> Boolean = { true },
    ) = BlossomUriResolver(CheckedCopies(fetch, keep, stillKept), accountServers = { servers })

    @Test fun `a blossom link resolves to the checked bytes, not the server URL`() = runBlocking {
        assertEquals("file:///copies/$hash.jpg", resolver().resolve("blossom:$hash.jpg?xs=one.example"))
        assertTrue(picture.contentEquals(kept["$hash.jpg"]))
    }

    @Test fun `a server sending the wrong bytes is rejected and the next is tried`() = runBlocking {
        val tried = mutableListOf<String>()
        val r = resolver(
            servers = listOf("https://liar.example", "https://good.example"),
            fetch = { url -> tried += url; if ("good" in url) picture else "another picture".toByteArray() },
        )
        assertEquals("file:///copies/$hash.jpg", r.resolve("blossom:$hash.jpg"))
        assertEquals(listOf("https://liar.example/$hash", "https://good.example/$hash"), tried)
    }

    @Test fun `a resolution is remembered and a miss isn't retried`() = runBlocking {
        var fetches = 0
        val r = resolver(fetch = { fetches++; picture })
        val uri = "blossom:$hash"
        r.resolve(uri)
        r.resolve(uri)
        assertEquals(1, fetches)

        var misses = 0
        val r2 = resolver(fetch = { misses++; null })
        r2.resolve(uri)
        r2.resolve(uri)
        assertEquals(1, misses)
    }

    @Test fun `a kept copy Android cleared away is looked for again`() = runBlocking {
        var there = true
        var fetches = 0
        val r = resolver(fetch = { fetches++; picture }, stillKept = { there })
        val uri = "blossom:$hash.jpg"
        assertEquals("file:///copies/$hash.jpg", r.resolve(uri))
        there = false
        assertEquals("file:///copies/$hash.jpg", r.resolve(uri))
        assertEquals(2, fetches)
    }

    @Test fun `the account's servers are tried when the link names none`() = runBlocking {
        val tried = mutableListOf<String>()
        val r = resolver(servers = listOf("https://mine.example"), fetch = { url -> tried += url; picture })
        assertEquals("file:///copies/$hash.jpg", r.resolve("blossom:$hash.jpg"))
        assertEquals(listOf("https://mine.example/$hash"), tried)
    }

    @Test fun `a link naming many servers only has the first few tried`() = runBlocking {
        val tried = mutableListOf<String>()
        val r = resolver(servers = listOf("https://mine.example"), fetch = { url -> tried += url; null })
        assertNull(r.resolve("blossom:$hash?" + (1..50).joinToString("&") { "xs=s$it.example" }))
        assertEquals((1..5).map { "https://s$it.example/$hash" } + "https://mine.example/$hash", tried)
    }

    @Test fun `the same link asked for twice at once is downloaded once`() = runBlocking {
        var fetches = 0
        val gate = CompletableDeferred<Unit>()
        val r = resolver(fetch = { fetches++; gate.await(); picture })
        val first = async { r.resolve("blossom:$hash.jpg") }
        val second = async { r.resolve("blossom:$hash.jpg") }
        yield()
        gate.complete(Unit)
        assertEquals("file:///copies/$hash.jpg", first.await())
        assertEquals("file:///copies/$hash.jpg", second.await())
        assertEquals(1, fetches)
    }

    @Test fun `something that isn't a blossom link resolves to nothing`() = runBlocking {
        var fetches = 0
        val r = resolver(fetch = { fetches++; picture })
        assertNull(r.resolve("https://x.example/photo.jpg"))
        assertNull(r.resolve("blossom:not-a-hash"))
        assertEquals(0, fetches)
    }
}
