package io.github.letdown2491.satori.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as `strip.rs` in satori-desktop's core. */
class VideoCleanerTest {
    private val secret = "SECRET+51.5007-000.1246/".bytes()
    private val zeros = ByteArray(secret.size)

    private fun String.bytes() = toByteArray(Charsets.ISO_8859_1)
    private fun u32(n: Long) = ByteArray(4) { (n shr (24 - it * 8)).toByte() }
    private fun box(kind: String, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0), ByteArray::plus)
        return u32(body.size + 8L) + kind.bytes() + body
    }
    private fun longBox(kind: String, body: ByteArray) =
        u32(1) + kind.bytes() + u32(0) + u32(body.size + 16L) + body
    private fun table(kind: String, vararg numbers: Long) =
        box(kind, u32(0) + numbers.fold(ByteArray(0)) { all, n -> all + u32(n) })
    private fun hdlr(kind: String, dirty: Boolean = false) =
        box("hdlr", ByteArray(8), kind.bytes(), ByteArray(12), if (dirty) "SECRET cam".bytes() else ByteArray(10))
    private fun stsd(dirty: Boolean = false): ByteArray {
        val encoder = if (dirty) "\u0006SECRET".bytes().copyOf(32) else ByteArray(32)
        return box("stsd", u32(0), u32(1), box("avc1", ByteArray(42) { 1 }, encoder, "rest".bytes()))
    }

    private fun ByteArray.text() = String(this, Charsets.ISO_8859_1)
    private fun clean(bytes: ByteArray) = VideoCleaner.clean(bytes.copyOf())

    /** [dirty]: with a location everywhere one can be. Otherwise what cleaning it should give. */
    private fun video(dirty: Boolean): ByteArray {
        val at = videoAt(dirty, 0).text().indexOf("the pictures")
        return videoAt(dirty, at.toLong())
    }

    private fun videoAt(dirty: Boolean, at: Long): ByteArray {
        fun private(kind: String) = if (dirty) box(kind, secret) else box("free", zeros)
        val time = ByteArray(16) { if (dirty) 7 else 0 }
        val stbl = box(
            "stbl", stsd(dirty), table("stsc", 1, 1, 1, 1), table("stsz", 12, 1), table("stco", 1, at)
        )
        val mdia = box(
            "mdia", box("mdhd", ByteArray(4), time.copyOf(8)), hdlr("vide", dirty), box("minf", stbl), private("udta")
        )
        // Version 1 has longer times.
        val trak = box("trak", box("tkhd", byteArrayOf(1, 0, 0, 0), time, "matrix".bytes()), private("meta"), mdia)
        val mvhd = box("mvhd", ByteArray(4), time.copyOf(8), "rest".bytes())
        return box("ftyp", "isom".bytes()) +
            (if (dirty) longBox("uuid", secret) else longBox("free", zeros)) +
            private("free") +
            box("moov", mvhd, trak, private("udta"), private("meta"), ByteArray(4)) +
            longBox("mdat", "the pictures".bytes()) +
            private("uuid")
    }

    /** A video with a second track, whose samples are in three chunks between the picture's. */
    private fun withTrack(handler: String, extra: ByteArray = ByteArray(0), shift: Long = 0): ByteArray {
        fun build(at: Long): ByteArray {
            // Two samples in the first two chunks, one in the last.
            val other = box(
                "stbl", table("stsc", 2, 1, 2, 1, 3, 1, 1), table("stsz", 0, 5, 3, 3, 2, 4, 6),
                table("stco", 3, at + shift, at + 10, at + 20)
            )
            val picture = box(
                "stbl", stsd(), table("stsc", 1, 1, 1, 1), table("stsz", 0, 3, 4, 4, 3),
                table("stco", 3, at + 6, at + 16, at + 26)
            )
            fun trak(kind: String, id: Long, stbl: ByteArray) =
                box("trak", box("tkhd", ByteArray(12), u32(id)), box("mdia", hdlr(kind), box("minf", stbl)))
            return box("ftyp", "isom".bytes()) + box("moov", trak("vide", 1, picture), trak(handler, 2, other)) +
                extra + box("mdat", "SECRETpppSSECRETqqq_SECRETrrr".bytes())
        }
        return build(build(0).size - 29L)
    }

    @Test fun `a video loses its metadata and nothing moves`() {
        val dirty = video(true)
        assertTrue("SECRET" in dirty.text())
        val expected = video(false)
        assertArrayEquals(expected, clean(dirty))
        assertArrayEquals(expected, clean(expected))
        // Something added after a whole video is cut off.
        assertArrayEquals(expected, clean(dirty + secret))
        for (cut in 0 until dirty.size) {
            val out = clean(dirty.copyOf(cut)) ?: continue
            assertFalse("cut at $cut", "SECRET" in out.text())
        }
    }

    @Test fun `a track of positions goes with its data`() {
        for (data in listOf("meta", "camm", "tmcd", "text", "sbtl")) {
            val dirty = withTrack(data)
            val out = clean(dirty)!!
            assertEquals(dirty.size, out.size)
            val gap = "\u0000".repeat(6)
            assertTrue(data, out.text().endsWith("${gap}pppS${gap}qqq_${gap}rrr"))
            assertFalse(data in out.text())
            assertTrue("vide" in out.text())
            assertArrayEquals(out, clean(out))
            // Data outside the contents, or that goes on in fragments, can't be removed.
            assertNull(clean(withTrack(data, shift = 0x7fff_0000)))
            for ((id, fine) in listOf(1L to true, 2L to false)) {
                val moof = box("moof", box("traf", box("tfhd", u32(0), u32(id))))
                assertEquals(fine, clean(withTrack(data, moof)) != null)
            }
            for (cut in dirty.indices) clean(dirty.copyOf(cut))
        }
        val sound = withTrack("soun")
        assertArrayEquals(sound, clean(sound))
    }

    @Test fun `what no track points to is zeroed`() {
        assertArrayEquals(withTrack("soun", box("mdat", zeros)), clean(withTrack("soun", box("mdat", secret))))

        // Sound that may be longer than it says stays up to the next chunk.
        val media = listOf(Span(1, 5), Span(5, 10))
        val b = "0123456789".bytes()
        forgetStrays(b, media, listOf(Span(2, 3, longer = true), Span(6, 8)), emptyList())
        assertEquals("0\u0000234567\u0000\u0000", b.text())
        forgetStrays(b, media, listOf(Span(2, 3), Span(6, 8)), emptyList())
        assertEquals("0\u00002\u0000\u0000\u000067\u0000\u0000", b.text())
    }

    @Test fun `an index that repeats itself is refused`() {
        // Three chunks, all at the start of the same thousand bytes.
        fun build(size: Long): ByteArray {
            val b = withTrack("camm", box("mdat", ByteArray(1000) { 9 }))
            val place = b.text().indexOf("\u0009".repeat(1000)).toLong()
            u32(size).copyInto(b, b.text().lastIndexOf("stsz") + 8)
            val chunks = b.text().lastIndexOf("stco") + 12
            for (row in 0 until 3) u32(place).copyInto(b, chunks + row * 4)
            return b
        }
        assertNotNull(clean(build(100)))
        assertNull(clean(build(500)))
    }

    @Test fun `fragments lose their extra boxes`() {
        fun moof(kind: String, body: ByteArray) =
            box("moof", box("mfhd", ByteArray(8)), box("traf", box("tfhd", ByteArray(8)), box(kind, body)))
        assertArrayEquals(withTrack("soun", moof("free", zeros)), clean(withTrack("soun", moof("uuid", secret))))
    }

    @Test fun `what cannot be cleaned is refused`() {
        val webm = byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte(), 1, 2)
        assertArrayEquals(webm, clean(webm))
        for (bad in listOf("", "not a video", "RIFF0000AVI LIST", "\u0000\u0000\u0000\u001cftypisom")) {
            assertNull(bad, clean(bad.bytes()))
        }
        // A compressed index.
        assertNull(clean(box("moov", box("cmov", "squeezed".bytes())) + box("mdat", "x".bytes())))
    }

    @Test fun `a video is known by its content when its type isn't`() {
        assertTrue(CleanMedia.isVideo(video(true), "application/octet-stream"))
        assertTrue(CleanMedia.isVideo(ByteArray(0), "video/mp4"))
        assertFalse(CleanMedia.isVideo("a longer text file".bytes(), "text/plain"))
        // HEIC photos are boxes too.
        assertFalse(CleanMedia.isVideo(video(true), "image/heic"))
    }

    @Test fun `a video that can't be cleaned is never ready to upload`() {
        assertFalse("SECRET" in CleanMedia.video(video(true), "video/mp4", "mp4").bytes.text())
        assertThrows(UncleanMediaException::class.java) { CleanMedia.video("RIFF0000AVI LIST".bytes(), "video/x-msvideo", "avi") }
    }
}
