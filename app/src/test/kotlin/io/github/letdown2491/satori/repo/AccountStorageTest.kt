package io.github.letdown2491.satori.repo

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.letdown2491.satori.nostr.Nip51
import io.github.letdown2491.satori.nostr.NostrEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountStorageTest {
    private val account = "a".repeat(64)
    private val anon = "c".repeat(64)
    private val friend = "d".repeat(64)
    private val stranger = "e".repeat(64)

    /** Stands in for the files on the phone. */
    private val files = mutableMapOf<String, MemoryPreferences>()
    private val storage = AccountStorage(object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            files.getOrPut(name) { MemoryPreferences() }
    })

    private fun saved() = files.mapValues { it.value.all.toMap() }

    private fun list(author: String, kind: Int, person: String, time: Long) =
        NostrEvent.createUnsigned(author, kind, "", listOf(listOf("p", person)), time)

    @Test fun `an anonymous session keeps the account's follows and mutes`() {
        val contacts = ContactRepository(storage, account)
        val mutes = MuteRepository(storage, account)
        contacts.updateFromEvent(list(account, 3, friend, 100))
        mutes.loadFromEvent(list(account, Nip51.KIND_MUTE_LIST, friend, 100), emptyList())
        val before = saved()

        contacts.clear(clearPersisted = false)
        mutes.clear(clearPersisted = false)
        storage.startTemporary()
        contacts.reload(null)
        mutes.reload(null)
        assertFalse(contacts.isFollowing(friend))
        assertFalse(mutes.isBlocked(friend))

        // These are newer than the account's lists, so they used to replace them for good
        contacts.updateFromEvent(list(anon, 3, stranger, 200))
        mutes.loadFromEvent(list(anon, Nip51.KIND_MUTE_LIST, stranger, 200), emptyList())
        assertTrue(contacts.isFollowing(stranger))
        assertEquals("The session changed saved data", before, saved())

        storage.stopTemporary()
        contacts.reload(account)
        mutes.reload(account)
        assertTrue(contacts.isFollowing(friend))
        assertFalse(contacts.isFollowing(stranger))
        assertTrue(mutes.isBlocked(friend))
        assertFalse(mutes.isBlocked(stranger))
    }

    @Test fun `an anonymous session keeps the account's DM settings`() {
        val name = "satori_dm_$account"
        storage.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putLong("last_read_dm", 5).apply()
        val before = saved()
        val dms = DmRepository(storage, account)

        dms.clear(clearPersisted = false)
        storage.startTemporary()
        dms.startAnonymous(anon)
        storage.stopTemporary()
        assertEquals(before, saved())
    }

    @Test fun `signing out after an anonymous session clears the account's data`() {
        val contacts = ContactRepository(storage, account)
        contacts.updateFromEvent(list(account, 3, friend, 100))
        storage.startTemporary()
        contacts.reload(null)

        storage.stopTemporary()
        contacts.reload(account)
        contacts.clear(clearPersisted = true)
        assertTrue(saved().values.all { it.isEmpty() })
    }

    @Test fun `each session starts empty`() {
        fun open() = storage.getSharedPreferences("list", Context.MODE_PRIVATE)
        storage.startTemporary()
        open().edit().putString("key", "first session").apply()
        assertEquals("first session", open().getString("key", null))
        storage.stopTemporary()
        storage.startTemporary()
        assertFalse(open().contains("key"))
    }

    @Test fun `temporary preferences work like saved ones`() {
        val prefs = MemoryPreferences()
        val original = mutableSetOf("one")
        prefs.edit().putStringSet("set", original).putBoolean("on", true).putString("text", "a").apply()
        original += "two"
        assertEquals(setOf("one"), prefs.getStringSet("set", null))
        assertTrue(prefs.getBoolean("on", false))

        prefs.edit().remove("text").apply()
        assertEquals("missing", prefs.getString("text", "missing"))
        prefs.edit().putLong("number", 1).clear().apply()
        assertEquals(setOf("number"), prefs.all.keys)
    }
}
