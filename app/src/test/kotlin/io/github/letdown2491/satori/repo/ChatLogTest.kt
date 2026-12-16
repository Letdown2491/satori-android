package io.github.letdown2491.satori.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLogTest {
    private data class M(val id: String, val at: Long)

    private fun MutableList<M>.put(id: String, at: Long, max: Int = 3) = ChatLog.insert(this, M(id, at), max) { it.at }

    @Test fun `messages go in by time without sorting`() {
        val chat = mutableListOf<M>()
        chat.put("b", 20); chat.put("a", 10); chat.put("c", 30)
        assertEquals(listOf("a", "b", "c"), chat.map { it.id })
    }

    @Test fun `messages with the same time keep the order they came in`() {
        val chat = mutableListOf<M>()
        chat.put("a", 10); chat.put("b", 10)
        assertEquals(listOf("a", "b"), chat.map { it.id })
    }

    @Test fun `past the limit the oldest go`() {
        val chat = mutableListOf<M>()
        chat.put("a", 10); chat.put("b", 20); chat.put("c", 30)
        val dropped = chat.put("d", 40)
        assertEquals(listOf("b", "c", "d"), chat.map { it.id })
        assertEquals(listOf("a"), dropped.map { it.id })
    }

    @Test fun `a message older than a full chat isn't added`() {
        val chat = mutableListOf<M>()
        chat.put("b", 20); chat.put("c", 30); chat.put("d", 40)
        val dropped = chat.put("a", 10)
        assertEquals(listOf("b", "c", "d"), chat.map { it.id })
        assertEquals(listOf("a"), dropped.map { it.id })
    }

    @Test fun `a late message within the limit goes in its place`() {
        val chat = mutableListOf<M>()
        chat.put("a", 10); chat.put("c", 30); chat.put("d", 40)
        val dropped = chat.put("b", 20)
        assertEquals(listOf("b", "c", "d"), chat.map { it.id })
        assertEquals(listOf("a"), dropped.map { it.id })
        assertTrue(chat.zipWithNext().all { (x, y) -> x.at <= y.at })
    }
}
