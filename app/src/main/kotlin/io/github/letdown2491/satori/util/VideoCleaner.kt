package io.github.letdown2491.satori.util

/**
 * Removes private details from MP4, MOV and 3GP files before upload: where and when they were
 * recorded and on what device, and the positions action cameras and drones record. A port of
 * `strip.rs` in satori-desktop's core; change both together.
 *
 * These files are boxes inside boxes, and their index holds file positions, so nothing may move. A
 * box that isn't needed for playback is renamed `free`, which players skip, and zeroed. Nothing is
 * re-encoded, so notes a camera writes into the picture data itself stay. WebM and MKV go
 * unchanged, and anything else is refused.
 */
object VideoCleaner {

    /** Cleans [bytes] in place and returns them, or a shorter copy. Null when it can't be done. */
    fun clean(bytes: ByteArray): ByteArray? {
        if (isWebm(bytes)) return bytes
        return try {
            Mp4(bytes).clean()
        } catch (_: Unreadable) {
            null
        }
    }

    /** WebM and MKV start the same. */
    fun isWebm(bytes: ByteArray): Boolean = EBML.indices.all { it < bytes.size && bytes[it] == EBML[it] }

    private val EBML = byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte())
}

/** Far more than any real video has. A made-up index could otherwise fill the memory. */
private const val MAX_SPANS = 1_000_000

private class Unreadable : Exception()

private fun refuse(): Nothing = throw Unreadable()

private fun ByteArray.name(at: Int) = String(this, at, 4, Charsets.ISO_8859_1)

/** A box's name, where its contents start and where they end. */
private class Box(val kind: String, val body: Int, val end: Int)

/** A stretch of the file. [longer]: it may go on past what the index says. */
internal class Span(val start: Long, val end: Long, val longer: Boolean = false)

private class Mp4(private val b: ByteArray) {
    /** Numbers of the tracks that are neither picture nor sound, and where their samples are. */
    private val privateIds = mutableSetOf<Long>()
    private val privateSpans = mutableListOf<Span>()

    /** The samples of the tracks that stay, or null if one of them can't be read. */
    private var kept: MutableList<Span>? = mutableListOf()

    fun clean(): ByteArray {
        var index = false
        var data = false
        var length = b.size
        val media = mutableListOf<Span>()
        val inFragments = mutableListOf<Long>()
        val defaults = HashMap<Long, Long>()
        var at = 0
        while (at < b.size) {
            val box = try {
                boxAt(at, b.size)
            } catch (e: Unreadable) {
                // The video is whole and something else was added after it.
                if (!index || !data) throw e
                length = at
                break
            }
            when (box.kind) {
                "moov" -> {
                    // An index without tracks may be a compressed one, which can't be cleaned.
                    child(box, "trak") ?: refuse()
                    index = true
                    child(box, "mvex")?.let { mvex ->
                        // How long a track's samples are when a fragment doesn't say.
                        forEachBox(mvex) { _, trex -> if (trex.kind == "trex") defaults[u32(trex.body + 4)] = u32(trex.body + 16) }
                    }
                    cleanIndex(box)
                }
                "mdat" -> {
                    data = true
                    media += Span(box.body.toLong(), box.end.toLong())
                }
                "moof" -> {
                    inFragments += readFragment(at, box, defaults)
                    cleanBoxes(box)
                }
                "ftyp", "styp", "mfra", "sidx", "ssix" -> {}
                else -> blank(at, box)
            }
            at = box.end
        }
        if (!index) refuse()
        forgetStrays(b, media, kept ?: refuse(), privateSpans)
        // A data track that goes on in fragments isn't followed there.
        if (inFragments.any { it in privateIds }) refuse()
        // More than the file holds means the index points at the same bytes over and over.
        if (privateSpans.sumOf { it.end - it.start } > b.size) refuse()
        for (span in privateSpans) {
            if (span.start == span.end) continue
            // Only ever inside the contents, whatever the index says.
            if (media.none { it.start <= span.start && span.end <= it.end }) refuse()
            b.fill(0, span.start.toInt(), span.end.toInt())
        }
        return if (length == b.size) b else b.copyOf(length)
    }

