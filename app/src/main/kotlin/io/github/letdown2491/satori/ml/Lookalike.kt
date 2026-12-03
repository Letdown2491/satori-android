package io.github.letdown2491.satori.ml

import java.lang.Character.UnicodeScript
import java.util.Locale

/**
 * Lookalike letters: Cyrillic, Greek, Cherokee and Armenian letters that imitate Latin ones,
 * as in "ClaiᎷ yՕur frЕe SΟL". Spam uses them to slip past word filters.
 *
 * Shared with satori-desktop (`crates/core/src/filter.rs`, D110). Keep the two in step.
 */
object Lookalike {
    /** Mixed-script words before a note reads as lookalike spam. */
    const val MIXED_WORDS_TO_FLAG = 2

    /**
     * Maps a lookalike letter to the Latin letter it imitates. A curated subset of Unicode's
     * confusables table (UTS #39): the letters spam actually uses, plus fullwidth ASCII.
     * Other characters pass through.
     */
    private fun foldChar(c: Char): Char = when (c) {
        in 'Ａ'..'Ｚ' -> 'A' + (c - 'Ａ')
        in 'ａ'..'ｚ' -> 'a' + (c - 'ａ')
        in '０'..'９' -> '0' + (c - '０')
        // Cyrillic
        'А' -> 'A'; 'В' -> 'B'; 'Е', 'Ё' -> 'E'; 'К' -> 'K'; 'М' -> 'M'; 'Н' -> 'H'
        'О' -> 'O'; 'Р' -> 'P'; 'С' -> 'C'; 'Т' -> 'T'; 'Х' -> 'X'; 'У', 'Ү' -> 'Y'
        'Ѕ' -> 'S'; 'І', 'Ӏ' -> 'I'; 'Ј' -> 'J'; 'Ԛ' -> 'Q'; 'Ԝ' -> 'W'; 'Һ' -> 'h'
        'а' -> 'a'; 'е', 'ё' -> 'e'; 'о' -> 'o'; 'р' -> 'p'; 'с' -> 'c'; 'у', 'ү' -> 'y'
        'х' -> 'x'; 'ѕ' -> 's'; 'і' -> 'i'; 'ј' -> 'j'; 'һ' -> 'h'; 'ԁ' -> 'd'
        'ԛ' -> 'q'; 'ԝ' -> 'w'; 'ӏ' -> 'l'; 'к' -> 'k'
        // Greek
        'Α' -> 'A'; 'Β' -> 'B'; 'Ε' -> 'E'; 'Ζ' -> 'Z'; 'Η' -> 'H'; 'Ι' -> 'I'
        'Κ' -> 'K'; 'Μ' -> 'M'; 'Ν' -> 'N'; 'Ο' -> 'O'; 'Ρ' -> 'P'; 'Τ' -> 'T'
        'Υ' -> 'Y'; 'Χ' -> 'X'; 'α' -> 'a'; 'ε' -> 'e'; 'ι' -> 'i'; 'κ' -> 'k'
        'ν' -> 'v'; 'ο' -> 'o'; 'ρ' -> 'p'; 'υ' -> 'u'; 'χ' -> 'x'; 'γ' -> 'y'
        // Cherokee
        'Ꭰ' -> 'D'; 'Ꭱ' -> 'R'; 'Ꭲ' -> 'T'; 'Ꭵ' -> 'i'; 'Ꭹ' -> 'Y'; 'Ꭺ' -> 'A'
        'Ꭻ' -> 'J'; 'Ꭼ' -> 'E'; 'Ꮃ' -> 'W'; 'Ꮇ' -> 'M'; 'Ꮋ' -> 'H'; 'Ꮍ' -> 'Y'
        'Ꮐ' -> 'G'; 'Ꮒ' -> 'h'; 'Ꮓ' -> 'Z'; 'Ꮟ' -> 'b'; 'Ꮥ', 'Ꮪ' -> 'S'; 'Ꮩ' -> 'V'
        'Ꮮ' -> 'L'; 'Ꮯ' -> 'C'; 'Ꮲ' -> 'P'; 'Ꮶ' -> 'K'; 'Ᏼ' -> 'B'
        // Armenian
        'Օ' -> 'O'; 'օ' -> 'o'; 'ս' -> 'u'; 'ո' -> 'n'; 'հ' -> 'h'; 'ց' -> 'g'; 'զ' -> 'q'
        else -> c
    }

    /** Lookalikes turned into the Latin letters they imitate, then lowercased. */
    fun fold(s: String): String {
        val out = CharArray(s.length)
        for (i in s.indices) out[i] = foldChar(s[i])
        return String(out).lowercase(Locale.ROOT)
    }

    /**
     * Words that mix Latin with a lookalike script (or Cyrillic with Greek) inside one word.
     * Switching script between words ("hello мир") and Japanese next to Latin ("Nostrクライアント")
     * never count, because real multilingual text does both.
     */
    fun mixedScriptWords(content: String): Int {
        var count = 0
        var latin = false
        var cyrillic = false
        var greek = false
        var otherLookalike = false
        fun endWord() {
            if ((latin && (cyrillic || greek || otherLookalike)) || (cyrillic && greek)) count++
            latin = false; cyrillic = false; greek = false; otherLookalike = false
        }
        var i = 0
        while (i < content.length) {
            val cp = content.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetterOrDigit(cp)) {
                endWord()
                continue
            }
            if (!Character.isLetter(cp)) continue
            when (UnicodeScript.of(cp)) {
                UnicodeScript.LATIN -> latin = true
                UnicodeScript.CYRILLIC -> cyrillic = true
                UnicodeScript.GREEK -> greek = true
                UnicodeScript.CHEROKEE, UnicodeScript.ARMENIAN, UnicodeScript.COPTIC -> otherLookalike = true
                else -> {}
            }
        }
        endWord()
        return count
    }

    /** The lookalike spam signal for one note's text. */
    fun isLookalike(content: String): Boolean = mixedScriptWords(content) >= MIXED_WORDS_TO_FLAG

    /** True if [needle] appears in [hay] with no letter or digit right before or after it. */
    fun containsWord(hay: String, needle: String): Boolean {
        if (needle.isEmpty()) return false
        var from = 0
        while (true) {
            val i = hay.indexOf(needle, from)
            if (i < 0) return false
            val end = i + needle.length
            val before = i > 0 && Character.isLetterOrDigit(hay.codePointBefore(i))
            val after = end < hay.length && Character.isLetterOrDigit(hay.codePointAt(end))
            if (!before && !after) return true
            from = i + 1
        }
    }
}
