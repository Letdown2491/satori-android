package io.github.letdown2491.satori.util

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer

/** On-device QR decoding with ZXing. Nothing here touches the network. */
object QrDecoder {
    private const val MAX_IMAGE_DIMENSION = 2048

    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        // Light-on-dark codes, common in dark-themed apps.
        DecodeHintType.ALSO_INVERTED to true
    )

    /**
     * Decode a YUV_420_888 camera frame (CameraX's default). Only the Y plane
     * is needed, and QR codes read in any orientation, so it isn't rotated.
     * The caller closes [image].
     */
    fun decode(image: ImageProxy): String? {
        val plane = image.planes[0]
        val buffer = plane.buffer
        buffer.rewind()
        // The last row may omit its padding, so size by stride, not by buffer.
        val data = ByteArray(plane.rowStride * image.height)
        buffer.get(data, 0, minOf(buffer.remaining(), data.size))
        val source = PlanarYUVLuminanceSource(
            data, plane.rowStride, image.height,
            0, 0, image.width, image.height, false
        )
        return decode(source)
    }

    /** Decode a QR code from a picked image. Blocking: call off the main thread. */
    fun decode(resolver: ContentResolver, uri: Uri): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_DIMENSION) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            // Software-backed, so the pixels can be read.
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = resolver.openInputStream(uri)
            ?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null

        val source = try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        } finally {
            bitmap.recycle()
        }
        return decode(source)
            // Clean screenshots sometimes only read with a global threshold.
            ?: decode(BinaryBitmap(GlobalHistogramBinarizer(source)))
    }

    private fun decode(source: LuminanceSource): String? =
        decode(BinaryBitmap(HybridBinarizer(source)))

    private fun decode(bitmap: BinaryBitmap): String? = try {
        MultiFormatReader().decode(bitmap, hints).text
    } catch (_: NotFoundException) {
        null
    }
}
