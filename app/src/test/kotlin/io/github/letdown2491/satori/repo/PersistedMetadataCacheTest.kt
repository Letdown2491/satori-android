package io.github.letdown2491.satori.repo

import android.content.SharedPreferences
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class PersistedMetadataCacheTest {
    private fun newCache(prefs: SharedPreferences, capacity: Int = 2000) = PersistedMetadataCache<String>(
        prefs, "m_", { it }, { it }, { }, capacity
    )

    @Test
    fun flushCommitsDirtyRecordsToPrefs() = runBlocking {
        val prefs = FakePrefs()
        val cache = newCache(prefs)
        assertTrue(cache.update("a", "value-a", 1L))
        assertEquals("value-a", cache.get("a"))
        withTimeout(2_000) { cache.flush() }
        assertEquals("value-a", prefs.values["m_a"])
        assertEquals(1L, prefs.values["m_ts_a"])
        cache.shutdown()
    }

    @Test
    fun staleTimestampsAreRejected() = runBlocking {
        val prefs = FakePrefs()
        val cache = newCache(prefs)
        assertTrue(cache.update("a", "v1", 10))
        assertFalse(cache.update("a", "v2", 10))
        assertFalse(cache.update("a", "v3", 9))
        assertTrue(cache.update("a", "v4", 11))
        assertEquals("v4", cache.get("a"))
        cache.shutdown()
    }

    @Test
    fun valuesSurviveMemoryEvictionAfterFlush() = runBlocking {
        val prefs = FakePrefs()
        val cache = newCache(prefs, capacity = 2)
        cache.update("a", "v-a", 1)
        cache.update("b", "v-b", 1)
        cache.update("c", "v-c", 1)
        withTimeout(2_000) { cache.flush() }
        cache.clearMemory()
        assertEquals("v-a", cache.get("a"))
        cache.shutdown()
    }

    @Test
    fun shutdownDrainsPendingWrites() = runBlocking {
        val prefs = FakePrefs()
        val cache = newCache(prefs)
        cache.update("a", "value-a", 5)
        withTimeout(2_000) { cache.shutdown() }
        assertEquals("value-a", prefs.values["m_a"])
        assertEquals(5L, prefs.values["m_ts_a"])
    }

    @Test
    fun updateAfterCloseIsRejected() = runBlocking {
        val prefs = FakePrefs()
        val cache = newCache(prefs)
        withTimeout(2_000) { cache.shutdown() }
        val thrown = assertThrows(IllegalStateException::class.java) { cache.update("a", "v", 1) }
        assertEquals("Metadata cache is closed", thrown.message)
    }
}
