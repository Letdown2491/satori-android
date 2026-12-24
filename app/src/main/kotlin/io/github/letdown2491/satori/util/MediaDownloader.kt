package io.github.letdown2491.satori.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.nostr.BlossomUri
import io.github.letdown2491.satori.relay.HttpClientFactory
import io.github.letdown2491.satori.relay.answer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest

object MediaDownloader {
    /** The server refused, or sent something else. */
    internal class ServerFailure(message: String) : IOException(message)

    /** The phone couldn't save it, so another server won't help. */
    internal class StorageFailure(message: String?, cause: Throwable? = null) : Exception(message, cause)

    private const val BLOSSOM_TRIES = 3

    private val mimeTypes = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "mp4" to "video/mp4",
        "mov" to "video/quicktime",
        "webm" to "video/webm"
    )

    private val httpClient
        get() = HttpClientFactory.getDownloadClient()

    suspend fun downloadMedia(context: Context, link: String) {
        try {
            withContext(Dispatchers.IO) {
                val blossom = BlossomUri.parse(link)
                if (blossom == null) {
                    save(context, link, name = link.substringAfterLast('/').substringBefore('?'))
                    return@withContext
                }
                // The link says what the file hashes to, so a server can't send something else.
                val streams = HttpClientFactory.blossomStreams
                var last: Exception? = null
                val tried = mutableSetOf<String>()
                repeat(BLOSSOM_TRIES) {
                    val url = streams?.stream(link, tried) ?: throw last ?: IOException("No server has this file")
                    try {
                        save(context, url, blossom.sha256 + (blossom.ext?.let { ".$it" } ?: ""), blossom.sha256)
                        return@withContext
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IOException) {
                        // A lost connection isn't the server's fault. A phone that can't save isn't an IOException here.
                        if (e is ServerFailure) streams.failed(link, url)
                        tried += url
                        last = e
                    }
                }
                throw last ?: IOException("No server has this file")
            }

            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.toast_saved_downloads), Toast.LENGTH_SHORT).show()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.toast_download_failed, e.message.orEmpty()), Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Downloads [url] into the phone's downloads, and leaves nothing there if that fails. */
    private suspend fun save(context: Context, url: String, name: String, sha256: String? = null) {
        httpClient.newCall(Request.Builder().url(url).build()).answer { response ->
            if (!response.isSuccessful) throw ServerFailure("${response.code}")
            val responseMimeType = response.header("Content-Type")?.substringBefore(';')?.trim()
            val rawName = name.ifEmpty { "download" }
            val ext = rawName.substringAfterLast('.', "").lowercase()
            val mimeType = mimeTypes[ext] ?: responseMimeType ?: "application/octet-stream"
            val fileName = if (ext.isEmpty() || ext == rawName) {
                val guessedExt = mimeTypes.entries.firstOrNull { it.value == mimeType }?.key ?: "bin"
                "$rawName.$guessedExt"
            } else rawName
            val input = response.body.byteStream()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(collection, values)
                    ?: throw StorageFailure("Failed to create MediaStore entry")
                try {
                    context.contentResolver.openOutputStream(uri)?.use { copyChecked(input, it, sha256) }
                        ?: throw StorageFailure("Failed to open output stream")
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    context.contentResolver.delete(uri, null, null)
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                val file = File(dir, fileName)
                val partial = File(dir, "$fileName.part")
                try {
                    FileOutputStream(partial).use { copyChecked(input, it, sha256) }
                    if (!partial.renameTo(file)) throw StorageFailure("Could not save the download")
                } finally {
                    partial.delete()
                }
            }
        }
    }

    /** Copies all of [input], and throws at the end if it isn't what [sha256] says. */
    internal fun copyChecked(input: InputStream, output: OutputStream, sha256: String?) {
        val digest = MessageDigest.getInstance("SHA-256")
        val source = DigestInputStream(input, digest)
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = source.read(buffer)
            if (count < 0) break
            try {
                output.write(buffer, 0, count)
            } catch (e: IOException) {
                throw StorageFailure(e.message, e) // a full disk, most likely
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (sha256 != null && hash != sha256) throw ServerFailure("The server sent a different file")
    }

    suspend fun saveImageBytes(context: Context, bytes: ByteArray, format: String) {
        try {
            val fileName = "satori_image_${System.currentTimeMillis()}.$format"
            val mimeType = "image/$format"

            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver.insert(collection, values)
                        ?: error("Failed to create MediaStore entry")
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                    dir.mkdirs()
                    val file = File(dir, fileName)
                    FileOutputStream(file).use { it.write(bytes) }
                }
            }

            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.toast_saved_pictures), Toast.LENGTH_SHORT).show()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.toast_save_failed, e.message.orEmpty()), Toast.LENGTH_SHORT).show()
            }
        }
    }
}
