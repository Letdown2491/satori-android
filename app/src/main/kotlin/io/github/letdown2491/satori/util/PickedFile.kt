package io.github.letdown2491.satori.util

import android.content.ContentResolver
import android.net.Uri
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.source
import java.io.IOException
import java.io.InputStream

/** A file too large to clean and upload on this phone. */
class FileTooLargeException : IOException("The file is too large")

/** A file the user picked for upload: its bytes, its MIME type and a file extension for it. */
class PickedFile(val bytes: ByteArray, val mime: String, val ext: String) {
    companion object {
        /**
         * Reads [uri] on [Dispatchers.IO], so a large file or one from cloud storage can't freeze
         * the app. Throws [IOException] when the file can't be read, and [FileTooLargeException] when
         * it doesn't fit in memory. Cancellation is passed on.
         */
        suspend fun read(
            resolver: ContentResolver,
            uri: Uri
        ): PickedFile = withContext(Dispatchers.IO) {
            // Cleaning and sending need a second copy, and the rest of the app needs room too.
            val limit = Runtime.getRuntime().maxMemory() / 3
            val bytes = resolver.openInputStream(uri)?.use { read(it, limit) }
                ?: throw IOException("Cannot read file")
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            PickedFile(bytes, mime, extensionFor(mime))
        }

        internal fun read(input: InputStream, limit: Long): ByteArray = try {
            val buffer = Buffer()
            val source = input.source()
            while (source.read(buffer, 64 * 1024) != -1L) if (buffer.size > limit) throw FileTooLargeException()
            buffer.readByteArray()
        } catch (_: OutOfMemoryError) {
            throw FileTooLargeException()
        }

        /** The usual file extension for [mime], or "bin" when there isn't one. */
        fun extensionFor(mime: String): String =
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
    }
}
