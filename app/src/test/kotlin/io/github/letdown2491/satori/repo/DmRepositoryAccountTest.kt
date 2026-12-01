package io.github.letdown2491.satori.repo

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
}
