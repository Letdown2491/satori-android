package io.github.letdown2491.satori.repo

import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MutedThreadTest {
    private val saved = MemoryPreferences()
    private val mutes = MuteRepository(object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = saved
    })

    private fun post(id: String, kind: Int = 1, vararg tags: List<String>) =
        NostrEvent(id = id, pubkey = "author", created_at = 1, kind = kind, tags = tags.toList(), content = "", sig = "")

    @Test
    fun `a muted thread includes its first post, replies and comments`() {
        mutes.muteThread("root")
        assertTrue(mutes.isInMutedThread(post("root")))
        assertTrue(mutes.isInMutedThread(post("reply", 1, listOf("e", "root", "", "root"), listOf("e", "parent", "", "reply"))))
        assertTrue(mutes.isInMutedThread(post("comment", 1111, listOf("E", "root"), listOf("e", "parent"))))
    }

    @Test
    fun `other threads are not muted`() {
        mutes.muteThread("root")
        assertFalse(mutes.isInMutedThread(post("other")))
        assertFalse(mutes.isInMutedThread(post("reply", 1, listOf("e", "other", "", "root"))))
        assertFalse(mutes.isInMutedThread(post("mention", 1, listOf("e", "root", "", "mention"))))
    }
}