    /**
     * Cleans the index. Tracks that are neither picture nor sound hold data: positions, sensor
     * readings, the time of day. So do subtitles, where drones write where they and their pilot are.
     */
    private fun cleanIndex(index: Box) {
        forEachBox(index) { at, track ->
            if (track.kind != "trak") return@forEachBox
            val mdia = child(track, "mdia") ?: refuse()
            val hdlr = child(mdia, "hdlr") ?: refuse()
            if (hdlr.body + 12 > hdlr.end) refuse()
            val handler = b.name(hdlr.body + 8)
            val samples = child(mdia, "minf")?.let { child(it, "stbl") }
            val picture = handler in PICTURE
            if (picture || handler in SOUND) {
                // Old QuickTime sound counts each sample as one byte, however long it is.
                val longer = handler == "soun" &&
                    samples?.let { child(it, "stsz") }?.let { u32(it.body + 4) > 0 } == true
                val places = try {
                    samples?.let { samplePlaces(it, longer) }
                } catch (_: Unreadable) {
                    null
                }
                if (places == null) kept = null else kept?.addAll(places)
                if (picture) samples?.let { child(it, "stsd") }?.let(::forgetEncoder)
            } else {
                // The track's number is after its two times.
                val tkhd = (child(track, "tkhd") ?: refuse()).body
                privateIds += u32(tkhd + 4 + timesAt(tkhd))
                privateSpans += samplePlaces(samples ?: refuse(), false)
                blank(at, track)
            }
        }
        cleanBoxes(index)
    }

    /** Adds where a fragment's samples are to [kept], and returns the tracks it's about. [from]: where it starts. */
    private fun readFragment(from: Int, moof: Box, defaults: Map<Long, Long>): List<Long> {
        val tracks = mutableListOf<Long>()
        var end = from.toLong()
        forEachBox(moof) { _, traf ->
            if (traf.kind != "traf") return@forEachBox
            val head = child(traf, "tfhd") ?: refuse()
            val track = u32(head.body + 4)
            // Which numbers follow, in this order, going by the flags.
            val flags = u32(head.body)
            var next = head.body + 8
            var base = if (flags has 0x20000 || tracks.isEmpty()) from.toLong() else end
            if (flags has 0x1) { base = u64(next); next += 8 }
            if (flags has 0x2) next += 4
            if (flags has 0x8) next += 4
            val size = if (flags has 0x10) u32(next) else defaults[track]
            tracks += track
            end = base
            forEachBox(traf) { _, run -> if (run.kind == "trun") end = readRun(run, base, end, size) }
        }
        return tracks
    }

    /** Adds one run of samples to [kept] and returns where it ends. [after]: where the last one ended. */
    private fun readRun(run: Box, base: Long, after: Long, sameSize: Long?): Long {
        val flags = u32(run.body)
        val count = u32(run.body + 4)
        var next = run.body + 8
        var start = after
        if (flags has 0x1) { start = base + u32(next).toInt(); next += 4 }
        if (flags has 0x4) next += 4
        val row = 4 * listOf(0x100, 0x200, 0x400, 0x800).count { flags has it }
        if (count * row > run.end - next) refuse()
        var length = 0L
        if (flags has 0x200) {
            val at = next + if (flags has 0x100) 4 else 0
            for (n in 0 until count.toInt()) length += u32(at + n * row)
        } else {
            length = (sameSize ?: refuse()) * count
        }
        if (start < 0 || length < 0 || start > Long.MAX_VALUE - length) refuse()
        kept?.let { if (it.size >= MAX_SPANS) refuse() else it.add(Span(start, start + length)) }
        return start + length
    }

    private infix fun Long.has(flag: Int) = this and flag.toLong() != 0L

