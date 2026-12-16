package io.github.letdown2491.satori.repo

import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustGraphTest {
    private val files = mutableMapOf<String, MemoryPreferences>()
    private val context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            files.getOrPut(name) { MemoryPreferences() }
    }

    /** Loads the saved graph straight away, so tests needn't wait for a thread. */
    private fun graph() = TrustGraph(context, "me") { it.run() }

    private val follows = (1..12).map { "f$it" }.toSet()

    /** Every follow follows "popular"; three follow "niche". */
    private val lists = follows.associateWith { f ->
        listOf("popular", "me", "f1") + if (f in setOf("f1", "f2", "f3")) listOf("niche") else emptyList()
    }

    private fun build(lists: Map<String, List<String>> = this.lists, isMuted: (String) -> Boolean = { false }) =
        TrustGraph.build("me", follows, lists.mapValues { it.value.asSequence() }, isMuted, nowSecs = 1_000)

    @Test
    fun `ten shared follows put someone in your network`() {
        val graph = graph().apply { save(build()) }
        assertEquals(Trust.NETWORK, graph.placeOf("popular"))
        assertEquals(Trust.OUTSIDE, graph.placeOf("niche"))
        assertEquals(Trust.OUTSIDE, graph.placeOf("a-fresh-bot-key"))
    }

    @Test
    fun `you and your follows are never in the qualified set`() {
        val built = build()
        assertFalse("me" in built.qualified)
        assertFalse("f1" in built.qualified)
    }

    @Test
    fun `too few lists found says nothing about strangers`() {
        val graph = graph().apply { save(build(lists.entries.take(5).associate { it.toPair() })) }
        assertFalse(graph.built!!.decisive)
        assertEquals(Trust.UNKNOWN, graph.placeOf("a-fresh-bot-key"))
    }

    @Test
    fun `no graph says nothing`() {
        assertEquals(Trust.UNKNOWN, graph().placeOf("anyone"))
    }

    @Test
    fun `muted people never qualify`() {
        assertFalse("popular" in build(isMuted = { it == "popular" }).qualified)
    }

    @Test
    fun `lists from people you don't follow are ignored`() {
        val stranger = (1..20).associate { "stranger$it" to listOf("niche") }
        assertFalse("niche" in build(lists + stranger).qualified)
    }

    @Test
    fun `too many follows turns the graph off`() {
        val many = (1..TrustGraph.MAX_FOLLOWS + 1).map { "f$it" }.toSet()
        val built = TrustGraph.build("me", many, emptyMap<String, Sequence<String>>(), { false }, 1_000)
        val graph = graph().apply { save(built) }
        assertEquals(Trust.UNKNOWN, graph.placeOf("anyone"))
    }

    @Test
    fun `a save bumps the version, so open threads fold again`() {
        val graph = graph()
        val before = graph.version.value
        graph.save(build())
        assertTrue(graph.version.value > before)
    }

    @Test
    fun `it builds again after a week or when follows change`() {
        val graph = graph().apply { save(build()) }
        assertFalse(graph.needsBuilding(follows, 1_000 + 60))
        assertTrue(graph.needsBuilding(follows, 1_000 + TrustGraph.REBUILD_AFTER_SECS))
        assertTrue(graph.needsBuilding(follows - "f1" - "f2", 1_000 + 60))
    }

    @Test
    fun `it is kept per account`() {
        graph().save(build())
        val reopened = graph()
        assertEquals(Trust.NETWORK, reopened.placeOf("popular"))
        reopened.reload("someone-else")
        assertEquals(Trust.UNKNOWN, reopened.placeOf("popular"))
    }

    @Test
    fun `a graph too thin to judge anyone is tried again soon`() {
        val thin = build(lists.entries.take(5).associate { it.toPair() })
        val graph = graph().apply { save(thin) }
        assertFalse(graph.needsBuilding(follows, 1_000 + 60))
        assertTrue(graph.needsBuilding(follows, 1_000 + TrustGraph.RETRY_THIN_AFTER_SECS))
    }
}
