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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

object MediaDownloader {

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
                val url = if (!link.startsWith(BlossomUri.SCHEME, ignoreCase = true)) link
                    else HttpClientFactory.blossomStream?.invoke(link) ?: error("No server has this file")
                val request = Request.Builder().url(url).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Download failed: ${response.code}")
                    val responseMimeType = response.header("Content-Type")?.substringBefore(';')?.trim()
                    val body = response.body

                    val rawName = url.substringAfterLast('/').substringBefore('?').ifEmpty { "download" }
                    val ext = rawName.substringAfterLast('.', "").lowercase()
                    val mimeType = mimeTypes[ext] ?: responseMimeType ?: "application/octet-stream"
                    val fileName = if (ext.isEmpty() || ext == rawName) {
                        val guessedExt = mimeTypes.entries.firstOrNull { it.value == mimeType }?.key ?: "bin"
                        "$rawName.$guessedExt"
                    } else rawName

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                        val uri = context.contentResolver.insert(collection, values)
                            ?: error("Failed to create MediaStore entry")
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            body.byteStream().use { input -> input.copyTo(out) }
                        } ?: error("Failed to open output stream")
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        context.contentResolver.update(uri, values, null, null)
                    } else {
                        @Suppress("DEPRECATION")
                        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        dir.mkdirs()
                        val file = File(dir, fileName)
                        FileOutputStream(file).use { out ->
                            body.byteStream().use { input -> input.copyTo(out) }
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.toast_saved_downloads), Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.toast_download_failed, e.message.orEmpty()), Toast.LENGTH_SHORT).show()
            }
        }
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
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.toast_save_failed, e.message.orEmpty()), Toast.LENGTH_SHORT).show()
            }
        }
    }
}
