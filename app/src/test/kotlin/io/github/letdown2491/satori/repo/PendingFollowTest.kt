package io.github.letdown2491.satori.repo

import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingFollowTest {
    private val saved = MemoryPreferences()
    private val context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = saved
    }
    private val contacts = ContactRepository(context, "me")

    private fun followList(createdAt: Long, vararg pubkeys: String) = NostrEvent(
        id = "list$createdAt", pubkey = "me", created_at = createdAt, kind = 3,
        tags = pubkeys.map { listOf("p", it) }, content = "", sig = ""
    )

    @Test
    fun `a follow shows straight away and stays once it is published`() {
        contacts.updateFromEvent(followList(1, "alice"))
        val token = contacts.showPending(setOf("bob"), following = true)
        assertTrue(contacts.isFollowing("bob"))
        assertEquals(listOf("alice", "bob"), contacts.followList.value.map { it.pubkey })

        contacts.updateFromEvent(followList(2, "alice", "bob"))
        contacts.settle(token)
        assertTrue(contacts.isFollowing("bob"))
    }

    @Test
    fun `a failed save goes back to the published list`() {
        contacts.updateFromEvent(followList(1, "alice"))
        val token = contacts.showPending(setOf("alice"), following = false)
        assertFalse(contacts.isFollowing("alice"))
        contacts.settle(token)
        assertTrue(contacts.isFollowing("alice"))
    }

    @Test
    fun `a later change to the same account stays pending`() {
        contacts.updateFromEvent(followList(1))
        val follow = contacts.showPending(setOf("bob"), following = true)
        contacts.showPending(setOf("bob"), following = false)
        contacts.settle(follow)
        assertFalse(contacts.isFollowing("bob"))
    }

    @Test
    fun `pending changes are not saved on the phone`() {
        contacts.updateFromEvent(followList(1, "alice"))
        contacts.showPending(setOf("bob"), following = true)
        val reloaded = ContactRepository(context, "me")
        assertFalse(reloaded.isFollowing("bob"))
        assertTrue(reloaded.isFollowing("alice"))
    }
}