    /** Each picture format names what encoded it, which cameras fill with their own name. */
    private fun forgetEncoder(stsd: Box) {
        var at = stsd.body + 8
        while (stsd.end - at >= 8) {
            val entry = boxAt(at, stsd.end)
            if (entry.body + 74 <= entry.end) b.fill(0, entry.body + 42, entry.body + 74)
            at = entry.end
        }
    }

    /** Where a track's samples are in the file, one span per chunk. */
    private fun samplePlaces(stbl: Box, longer: Boolean): List<Span> {
        // Each table: 4 bytes of version, how many rows, the rows.
        val sizes = child(stbl, "stsz") ?: refuse()
        val runs = child(stbl, "stsc") ?: refuse()
        val narrow = child(stbl, "stco")
        val chunks = narrow ?: child(stbl, "co64") ?: refuse()
        val wide = if (narrow != null) 4 else 8
        val sameSize = u32(sizes.body + 4)
        val count = u32(chunks.body + 4)
        val runCount = u32(runs.body + 4)
        if (count > (chunks.end - chunks.body) / wide || runCount > (runs.end - runs.body) / 12) refuse()
        if (count > 0 && runCount == 0L) refuse()
        if (count > MAX_SPANS) refuse()
        // A run says how many samples each chunk has, from its first chunk on.
        val out = ArrayList<Span>(count.toInt())
        var run = 0
        var sample = 0L
        for (chunk in 0 until count.toInt()) {
            while (run + 1 < runCount && u32(runs.body + 8 + (run + 1) * 12) <= chunk + 1) run++
            val samples = u32(runs.body + 8 + run * 12 + 4)
            var length = 0L
            if (sameSize > 0) {
                length = sameSize * samples
                if (length < 0) refuse()
            } else {
                for (n in sample until sample + samples) {
                    val row = sizes.body + 12 + n * 4
                    if (row + 4 > sizes.end) refuse()
                    length += u32(row.toInt())
                }
                sample += samples
            }
            val row = chunks.body + 8 + chunk * wide
            val start = if (wide == 4) u32(row) else u64(row)
            if (start > Long.MAX_VALUE - length) refuse()
            out += Span(start, start + length, longer)
        }
        return out
    }

    /**
     * Keeps what plays inside an index box, and blanks the rest: user data (where phones put the
     * location), metadata, and boxes nobody knows.
     */
    private fun cleanBoxes(parent: Box) {
        var at = parent.body
        while (at < parent.end) {
            // QuickTime may close a list with a few zeros.
            if (parent.end - at < 8) {
                if ((at until parent.end).any { b[it] != 0.toByte() }) refuse()
                return
            }
            val box = boxAt(at, parent.end)
            when (val path = "${parent.kind}/${box.kind}") {
                "moov/trak", "trak/mdia", "mdia/minf", "moof/traf",
                "minf/stbl", "minf/dinf", "minf/gmhd", "moov/mvex" -> cleanBoxes(box)
                "dinf/dref" -> forgetPaths(box)
                // The kind of track stays. Its name can be the camera's.
                "mdia/hdlr", "minf/hdlr" -> b.fill(0, minOf(box.body + 24, box.end), box.end)
                // When it was made and changed: zero means not known.
                "moov/mvhd", "trak/tkhd", "mdia/mdhd" -> {
                    val end = box.body + 4 + timesAt(box.body)
                    if (end > box.end) refuse()
                    b.fill(0, box.body + 4, end)
                }
                else -> if (path !in PLAYS) blank(at, box)
            }
            at = box.end
        }
    }

    /** Everything is in the file itself, so where it once was, a path on someone's computer, isn't needed. */
    private fun forgetPaths(dref: Box) {
        var at = dref.body + 8
        while (dref.end - at >= 8) {
            val entry = boxAt(at, dref.end)
            if (entry.body + 4 < entry.end) b.fill(0, entry.body + 4, entry.end)
            at = entry.end
        }
    }

    private fun blank(at: Int, box: Box) {
        "free".forEachIndexed { i, c -> b[at + 4 + i] = c.code.toByte() }
        b.fill(0, box.body, box.end)
    }

