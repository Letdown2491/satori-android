package io.github.letdown2491.satori.repo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletedEventsRepositoryTest {
    private val files = mutableMapOf<String, FakePrefs>()
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val repo = DeletedEventsRepository({ name -> files.getOrPut(name) { FakePrefs() } }, a)

    @Test
    fun `switching to another account and back keeps the list`() {
        repo.markDeleted("post")
        repo.reload(b)
        assertFalse(repo.isDeleted("post"))
        repo.reload(a)
        assertTrue(repo.isDeleted("post"))
    }

    @Test
    fun `reloading the same account keeps the list`() {
        repo.markDeletedAddress(30024, a, "draft")
        repo.reload(a)
        assertTrue(repo.isAddressDeleted(30024, a, "draft"))
    }

    @Test
    fun `anonymous mode doesn't erase the account's list`() {
        repo.markDeleted("post")
        repo.reload(null)
        assertFalse(repo.isDeleted("post"))
        repo.reload(a)
        assertTrue(repo.isDeleted("post"))
    }

    @Test
    fun `a new repository reads the saved list`() {
        repo.markDeleted("post")
        val reopened = DeletedEventsRepository({ name -> files.getOrPut(name) { FakePrefs() } }, a)
        assertTrue(reopened.isDeleted("post"))
    }

    @Test
    fun `clearing without deleting data keeps the saved list`() {
        repo.markDeleted("post")
        repo.clear()
        repo.reload(a)
        assertTrue(repo.isDeleted("post"))
    }

    @Test
    fun `clearing the account's data erases the saved list`() {
        repo.markDeleted("post")
        repo.clear(clearPersisted = true)
        repo.reload(a)
        assertFalse(repo.isDeleted("post"))
    }
}
