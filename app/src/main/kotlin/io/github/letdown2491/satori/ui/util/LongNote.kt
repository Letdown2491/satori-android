package io.github.letdown2491.satori.ui.util

import java.text.BreakIterator
import kotlin.math.ceil

/**
 * Long posts in lists, following the shared design (satori-desktop
 * docs/design.md, Long posts, and its `views/long_note.rs`). A post whose
 * text runs past about [LONG_LINES] lines shows its first [SHOWN_LINES],
 * faded, with Show more. Its media, link previews and quotes still show
 * below it, even when their links are in the hidden text.
 *
 * The cut keeps a little more than is shown ([KEEP_LINES]) and the card
 * clamps the rest by height, so a narrow screen, which wraps more, still
 * shows about twelve full lines. Lines are estimated from [perLine]; the
 * estimate only has to be close, because the threshold leaves room.
 */
object LongNote {
    /**
     * The line height of [style] in sp. Quoted posts and the opened post set theirs in em, which
     * can't be converted to dp directly and crashed the app (1.6.0), so it's resolved against the
     * font size first.
     */
    fun lineHeightSp(style: androidx.compose.ui.text.TextStyle): androidx.compose.ui.unit.TextUnit {
        val lh = style.lineHeight
        return when {
            lh.isSp -> lh
            lh.isEm -> style.fontSize * lh.value
            else -> style.fontSize * 1.4f
        }
    }

    /** Posts estimated longer than this are shortened, so Show more always reveals several lines. */
    const val LONG_LINES = 18f
    /** What a shortened post shows. */
    const val SHOWN_LINES = 12f
    /** What the cut keeps: a little over [SHOWN_LINES], so the height clamp ends the text. */
    private const val KEEP_LINES = 15f
    /** A blank line is a paragraph gap: less than a line of text. */
    private const val GAP = 0.75f

    /**
     * Where to cut [text], or null when it isn't long. [perLine] is how many
     * character cells fit on a line. [folded] says which trimmed lines render
     * outside the text (a media link, a link preview, a quoted post), so they
     * cost nothing.
     */
    fun cut(text: String, perLine: Int, folded: (String) -> Boolean = ::isBlockLine): Int? {
        val per = perLine.coerceAtLeast(8).toFloat()
        fun cost(line: String): Float {
            val t = line.trim()
            return when {
                t.isEmpty() -> GAP
                folded(t) -> 0f
                else -> ceil(cells(t) / per).coerceAtLeast(1f)
            }
        }
        val total = text.split('\n').sumOf { cost(it).toDouble() }
        if (total <= LONG_LINES) return null
        var used = 0f
        var pos = 0
        for (line in splitInclusive(text)) {
            val c = cost(line)
            if (used + c <= KEEP_LINES) {
                used += c
                pos += line.length
                continue
            }
            val room = ((KEEP_LINES - used) * per).toInt()
            val at = pos + cutLine(line.trimEnd('\n'), room)
            return text.substring(0, at).trimEnd().length
        }
        return null
    }

    /**
     * A line that renders as a block of its own rather than as text: a link
     * on its own line (media or a link preview) or a quoted post or article.
     */
    fun isBlockLine(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return false
        val lower = t.lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("nostr:note1") || lower.startsWith("nostr:nevent1") ||
            lower.startsWith("nostr:naddr1")
    }

    /**
     * What a collapsed post shows: the text before [cut] without its block
     * lines, and every block line of the whole post, in order, to show
     * below the text.
     */
    fun split(text: String, cut: Int): Pair<String, String> {
        val shown = text.substring(0, cut).split('\n').filterNot(::isBlockLine)
            .joinToString("\n").trimEnd()
        val blocks = text.split('\n').filter(::isBlockLine).joinToString("\n") { it.trim() }
        return shown to blocks
    }

    private fun splitInclusive(text: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val nl = text.indexOf('\n', start)
            val end = if (nl < 0) text.length else nl + 1
            out += text.substring(start, end)
            start = end
        }
        return out
    }

    /**
     * Where to cut one line so it fills about [room] cells: at a space when
     * one is near, else between whole characters (text without spaces, one
     * huge word). Never inside a link, a mention or a custom emoji.
     */
    private fun cutLine(line: String, room: Int): Int {
        var used = 0
        var at = line.length
        val it = BreakIterator.getCharacterInstance().apply { setText(line) }
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            used += cells(line.substring(start, end))
            if (used > room) {
                at = start
                break
            }
            start = end
            end = it.next()
        }
        if (at >= line.length) return line.length
        val space = line.substring(0, at).indexOfLast { it.isWhitespace() }
        val tokenStart = if (space < 0) 0 else space + 1
        // A space in the last third of the room: cut there, between words.
        if (tokenStart > 0 && tokenStart * 3 >= at * 2) return tokenStart
        val token = line.substring(tokenStart)
            .split(Regex("\\s"), limit = 2)[0]
            .trimStart { !it.isLetterOrDigit() && it != ':' }
        return if (protected(token)) tokenStart else at
    }

    /** A token that must stay whole: cut in two it would show as broken text. */
    private fun protected(token: String): Boolean {
        val lower = token.lowercase()
        return listOf("http://", "https://", "nostr:", "npub1", "nprofile1", "note1", "nevent1", "naddr1")
            .any { lower.startsWith(it) } ||
            (token.startsWith(':') && token.drop(1).contains(':'))
    }

    /**
     * How many character cells [s] takes: two for each wide character
     * (CJK, fullwidth forms, most emoji), one otherwise.
     */
    internal fun cells(s: String): Int {
        val it = BreakIterator.getCharacterInstance().apply { setText(s) }
        var n = 0
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            val g = s.substring(start, end)
            var i = 0
            var wide = false
            while (i < g.length) {
                val c = g.codePointAt(i)
                if (isWide(c)) { wide = true; break }
                i += Character.charCount(c)
            }
            n += if (wide) 2 else 1
            start = end
            end = it.next()
        }
        return n
    }

    private fun isWide(c: Int): Boolean =
        c in 0x1100..0x115F || c in 0x2E80..0xA4CF || c in 0xAC00..0xD7A3 ||
            c in 0xF900..0xFAFF || c in 0xFE30..0xFE4F || c in 0xFF00..0xFF60 ||
            c in 0xFFE0..0xFFE6 || c in 0x1F300..0x1FAFF || c in 0x20000..0x3FFFD
}
