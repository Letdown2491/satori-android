package io.github.letdown2491.satori.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import javax.imageio.ImageIO

/** The same cases as `strip.rs` in satori-desktop's core. */
class PictureCleanerTest {
    private val secret = "SECRET-37.7749N".toByteArray()

    private fun String.bytes() = toByteArray(Charsets.ISO_8859_1)
    private fun ByteArray.text() = String(this, Charsets.ISO_8859_1)
    private fun clean(bytes: ByteArray) = PictureCleaner.clean(bytes)?.bytes
    private fun u32(n: Long) = ByteArray(4) { (n shr (24 - it * 8)).toByte() }
    private fun le32(n: Int) = u32(n.toLong()).reversedArray()

    private fun picture(format: String): ByteArray {
        val image = BufferedImage(7, 5, if (format == "png") BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 7) for (y in 0 until 5) image.setRGB(x, y, (0x40 + x * 20 shl 24) or (x * 9000 + y * 70))
        return ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()
    }
    private fun pixels(bytes: ByteArray): List<Int> =
        ImageIO.read(ByteArrayInputStream(bytes)).let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width).toList() }

    /** EXIF data with a camera name and an orientation. */
    private fun exif(orientation: Int) = "MM\u0000*".bytes() + u32(8) + byteArrayOf(0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0) + u32(0) + secret

    private fun pngChunk(kind: String, data: ByteArray): ByteArray {
        val sum = CRC32().apply { update(kind.bytes()); update(data) }.value
        return u32(data.size.toLong()) + kind.bytes() + data + u32(sum)
    }

    private fun riff(kind: String, data: ByteArray) =
        kind.bytes() + le32(data.size) + data + ByteArray(data.size % 2)
    private fun webp(vararg chunks: ByteArray): ByteArray {
        val body = chunks.fold("WEBP".bytes(), ByteArray::plus)
        return "RIFF".bytes() + le32(body.size) + body
    }

    @Test fun `a PNG loses its metadata and keeps its pixels`() {
        val plain = picture("png")
        assertArrayEquals(plain, clean(plain))
        val head = plain.copyOf(33)
        val rest = plain.copyOfRange(33, plain.size)
        val dirty = head + pngChunk("eXIf", exif(6)) + pngChunk("tEXt", secret) + pngChunk("iTXt", secret) + rest + secret
        val out = clean(dirty)!!
        assertFalse("SECRET" in out.text())
        assertEquals(pixels(plain), pixels(out))
        // The orientation is all that's left of the EXIF block.
        val upright = clean(head + pngChunk("eXIf", exif(1)) + rest)!!
        assertArrayEquals(plain, upright)
        val at = out.text().indexOf("eXIf")
        assertEquals(6, out[at + 4 + 18].toInt())
        // A chunk the picture can't be shown without, and nobody knows.
        assertNull(clean(head + pngChunk("SECr", secret) + rest))
    }

    @Test fun `a WebP keeps its frames and transparency`() {
        fun file(dirty: Boolean): ByteArray {
            val flags = if (dirty) 0x1e else 0x1a
            val frame = ByteArray(16) + riff("ALPH", byteArrayOf(1, 2, 3)) +
                (if (dirty) riff("XMP ", secret) else ByteArray(0)) + riff("VP8 ", byteArrayOf(4, 5))
            val vp8x = riff("VP8X", byteArrayOf(flags.toByte()) + ByteArray(9))
            val pictures = riff("ANIM", ByteArray(6)) + riff("ANMF", frame) + riff("ANMF", frame)
            val exif = riff("EXIF", if (dirty) "Exif\u0000\u0000".bytes() + exif(8) else plainExif(8))
            return if (dirty) webp(vp8x, pictures, exif, riff("XMP ", secret), riff("JUNK", secret)) + secret
            else webp(vp8x, pictures, exif)
        }
        val out = clean(file(true))!!
        assertArrayEquals(file(false), out)
        assertArrayEquals(out, clean(out))
        assertNull("no picture in it", clean(webp(riff("XMP ", secret))))
    }

    private fun plainExif(orientation: Int) =
        "II*\u0000\u0008\u0000\u0000\u0000\u0001\u0000\u0012\u0001\u0003\u0000\u0001\u0000\u0000\u0000".bytes() +
            byteArrayOf(orientation.toByte(), 0, 0, 0, 0, 0, 0, 0)

    @Test fun `a GIF keeps its frames and loop`() {
        val plain = picture("gif")
        val at = 13 + if (plain[10].toInt() and 0x80 != 0) 3 shl ((plain[10].toInt() and 7) + 1) else 0
        fun block(label: Int, data: ByteArray) = byteArrayOf(0x21, label.toByte(), data.size.toByte()) + data
        val loop = block(0xff, "NETSCAPE2.0".bytes()) + byteArrayOf(3, 1, 0, 0, 0)
        val comment = block(0xfe, secret) + 0
        val xmp = block(0xff, "XMP DataXMP".bytes()) + byteArrayOf(secret.size.toByte()) + secret + 0
        val head = plain.copyOf(at)
        val rest = plain.copyOfRange(at, plain.size)
        val out = clean(head + comment + loop + xmp + rest + secret)!!
        assertFalse("SECRET" in out.text())
        assertTrue("NETSCAPE2.0" in out.text())
        assertEquals(pixels(plain), pixels(out))
        // A missing end mark is common.
        assertArrayEquals(clean(plain), clean(plain.copyOf(plain.size - 1)))
        assertTrue(PictureCleaner.isGif(plain))
    }

    @Test fun `other formats and broken files are left to the caller`() {
        for (other in listOf("", "not a picture", "\u00ff\u00d8\u00ff", "<svg/>", "RIFF", "GIF89a")) {
            assertNull(other, clean(other.bytes()))
        }
        val dirty = picture("png").let { it.copyOf(33) + pngChunk("tEXt", secret) + it.copyOfRange(33, it.size) }
        for (whole in listOf(dirty, picture("gif"), webp(riff("VP8 ", ByteArray(9)), riff("EXIF", exif(6))))) {
            for (cut in whole.indices) assertFalse("SECRET" in clean(whole.copyOf(cut))?.text().orEmpty())
        }
    }
}
