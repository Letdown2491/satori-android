package io.github.letdown2491.satori.db

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupPersistenceTest {
    private fun msg(id: String, room: String = "me|wss://r|g") = GroupMessageEntity(eventId = id, roomKey = room)

    @Test
    fun savesOnlyMessagesNotSavedYet() {
        val batch = listOf(msg("a"), msg("b"), msg("c"))
        assertEquals(listOf("b", "c"), GroupPersistence.newMessagesOnly(batch, setOf("a")).map { it.eventId })
    }

    @Test
    fun aMessageSentTwiceInOneBatchIsSavedOnce() {
        val batch = listOf(msg("a"), msg("a"), msg("b"))
        assertEquals(listOf("a", "b"), GroupPersistence.newMessagesOnly(batch, emptySet()).map { it.eventId })
    }

    @Test
    fun aBatchOfOnlySavedMessagesSavesNothing() {
        assertEquals(emptyList<GroupMessageEntity>(), GroupPersistence.newMessagesOnly(listOf(msg("a")), setOf("a")))
    }
}
