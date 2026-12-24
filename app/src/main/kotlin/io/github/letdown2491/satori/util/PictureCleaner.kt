package io.github.letdown2491.satori.util

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * Removes private details (EXIF, XMP, comments, and anything added after the picture) from PNG,
 * WebP and GIF files without re-encoding them, so transparency and animation stay. A port of
 * `strip.rs` in satori-desktop's core; change both together.
 *
 * Each format is a list of blocks, and only those needed to show the picture are copied. The
 * orientation is kept, alone, in a new EXIF block.
 */
object PictureCleaner {
    class Cleaned(val bytes: ByteArray, val mime: String, val ext: String)

    /** The cleaned picture, or null when it's another format or can't be read all the way through. */
    fun clean(bytes: ByteArray): Cleaned? = try {
        val text = Reader(bytes)
        when {
            text.starts("\u0089PNG\r\n\u001a\n") -> Cleaned(png(text), "image/png", "png")
            text.starts("GIF87a") || text.starts("GIF89a") -> Cleaned(gif(text), "image/gif", "gif")
            text.starts("RIFF") && text.starts("WEBP", 8) -> Cleaned(webp(text), "image/webp", "webp")
            else -> null
        }
    } catch (_: BadPicture) {
        null
    }

    fun isGif(bytes: ByteArray): Boolean = Reader(bytes).run { starts("GIF87a") || starts("GIF89a") }

    private class BadPicture : Exception()

    private class Reader(val b: ByteArray) {
        val size get() = b.size
        fun at(i: Int): Int = if (i in b.indices) b[i].toInt() and 0xff else throw BadPicture()
        fun starts(text: String, from: Int = 0) =
            b.size >= from + text.length && text.indices.all { at(from + it) == text[it].code }
        fun part(from: Int, to: Long): ByteArray =
            if (from < 0 || to < from || to > b.size) throw BadPicture() else b.copyOfRange(from, to.toInt())
        fun name(from: Int) = String(part(from, from + 4L), Charsets.ISO_8859_1)
        fun big(from: Int) = (0 until 4).fold(0L) { n, i -> (n shl 8) or at(from + i).toLong() }
        fun little(from: Int, bytes: Int = 4) =
            (bytes - 1 downTo 0).fold(0L) { n, i -> (n shl 8) or at(from + i).toLong() }
    }

    private class Chunk(val kind: String, val data: ByteArray)

    // PNG

    private val PNG_KEEPS = setOf(
        "IHDR", "PLTE", "IDAT", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "cICP", "mDCV", "cLLI",
        "sBIT", "bKGD", "hIST", "pHYs", "sPLT", "acTL", "fcTL", "fdAT"
    )

