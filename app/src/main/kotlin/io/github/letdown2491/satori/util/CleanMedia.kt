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
            if (isVideo(file.bytes, file.mime)) return@withContext video(file.bytes, file.mime, file.ext)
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

        /** MP4s are known by their content too, since a file's type can be missing. */
        internal fun isVideo(bytes: ByteArray, mime: String): Boolean =
            mime.startsWith("video/") ||
                (!mime.startsWith("image/") && bytes.size >= 12 && String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp")
    }
}

/** A file whose private details couldn't be removed, so it wasn't uploaded. */
class UncleanMediaException(val video: Boolean) :
    Exception("Couldn't remove the ${if (video) "video" else "picture"}'s private details")

/** What to tell the user when an upload fails with [error]. */
fun uploadFailure(error: Exception): UiText = when {
    error is UncleanMediaException ->
        uiText(if (error.video) R.string.upload_unclean_video else R.string.upload_unclean_picture)
    error.message.isNullOrBlank() -> uiText(R.string.upload_failed)
    else -> uiText(R.string.upload_failed_reason, error.message.orEmpty())
}
