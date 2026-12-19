package io.github.letdown2491.satori.repo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Where [CheckedCopies] keeps pictures whose hash was checked (#82, #83): [dir], in the cache
 * folder Android may clear. The least recently used go once there are more than [maxFiles] or
 * they pass [maxBytes] together.
 */
class CheckedCopyFolder(
    private val dir: File,
    private val maxFiles: Int = 100,
    private val maxBytes: Long = 200L * 1024 * 1024,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Stores [bytes] as [name], its hash and extension, and returns what to load, or null. */
    suspend fun keep(name: String, bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        runCatching {
            dir.mkdirs()
            val file = File(dir, name)
            if (file.parentFile != dir) return@runCatching null
            if (file.exists()) {
                file.setLastModified(now()) // used again: keep it longest
            } else {
                // Its own temporary file, so two copies of one picture can't mix their writes.
                val tmp = File.createTempFile("copy", PART, dir)
                try {
                    tmp.writeBytes(bytes)
                    tmp.renameTo(file)
                } finally {
                    tmp.delete() // gone already if it was renamed
                }
                if (!file.exists()) return@runCatching null
                file.setLastModified(now())
                trim(file)
            }
            "file://${file.absolutePath}"
        }.getOrNull()
    }

    fun has(kept: String): Boolean = File(kept.removePrefix("file://")).exists()

    private fun trim(newest: File) {
        val (parts, copies) = dir.listFiles().orEmpty().partition { it.name.endsWith(PART) }
        // Left behind if the app was killed while writing. A fresh one is still being written.
        parts.filter { now() - it.lastModified() > STALE_PART_MS }.forEach { it.delete() }
        var total = newest.length()
        (copies - newest).sortedByDescending { it.lastModified() }.forEachIndexed { i, copy ->
            total += copy.length()
            if (i + 1 >= maxFiles || total > maxBytes) copy.delete()
        }
    }

    private companion object {
        const val PART = ".part"
        const val STALE_PART_MS = 60 * 60 * 1000L
    }
}