    private fun png(r: Reader): ByteArray {
        val chunks = mutableListOf<Chunk>()
        var at = 8
        do {
            val end = at + 8 + r.big(at)
            chunks += Chunk(r.name(at + 4), r.part(at + 8, end))
            at = (end + 4).toInt()
        } while (chunks.last().kind != "IEND")
        val orientation = chunks.find { it.kind == "eXIf" }?.let { orientation(it.data) }
        val out = ByteArrayOutputStream(r.size)
        out.write(r.b, 0, 8)
        for (chunk in chunks) {
            when {
                chunk.kind in PNG_KEEPS -> out.pngChunk(chunk.kind, chunk.data)
                chunk.kind == "IEND" -> out.pngChunk("IEND", ByteArray(0))
                // A capital first letter marks a chunk the picture can't be shown without, and
                // this one isn't known.
                chunk.kind[0] in 'A'..'Z' -> throw BadPicture()
            }
            if (chunk.kind == "IHDR" && orientation != null) out.pngChunk("eXIf", orientationBlock(orientation))
        }
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.pngChunk(kind: String, data: ByteArray) {
        val name = kind.toByteArray(Charsets.ISO_8859_1)
        val sum = CRC32().apply { update(name); update(data) }.value
        for (shift in 24 downTo 0 step 8) write(data.size shr shift)
        write(name)
        write(data)
        for (shift in 24 downTo 0 step 8) write((sum shr shift).toInt())
    }

    // WebP

    private const val EXIF_FLAG = 0x08
    private const val XMP_FLAG = 0x04

    private fun riffChunks(r: Reader, from: Int, end: Long): List<Chunk> {
        if (end > r.size) throw BadPicture()
        val out = mutableListOf<Chunk>()
        var at = from.toLong()
        while (at < end) {
            val start = at.toInt()
            val stop = at + 8 + r.little(start + 4)
            if (stop > end) throw BadPicture()
            out += Chunk(r.name(start), r.part(start + 8, stop))
            // Odd sizes are padded, though some files leave the last pad off.
            at = stop + (stop - start) % 2
        }
        return out
    }

    private fun ByteArrayOutputStream.riffChunk(kind: String, data: ByteArray) {
        write(kind.toByteArray(Charsets.ISO_8859_1))
        for (shift in 0..24 step 8) write(data.size shr shift)
        write(data)
        if (data.size % 2 == 1) write(0)
    }

    private fun webp(r: Reader): ByteArray {
        val chunks = riffChunks(r, 12, 8 + r.little(4))
        val orientation = chunks.find { it.kind == "EXIF" }?.let {
            val header = Reader(it.data).starts("Exif\u0000\u0000")
            orientation(if (header) it.data.copyOfRange(6, it.data.size) else it.data)
        }
        val body = ByteArrayOutputStream(r.size)
        body.write("WEBP".toByteArray())
        var extended = false
        var pictures = 0
        for (chunk in chunks) {
            when (chunk.kind) {
                "VP8X" -> {
                    val data = Reader(chunk.data).part(0, 10)
                    val flags = data[0].toInt() and (EXIF_FLAG or XMP_FLAG).inv()
                    data[0] = (if (orientation != null) flags or EXIF_FLAG else flags).toByte()
                    extended = true
                    body.riffChunk("VP8X", data)
                }
                "ANMF" -> {
                    // A frame holds its own chunks after a 16-byte header.
                    val frame = ByteArrayOutputStream(chunk.data.size)
                    val inner = Reader(chunk.data)
                    frame.write(inner.part(0, 16))
                    riffChunks(inner, 16, inner.size.toLong())
                        .filter { it.kind == "ALPH" || it.kind == "VP8 " || it.kind == "VP8L" }
                        .forEach { frame.riffChunk(it.kind, it.data) }
                    pictures++
                    body.riffChunk("ANMF", frame.toByteArray())
                }
                "VP8 ", "VP8L" -> {
                    pictures++
                    body.riffChunk(chunk.kind, chunk.data)
                }
                "ALPH", "ANIM", "ICCP" -> body.riffChunk(chunk.kind, chunk.data)
            }
        }
        if (pictures == 0) throw BadPicture()
        // Only the extended form can carry EXIF, and it goes last.
        if (extended && orientation != null) body.riffChunk("EXIF", orientationBlock(orientation))
        val out = ByteArrayOutputStream(body.size() + 8)
        out.write("RIFF".toByteArray())
        for (shift in 0..24 step 8) out.write(body.size() shr shift)
        body.writeTo(out)
        return out.toByteArray()
    }

    // GIF

    private val GIF_APPS = setOf("NETSCAPE2.0", "ANIMEXTS1.0", "ICCRGBG1012")

    private fun gif(r: Reader): ByteArray {
        fun colors(flags: Int) = if (flags and 0x80 != 0) 3 shl ((flags and 7) + 1) else 0
        fun skipBlocks(from: Int): Int {
            var at = from
            while (true) {
                val length = r.at(at)
                at += 1 + length
                if (length == 0) return at
            }
        }
        var at = 13 + colors(r.at(10))
        val out = ByteArrayOutputStream(r.size)
        out.write(r.part(0, at.toLong()))
        var pictures = 0
        // A missing end mark is common, and browsers don't mind.
        while (!(at == r.size && pictures > 0)) {
            val start = at
            val keep = when (r.at(at)) {
                0x3b -> break
                0x2c -> {
                    // The frame's place and size, its colors, the code size.
                    at = skipBlocks(at + 10 + colors(r.at(at + 9)) + 1)
                    pictures++
                    true
                }
                0x21 -> {
                    val label = r.at(at + 1)
                    at = skipBlocks(at + 2)
                    when (label) {
                        // Timing and transparency, or drawn text.
                        0xf9, 0x01 -> true
                        // Looping and the color profile. XMP is an app block too.
                        0xff -> GIF_APPS.any { r.starts(it, start + 3) }
                        else -> false
                    }
                }
                else -> throw BadPicture()
            }
            if (keep) out.write(r.part(start, at.toLong()))
        }
        if (pictures == 0) throw BadPicture()
        out.write(0x3b)
        return out.toByteArray()
    }

    // Orientation

    /** The orientation (2 to 8) in an EXIF block's TIFF data, or null when it's upright or missing. */
    private fun orientation(tiff: ByteArray): Int? {
        val r = Reader(tiff)
        val little = r.starts("II*\u0000")
        if (!little && !r.starts("MM\u0000*")) return null
        fun u16(at: Int) = if (little) r.little(at, 2).toInt() else (r.at(at) shl 8) or r.at(at + 1)
        return try {
            val list = if (little) r.little(4) else r.big(4)
            if (list > r.size) return null
            (0 until u16(list.toInt()))
                .map { list.toInt() + 2 + it * 12 }
                .firstOrNull { u16(it) == 0x0112 }
                ?.let { u16(it + 8) }
                ?.takeIf { it in 2..8 }
        } catch (_: BadPicture) {
            null
        }
    }

    /** TIFF data that says the orientation and nothing else. */
    private fun orientationBlock(orientation: Int): ByteArray =
        "II*\u0000\u0008\u0000\u0000\u0000\u0001\u0000\u0012\u0001\u0003\u0000\u0001\u0000\u0000\u0000"
            .toByteArray(Charsets.ISO_8859_1) + byteArrayOf(orientation.toByte(), 0, 0, 0, 0, 0, 0, 0)
}