    /** How long the two times in a header are, going by the version it starts with. */
    private fun timesAt(at: Int): Int {
        if (at >= b.size) refuse()
        return if (b[at] == 1.toByte()) 16 else 8
    }

    /** The box at [at], which has to end by [end]. */
    private fun boxAt(at: Int, end: Int): Box {
        if (end - at < 8) refuse()
        val size = u32(at)
        val (body, length) = when (size) {
            // To the end of the file.
            0L -> at + 8 to (end - at).toLong()
            // The size didn't fit, so it follows the name.
            1L -> at + 16 to u64(at + 8)
            else -> at + 8 to size
        }
        if (length > end - at || body > at + length) refuse()
        return Box(b.name(at + 4), body, at + length.toInt())
    }

    /** The first [name] box directly inside [parent]. */
    private fun child(parent: Box, name: String): Box? {
        var at = parent.body
        while (parent.end - at >= 8) {
            val box = boxAt(at, parent.end)
            if (box.kind == name) return box
            at = box.end
        }
        return null
    }

    private inline fun forEachBox(parent: Box, action: (Int, Box) -> Unit) {
        var at = parent.body
        while (parent.end - at >= 8) {
            val box = boxAt(at, parent.end)
            action(at, box)
            at = box.end
        }
    }

    private fun u32(at: Int): Long {
        if (at < 0 || at > b.size - 4) refuse()
        return (0 until 4).fold(0L) { n, i -> (n shl 8) or (b[at + i].toLong() and 0xff) }
    }

    private fun u64(at: Int): Long {
        val high = u32(at)
        if (high > Int.MAX_VALUE) refuse()
        return (high shl 32) or u32(at + 4)
    }

    private companion object {
        val PICTURE = setOf("vide", "auxv", "pict")
        val SOUND = setOf("soun", "clcp")

        /** What playback needs, as parent/box. */
        val PLAYS = buildSet {
            for (kind in listOf("iods", "ctab")) add("moov/$kind")
            for (kind in listOf("mehd", "trex")) add("mvex/$kind")
            for (kind in listOf("edts", "tref", "tapt", "load", "clip", "matt")) add("trak/$kind")
            add("mdia/elng")
            add("moof/mfhd")
            for (kind in listOf("tfhd", "tfdt", "trun", "sbgp", "sgpd", "subs", "saiz", "saio", "senc")) add("traf/$kind")
            for (kind in listOf("vmhd", "smhd", "hmhd", "nmhd", "sthd")) add("minf/$kind")
            add("gmhd/gmin")
            for (kind in listOf(
                "stsd", "stts", "ctts", "cslg", "stsc", "stsz", "stz2", "stco", "co64", "stss", "stps", "stsh",
                "sdtp", "stdp", "padb", "sbgp", "sgpd", "subs", "saiz", "saio"
            )) add("stbl/$kind")
        }
    }
}

/**
 * Zeroes what is between the samples: some dashcams put positions there, where no track points to
 * them. A [Span.longer] one is kept up to the next sample.
 */
internal fun forgetStrays(b: ByteArray, media: List<Span>, kept: List<Span>, others: List<Span>) {
    val starts = (kept + others).map { it.start }.toLongArray().also { it.sort() }
    val keep = kept.sortedBy { it.start }.map { span ->
        if (!span.longer) return@map span
        val found = starts.binarySearch(span.start + 1)
        var next = if (found >= 0) found else -found - 1
        while (next > 0 && starts[next - 1] > span.start) next--
        val end = if (next < starts.size) starts[next] else Long.MAX_VALUE
        Span(span.start, maxOf(span.end, end))
    }
    for (part in media) {
        var at = part.start
        for (span in keep) {
            if (span.start >= part.end) break
            if (span.start > at) b.fill(0, at.toInt(), span.start.toInt())
            at = maxOf(at, span.end)
        }
        if (at < part.end) b.fill(0, at.toInt(), part.end.toInt())
    }
}
