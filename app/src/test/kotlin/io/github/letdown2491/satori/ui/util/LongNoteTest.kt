package io.github.letdown2491.satori.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from satori-desktop's `views/long_note.rs` tests, at desktop's 72 cells a line. */
class LongNoteTest {
    private val per = 72
    private val none: (String) -> Boolean = { false }

    private fun lines(n: Int, width: Int) = List(n) { "x".repeat(width) }.joinToString("\n")

    @Test
    fun shortAndBorderlineNotesStayWhole() {
        assertNull(LongNote.cut("hello", per, none))
        assertNull("at the limit", LongNote.cut(lines(18, 10), per, none))
        // 9 lines that each wrap to two at the column's width.
        assertNull(LongNote.cut(lines(9, 100), per, none))
    }

    @Test
    fun longNotesAreCutAfterAboutFifteenLines() {
        val text = lines(30, 10)
        val at = assertNotNull(LongNote.cut(text, per, none))
        assertEquals(15, text.substring(0, at).lines().size)
        // One paragraph of 2,000 characters.
        val words = "word ".repeat(400)
        val cut = assertNotNull(LongNote.cut(words, per, none))
        assertTrue("$cut", cut in 1000..1080)
        assertTrue("cut between words", words.substring(0, cut).endsWith("word"))
    }

    @Test
    fun blankLinesCountAsGaps() {
        // 18 one-word lines, each followed by a blank line: 18 + 17 × 0.75.
        assertNotNull(LongNote.cut(List(18) { "a" }.joinToString("\n\n"), per, none))
        assertNull(LongNote.cut(List(10) { "a" }.joinToString("\n\n"), per, none))
    }

    @Test
    fun foldedLinesCostNothing() {
        val text = lines(10, 10) + (0 until 20).joinToString("") { "\nhttps://img.example/$it.jpg" }
        assertNull(LongNote.cut(text, per) { it.endsWith(".jpg") })
        assertNotNull(LongNote.cut(text, per, none))
        // The default treats links on their own line as blocks.
        assertNull(LongNote.cut(text, per))
    }

    @Test
    fun textWithoutSpacesIsCutBetweenCharacters() {
        val text = "日本語".repeat(400)
        val at = assertNotNull(LongNote.cut(text, per, none))
        // Wide characters take two cells: about half as many fit.
        val chars = text.substring(0, at).codePointCount(0, at)
        assertTrue("$chars", chars in 500..560)
    }

    @Test
    fun combinedEmojiAreNeverSplit() {
        val family = "👨‍👩‍👧‍👦"
        val text = family.repeat(1000)
        val at = assertNotNull(LongNote.cut(text, per, none))
        assertEquals(0, at % family.length)
    }

    @Test
    fun linksMentionsAndCustomEmojiStayWhole() {
        for (token in listOf(
            "https://example.com/a/very/long/path",
            "nostr:npub1" + "q".repeat(58),
            ":custom_emoji:"
        )) {
            // Text without spaces, so the cut can't fall back to a space,
            // with the token straddling the cut point.
            for (pad in 1050 until 1090) {
                val text = "a".repeat(pad) + " $token " + "a".repeat(2000)
                val at = assertNotNull(LongNote.cut(text, per, none))
                val kept = text.substring(0, at)
                assertTrue("$token cut at $pad", !kept.contains(token.take(3)) || kept.contains(token))
            }
        }
    }

    @Test
    fun aNarrowerLineCutsSooner() {
        // 12 lines of 60 characters fit desktop's column but wrap on a phone.
        val text = lines(12, 60)
        assertNull(LongNote.cut(text, per, none))
        assertNotNull(LongNote.cut(text, 36, none))
    }

    @Test
    fun splitMovesBlocksBelowTheText() {
        val text = "intro\nhttps://img.example/a.jpg\n" + lines(30, 10) + "\nnostr:nevent1abc\nhttps://example.com/page"
        val at = assertNotNull(LongNote.cut(text, per))
        val (shown, blocks) = LongNote.split(text, at)
        assertTrue(shown.startsWith("intro\nxxxxxxxxxx"))
        assertTrue(!shown.contains("https://"))
        assertEquals("https://img.example/a.jpg\nnostr:nevent1abc\nhttps://example.com/page", blocks)
    }

    @Test
    fun blockLinesAreLinksAndQuotesOnTheirOwn() {
        assertTrue(LongNote.isBlockLine("  https://example.com/x.png "))
        assertTrue(LongNote.isBlockLine("nostr:naddr1xyz"))
        assertTrue(!LongNote.isBlockLine("see https://example.com"))
        assertTrue(!LongNote.isBlockLine("nostr:npub1xyz"))
    }

    private fun <T> assertNotNull(value: T?): T {
        assertTrue("expected a value", value != null)
        return value!!
    }

    @Test fun `line heights in em are resolved against the font size`() {
        val quoted = androidx.compose.ui.text.TextStyle(
            fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(1.4f, androidx.compose.ui.unit.TextUnitType.Em)
        )
        val h = LongNote.lineHeightSp(quoted)
        org.junit.Assert.assertTrue(h.isSp)
        org.junit.Assert.assertEquals(21f, h.value, 0.01f)
    }

    @Test fun `sp line heights are kept and missing ones get a default`() {
        val sp = androidx.compose.ui.unit.TextUnitType.Sp
        val body = androidx.compose.ui.text.TextStyle(
            fontSize = androidx.compose.ui.unit.TextUnit(16f, sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(23f, sp)
        )
        org.junit.Assert.assertEquals(23f, LongNote.lineHeightSp(body).value, 0.01f)
        val plain = androidx.compose.ui.text.TextStyle(fontSize = androidx.compose.ui.unit.TextUnit(10f, sp))
        val d = LongNote.lineHeightSp(plain)
        org.junit.Assert.assertTrue(d.isSp)
        org.junit.Assert.assertEquals(14f, d.value, 0.01f)
    }
}
