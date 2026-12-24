package io.github.letdown2491.satori.util

import android.content.Context
import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.ui.util.GifToMp4Converter
import io.github.letdown2491.satori.ui.util.MediaCompressor
import io.github.letdown2491.satori.ui.util.UiText
import io.github.letdown2491.satori.ui.util.uiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A file that is ready to upload: without the place, time and device a phone or camera writes into
 * it. Uploads take nothing else, and only [of] makes one, so no screen can send a file as it was.
 * WebM and MKV videos are the exception: they go as they are, see [VideoCleaner].
 */
class CleanMedia private constructor(val bytes: ByteArray, val mime: String, val ext: String) {

    enum class Use {
        /** Pictures are made smaller and GIFs become videos. */
        POST,

        /** Your profile picture or banner, made smaller still. */
        PROFILE,

        /** PNG, WebP and GIF stay as they are, for transparency and animation. */
        KEEP_FORMAT
    }

    companion object {
        /** Throws [UncleanMediaException] when the private details can't be removed. */
        suspend fun of(file: PickedFile, use: Use, context: Context): CleanMedia = withContext(Dispatchers.Default) {
            videoType(file.bytes, file.mime)?.let { mime ->
                return@withContext video(file.bytes, mime, if (mime == file.mime) file.ext else mime.substringAfter('/'))
            }
            if (use == Use.KEEP_FORMAT) {
                PictureCleaner.clean(file.bytes)?.let { return@withContext CleanMedia(it.bytes, it.mime, it.ext) }
            } else if (PictureCleaner.isGif(file.bytes)) {
                val (bytes, mime, ext) = GifToMp4Converter.convert(file.bytes, context)
                return@withContext video(bytes, mime, ext)
            }
            val picture = when (use) {
                Use.PROFILE -> MediaCompressor.compressForProfile(file.bytes)
                else -> MediaCompressor.compressForContent(file.bytes)
            } ?: throw UncleanMediaException(video = false)
            CleanMedia(picture.bytes, picture.mimeType, picture.ext)
        }

        internal fun video(bytes: ByteArray, mime: String, ext: String): CleanMedia =
            CleanMedia(VideoCleaner.clean(bytes) ?: throw UncleanMediaException(video = true), mime, ext)

        /** The type of a video, or null for anything else. Known by its content when the file's type is missing. */
        internal fun videoType(bytes: ByteArray, mime: String): String? {
            if (mime.startsWith("video/")) return mime
            if (mime.startsWith("image/") || bytes.size < 12) return null
            if (VideoCleaner.isWebm(bytes)) return "video/webm"
            fun text(at: Int) = String(bytes, at, 4, Charsets.ISO_8859_1)
            // HEIC and AVIF pictures are the same kind of file.
            return if (text(4) == "ftyp" && text(8) !in PICTURE_BRANDS) "video/mp4" else null
        }

        private val PICTURE_BRANDS = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1", "avif", "avis")
    }
}

/** A file whose private details couldn't be removed, so it wasn't uploaded. */
class UncleanMediaException(val video: Boolean) :
    Exception("Couldn't remove the ${if (video) "video" else "picture"}'s private details")

/** What to tell the user when an upload fails with [error]. */
fun uploadFailure(error: Exception): UiText = when {
    error is UncleanMediaException ->
        uiText(if (error.video) R.string.upload_unclean_video else R.string.upload_unclean_picture)
    error is FileTooLargeException -> uiText(R.string.upload_too_large)
    error.message.isNullOrBlank() -> uiText(R.string.upload_failed)
    else -> uiText(R.string.upload_failed_reason, error.message.orEmpty())
}
