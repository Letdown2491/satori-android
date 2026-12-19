package io.github.letdown2491.satori.repo

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CheckedCopyFolderTest {
    @get:Rule val tmp = TemporaryFolder()
    private var time = 1_000_000_000_000L
    private val dir by lazy { File(tmp.root, "copies") }
    private fun folder(maxFiles: Int = 100, maxBytes: Long = 1000) =
        CheckedCopyFolder(dir, maxFiles, maxBytes) { time.also { time += 10_000 } }
    private fun names() = dir.list().orEmpty().sorted()

    @Test fun `a copy is stored and found`() = runBlocking {
        val folder = folder()
        val kept = folder.keep("a.jpg", "picture".toByteArray())!!
        assertTrue(folder.has(kept))
        assertEquals("picture", File(dir, "a.jpg").readText())
        File(dir, "a.jpg").delete()
        assertFalse(folder.has(kept))
    }

    @Test fun `the least recently used goes past the file limit`() = runBlocking {
        val folder = folder(maxFiles = 2)
        for (name in listOf("a", "b", "a", "c")) folder.keep(name, ByteArray(1))
        assertEquals(listOf("a", "c"), names())
    }

    @Test fun `the oldest go past the size limit, never the new one`() = runBlocking {
        val folder = folder(maxBytes = 100)
        for (name in listOf("a", "b", "c")) folder.keep(name, ByteArray(40))
        assertEquals(listOf("b", "c"), names())
        folder.keep("big", ByteArray(500))
        assertEquals(listOf("big"), names())
    }

    @Test fun `an abandoned temporary file is cleared, one being written isn't`() = runBlocking {
        dir.mkdirs()
        File(dir, "old.part").apply { writeText("x"); setLastModified(time - 2 * 60 * 60 * 1000) }
        File(dir, "new.part").apply { writeText("x"); setLastModified(time) }
        folder().keep("a", ByteArray(1))
        assertEquals(listOf("a", "new.part"), names())
    }

    @Test fun `a name can't leave the folder`() = runBlocking {
        assertNull(folder().keep("../a", ByteArray(1)))
        assertFalse(File(tmp.root, "a").exists())
    }
}
