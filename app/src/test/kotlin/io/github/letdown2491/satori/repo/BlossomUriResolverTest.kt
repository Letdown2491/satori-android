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

    private var clock = 0L
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)

    private fun resolver(
        servers: List<String> = listOf("https://one.example"),
        fetch: suspend (String) -> ByteArray? = { picture },
        stillKept: (String) -> Boolean = { true },
        authors: suspend (String) -> List<String> = { emptyList() },
        plays: suspend (String) -> Boolean = { false },
    ) = BlossomUriResolver(CheckedCopies(fetch, keep, stillKept), authors, plays, { clock }, { servers })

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

    @Test fun `an author's server has what the link's own server lost`() = runBlocking {
        val tried = mutableListOf<String>()
        val r = resolver(
            servers = listOf("https://mine.example"),
            fetch = { url -> tried += url; if ("alice" in url) picture else null },
            authors = { if (it == alice) listOf("http://plain.example", "https://alice.example/") else emptyList() },
        )
        assertEquals("file:///copies/$hash.jpg", r.resolve("blossom:$hash.jpg?xs=gone.example&as=$alice"))
        assertEquals(listOf("https://gone.example/$hash", "https://alice.example/$hash"), tried)
    }

    @Test fun `authors aren't looked up while the link's own server works`() = runBlocking {
        var lookups = 0
        val r = resolver(authors = { lookups++; emptyList() })
        r.resolve("blossom:$hash.jpg?xs=one.example&as=$alice")
        assertEquals(0, lookups)
    }

    @Test fun `a link can't make us try many authors or many of their servers`() = runBlocking {
        val asked = mutableListOf<String>()
        val tried = mutableListOf<String>()
        val r = resolver(
            servers = emptyList(),
            fetch = { url -> tried += url; null },
            authors = { who -> asked += who; (1..if (who == alice) 3 else 50).map { "https://${who[0]}$it.example" } },
        )
        assertNull(r.resolve("blossom:$hash?as=$alice&as=$alice&as=$bob&as=${"c".repeat(64)}"))
        assertEquals(listOf(alice, bob), asked)
        assertEquals(listOf("a1", "a2", "a3", "b1", "b2").map { "https://$it.example/$hash" }, tried)
    }

    @Test fun `a video plays from the first server that has it`() = runBlocking {
        val asked = mutableListOf<String>()
        var up = true
        val r = resolver(
            servers = listOf("https://mine.example"),
            plays = { url -> asked += url; up && "mine" in url },
        )
        val link = "blossom:$hash.mp4?xs=gone.example"
        assertEquals("https://mine.example/$hash", r.stream(link))
        // Seeking asks again and again, and mustn't search each time.
        assertEquals("https://mine.example/$hash", r.stream(link))
        assertEquals(listOf("https://gone.example/$hash", "https://mine.example/$hash"), asked)
        assertTrue(kept.isEmpty())
        // Later it's looked for again, and a miss isn't remembered for long.
        up = false
        clock += 31 * 60 * 1000L
        assertNull(r.stream(link))
        up = true
        assertNull(r.stream(link))
        clock += 61 * 1000L
        assertEquals("https://mine.example/$hash", r.stream(link))
        assertNull(r.stream("https://x.example/a.mp4"))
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

    @Test fun `a server that stops working is passed over`() = runBlocking {
        val r = resolver(servers = listOf("https://one.example", "https://two.example"), plays = { true })
        val link = "blossom:$hash.mp4"
        val first = r.stream(link)!!
        assertEquals("https://one.example/$hash", first)
        r.failed(link, first)
        assertEquals("https://two.example/$hash", r.stream(link))
        r.failed(link, "https://two.example/$hash")
        assertNull(r.stream(link))
    }

    @Test fun `two players asking for one link search once`() = runBlocking {
        var asked = 0
        val gate = CompletableDeferred<Unit>()
        val r = resolver(plays = { asked++; gate.await(); true })
        val both = listOf(async { r.stream("blossom:$hash.mp4") }, async { r.stream("blossom:$hash.mp4") })
        yield()
        gate.complete(Unit)
        assertEquals(listOf("https://one.example/$hash"), both.map { it.await() }.distinct())
        assertEquals(1, asked)
    }

    @Test fun `servers that keep sending something else can't use up a data plan`() = runBlocking {
        var fetches = 0
        val r = resolver(fetch = { if ("s1." in it) null else { fetches++; BlossomDownloader.TOO_LARGE } })
        assertNull(r.resolve("blossom:$hash?" + (1..5).joinToString("&") { "xs=s$it.example" }))
        assertEquals(3, fetches)
    }

    @Test fun `a server passed over for one try is used again next time`() = runBlocking {
        val r = resolver(servers = listOf("https://one.example", "https://two.example"), plays = { true })
        val link = "blossom:$hash.mp4"
        assertEquals("https://two.example/$hash", r.stream(link, except = setOf("https://one.example/$hash")))
        val only = resolver(servers = listOf("https://one.example"), plays = { true })
        assertNull(only.stream(link, except = setOf("https://one.example/$hash")))
        assertEquals("https://one.example/$hash", only.stream(link))
    }
}
