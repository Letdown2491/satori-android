package io.github.letdown2491.satori.util

import android.content.ContentResolver
import android.net.Uri
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** A file the user picked for upload: its bytes, its MIME type and a file extension for it. */
class PickedFile(val bytes: ByteArray, val mime: String, val ext: String) {
    companion object {
        /**
         * Reads [uri] on [Dispatchers.IO], so a large file or one from cloud storage can't freeze
         * the app. Throws [IOException] when the file can't be read. Cancellation is passed on.
         */
        suspend fun read(
            resolver: ContentResolver,
            uri: Uri,
            defaultMime: String = "application/octet-stream"
        ): PickedFile = withContext(Dispatchers.IO) {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IOException("Cannot read file")
            val mime = resolver.getType(uri) ?: defaultMime
            PickedFile(bytes, mime, extensionFor(mime))
        }

        /** The usual file extension for [mime], or "bin" when there isn't one. */
        fun extensionFor(mime: String): String =
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
    }
}
