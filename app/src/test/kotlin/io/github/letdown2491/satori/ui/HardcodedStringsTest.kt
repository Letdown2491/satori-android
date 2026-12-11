package io.github.letdown2491.satori.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Fails when UI or view model code holds English text that people will see or hear. Visible
 * text belongs in strings.xml so every language gets it (#67), and dates, times and sizes go
 * through ui/util/TimeFormat.kt or Android's formatters.
 *
 * Three checks, from narrow to broad:
 * 1. A literal passed straight to Text(...), a content description, an icon, a prompt, a toast
 *    or a view model message.
 * 2. Any literal with two or more words, however it reaches the screen.
 * 3. In UI code, a word returned from a `when` branch or an `if`/`else`, the usual way a
 *    label is picked before it is shown.
 *
 * Text that is the same in every language, or never shown, is allowed below, each with why.
 */
class HardcodedStringsTest {

    private val sourceRoot = File("src/main/kotlin/io/github/letdown2491/satori")

    /** Literals that are the same in every language, or never shown. */
    private val allowed = setOf(
        // Product and protocol names.
        "Satori", "Nostr", "Lightning", "Bitcoin", "NWC", "ID", "JSON", "DM", "YouTube", "NIP",
        // Built-in theme names, which stay in English like other product names.
        "One Dark", "Tokyo Night",
        // Never shown: media categories, file extensions and payment target type ids.
        "image", "video", "audio", "jpg", "png", "gif", "webp", "heic", "heif", "bin", "iban", "bitcoin",
        // Never shown: words matched inside relay notices and wallet errors, and a log label.
        "slow down", "too many", "not supported", "relay lists",
    )

    /** Example input, raw identifiers and protocol terms, which are never words to translate. */
    private val allowedPrefixes = listOf(
        "npub", "bc1q", "https://", "nostr+walletconnect://", "nostr:", "chat.wisp.talk", "Satori v", "kind ",
    )

    /** Lines whose literals are never shown: comments, logs, checks, keys and animation labels. */
    private val skipLine = Regex(
        """^\s*(//|\*|/\*|import |@)|\bLog\.[a-z]\(|\bTAG\b|const val|\brequire\(|\bcheck\(|\berror\(|""" +
            """Exception\(|\blabel = "|\bkey = |contentType = |Regex\(|\.toRegex\(|SimpleDateFormat\(|""" +
            """DiagnosticLogger|\bput(?:Boolean|String|Int|Long)\("""
    )

    private val direct = listOf(
        Regex("""\bText\(\s*(?:text\s*=\s*)?"([^"$]*[A-Za-z][^"]*)""""),
        Regex("""\bcontentDescription\s*=\s*(?:[^"\n]*?\?:\s*)?"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\bIcon\([^,()]+(?:\([^()]*\))?,\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\b(?:promptText|placeholderText)\s*=\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\bToast\.makeText\([^,]+,\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\b_(?:error|sendError|uploadProgress|uploading)\.value\s*=\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\b(?:text|detail)\s*=\s*"([^"]*[A-Za-z][^"]*)""""),
        Regex("""\b(?:text|title|label)\s*=\s*\{\s*Text\(\s*"([^"]*[A-Za-z][^"]*)""""),
    )
    private val literal = Regex(""""([^"\\\n]*(?:\\.[^"\\\n]*)*)"""")
    private val branchLiteral = Regex("""(?:->|\belse|\bif \([^)]*\))\s*"([^"\\\n]*(?:\\.[^"\\\n]*)*)"""")
    private val twoWords = Regex("""\p{L}{2,}[ ,:;!?]+\p{L}{2,}""")

    /** The literal with templates, escapes and format codes taken out. */
    private fun bare(literal: String): String = literal
        .replace(Regex("""\$\{[^}]*\}?"""), " ")
        .replace(Regex("""\$[A-Za-z_][A-Za-z0-9_.]*"""), " ")
        .replace(Regex("""\\u[0-9A-Fa-f]{4}"""), " ")
        .replace(Regex("""%[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]"""), " ")

    private fun hasWords(literal: String): Boolean = Regex("""\p{L}{2,}""").containsMatchIn(bare(literal))

    private fun isAllowed(literal: String): Boolean =
        literal.trim() in allowed || allowedPrefixes.any { literal.startsWith(it) } || "://" in literal ||
            Regex("""^[a-z_]+/\$""").containsMatchIn(literal) || // a navigation route
            Regex("""^[a-z]+_\$""").containsMatchIn(literal) || // a list item key
            "=\${" in literal || literal.startsWith("Mozilla/") || // diagnostics and the User-Agent
            Regex("""^[\w.+-]+/[\w.+-]+$""").matches(literal) || // a MIME type
            Regex("""^[yMdEjmHhsa]+$""").matches(literal) // a date pattern skeleton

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
            val name = file.relativeTo(sourceRoot).invariantSeparatorsPath
            val isUi = name.startsWith("ui/") || name == "Navigation.kt"
            val text = file.readText()
            val fromDirect = direct.flatMap { pattern ->
                pattern.findAll(text).mapNotNull { match ->
                    val value = match.groupValues[1]
                    val line = text.substring(0, match.groups[1]!!.range.first).count { it == '\n' } + 1
                    "$name:$line \"$value\"".takeIf { hasWords(value) && !isAllowed(value) }
                }.toList()
            }
            val fromLines = text.lines().flatMapIndexed { i, line ->
                if (skipLine.containsMatchIn(line)) return@flatMapIndexed emptyList()
                val words = literal.findAll(line).map { it.groupValues[1] }
                    .filter { twoWords.containsMatchIn(bare(it)) }
                val branches = if (isUi) branchLiteral.findAll(line).map { it.groupValues[1] }
                    .filter { hasWords(it) && bare(it) != bare(it).uppercase() } else emptySequence()
                (words + branches).filterNot { isAllowed(it) }.map { "$name:${i + 1} \"$it\"" }.toList()
            }
            fromDirect + fromLines
        }.distinct().sorted()

        assertTrue(
            "Visible text should come from strings.xml (see #67):\n" + hits.joinToString("\n"),
            hits.isEmpty()
        )
    }
}
