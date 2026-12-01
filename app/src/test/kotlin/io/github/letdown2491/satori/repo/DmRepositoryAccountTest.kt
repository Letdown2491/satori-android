package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.db.DmStore
import io.github.letdown2491.satori.nostr.DmMessage
import io.github.letdown2491.satori.nostr.DmReaction
import org.junit.Assert.assertEquals
import org.junit.Test

class DmRepositoryAccountTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val repo = DmRepository(pubkeyHex = a)

    private fun message(text: String) = DmMessage(text, b, text, 1, "wrap-$text", rumorId = "rumor-$text")
    private fun messages() = repo.getConversation("conv").map { it.content }

    @Test fun `messages for another account are ignored`() {
        repo.addMessage(a, message("for a"), "conv")
        assertEquals(listOf("for a"), messages())

        repo.reload(b)
        repo.addMessage(a, message("late"), "conv")
        assertEquals(emptyList<String>(), messages())
        assertEquals(0, repo.dmNotifications.value.size)

        // The late message must not be treated as already received either
        repo.addMessage(b, message("late"), "conv")
        assertEquals(listOf("late"), messages())
    }

    @Test fun `reactions and seen messages for another account are ignored`() {
        repo.reload(b)
        repo.addMessage(b, message("one"), "conv")
        repo.addReaction(a, "conv", "rumor-one", DmReaction(a, "+", 1))
        assertEquals(0, repo.getConversation("conv").single().reactions.size)
        repo.addReaction(b, "conv", "rumor-one", DmReaction(a, "+", 1))
        assertEquals(1, repo.getConversation("conv").single().reactions.size)

        repo.markGiftWrapSeen(a, "wrap-two", "two")
        repo.addMessage(b, message("two"), "conv")
        assertEquals(listOf("one", "two"), messages())
    }

    @Test fun `nothing is added while no account is active`() {
        repo.clear(clearPersisted = false)
        repo.addMessage(a, message("late"), "conv")
        assertEquals(emptyList<String>(), messages())
    }

    @Test fun `anonymous messages are shown only in that session`() {
        val anon = "c".repeat(64)
        repo.startAnonymous(anon)
        repo.addMessage(a, message("late"), "conv")
        repo.addMessage(anon, message("anonymous"), "conv")
        assertEquals(listOf("anonymous"), messages())

        repo.reload(a)
        assertEquals(emptyList<String>(), messages())
    }

    @Test fun `an anonymous session keeps the account's saved DMs`() {
        val store = MemoryDmStore()
        val anon = "c".repeat(64)
        val dms = DmRepository(pubkeyHex = a, persistence = store)
        dms.addMessage(a, message("saved"), "conv")

        dms.clear(clearPersisted = false)
        dms.startAnonymous(anon)
        dms.addMessage(anon, message("anonymous"), "conv")
        dms.clear(clearPersisted = false)
        assertEquals("The session changed saved DMs", listOf(a to "saved"), store.saved.map { it.first to it.second.content })

        assertEquals("saved", store.loadAll(a).single().second.content)
    }

    @Test fun `signing out deletes only that account's saved DMs`() {
        val store = MemoryDmStore()
        val dms = DmRepository(pubkeyHex = a, persistence = store)
        dms.addMessage(a, message("for a"), "conv")
        store.queueMessage(b, message("for b"))

        dms.clear(clearPersisted = true)
        assertEquals(listOf(b to "for b"), store.saved.map { it.first to it.second.content })
    }

    private class MemoryDmStore : DmStore {
        val saved = mutableListOf<Pair<String, DmMessage>>()
        override fun queueMessage(ownerPubkey: String, msg: DmMessage) { saved += ownerPubkey to msg }
        override fun loadAll(ownerPubkey: String) = saved.filter { it.first == ownerPubkey }.map { "conv" to it.second }
        override fun deleteAllForOwner(ownerPubkey: String) { saved.removeAll { it.first == ownerPubkey } }
        override fun deleteConversationsWithPubkey(ownerPubkey: String, pubkey: String) = error("unused")
    }
}
