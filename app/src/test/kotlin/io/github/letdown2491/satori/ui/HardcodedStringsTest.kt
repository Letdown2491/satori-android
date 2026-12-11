package io.github.letdown2491.satori.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Fails when UI code passes an English literal where people will see or hear it.
 * Visible text belongs in strings.xml so every language gets it (#67).
 *
 * The check looks at the common ways text reaches the screen: Text(...),
 * contentDescription, Icon's description argument, prompt text, view model
 * error and progress messages, and toasts. Names that stay the same in every
 * language are allowed below.
 */
class HardcodedStringsTest {

    private val sourceRoot = File("src/main/kotlin/io/github/letdown2491/satori")

    /** Literals that are the same in every language: product and protocol names. */
    private val allowed = setOf(
        "Satori", "Nostr", "Lightning", "Bitcoin", "NWC", "ID", "JSON", "DM", "YouTube", "NIP",
    )

    /** Example input and raw identifiers, which are never words to translate. */
    private val allowedPrefixes = listOf(
        "npub", "bc1q", "https://", "nostr+walletconnect://", "nostr:", "chat.wisp.talk", "Satori v",
    )

    /** Whether a literal still has a word in it once templates, escapes and format codes are gone. */
    private fun hasWords(literal: String): Boolean {
        val bare = literal
            .replace(Regex("""\$\{[^}]*\}?"""), " ")
            .replace(Regex("""\$[A-Za-z_][A-Za-z0-9_.]*"""), " ")
            .replace(Regex("""\\u[0-9A-Fa-f]{4}"""), " ")
            .replace(Regex("""%[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]"""), " ")
        return Regex("""\p{L}{2,}""").containsMatchIn(bare)
    }

    private val patterns = listOf(
        Regex("""\bText\(\s*(?:text\s*=\s*)?"([^"$]*[A-Za-z][^"]*)""""),
        Regex("""\bcontentDescription\s*=\s*(?:[^"\n]*?\?:\s*)?"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\bIcon\([^,()]+(?:\([^()]*\))?,\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\b(?:promptText|placeholderText)\s*=\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\bToast\.makeText\([^,]+,\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\b_(?:error|sendError|uploadProgress)\.value\s*=\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\b(?:text|title|label)\s*=\s*\{\s*Text\(\s*"([^"]*[A-Za-z][^"]*)""""),
    )

    @Test
    fun `ui code takes visible text from string resources`() {
        val files = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { f ->
                val path = f.invariantSeparatorsPath
                "/ui/" in path || "/viewmodel/" in path || f.name == "Navigation.kt"
            }
            .toList()
        assertTrue("no sources found under ${sourceRoot.absolutePath}", files.isNotEmpty())

        val hits = files.flatMap { file ->
            val text = file.readText()
            patterns.flatMap { pattern ->
                pattern.findAll(text).mapNotNull { match ->
                    val literal = match.groupValues[1]
                    if (literal.trim() in allowed || !hasWords(literal)) return@mapNotNull null
                    if (allowedPrefixes.any { literal.startsWith(it) }) return@mapNotNull null
                    val line = text.substring(0, match.groups[1]!!.range.first).count { it == '\n' } + 1
                    "${file.relativeTo(sourceRoot).invariantSeparatorsPath}:$line \"$literal\""
                }.toList()
            }
        }.distinct().sorted()

        assertTrue(
            "Visible text should come from strings.xml (see #67):\n" + hits.joinToString("\n"),
            hits.isEmpty()
        )
    }
}
