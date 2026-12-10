package dev.codyncspot.ui.shell

import android.icu.text.BreakIterator
import android.icu.util.ULocale

/**
 * Keeps words whole across line breaks (#83). Chinese has no spaces, so Android may break a line between any two
 * characters: "電／腦", "核／准". ICU's dictionary word segmentation finds the words; a WORD JOINER (U+2060, invisible,
 * zero width, read by nobody) between the characters of a word leaves line breaks only between words, after spaces
 * and where punctuation allows. Android 13's phrase line breaking would do this, but the Spot runs Android 11.
 *
 * Latin words already break only at spaces, except after a hyphen: "codync-host" is joined around its hyphen. A
 * command that must stay on one line ("codync-host pair") uses a no-break space in the string itself.
 */
internal object WordKeeper {
    const val JOINER = '\u2060'
    private const val HYPHEN = '-'
    private const val SHORT_CLAUSE = 8

    fun keep(text: String): String {
        if (text.length < 2) return text
        val words = BreakIterator.getWordInstance(ULocale.TRADITIONAL_CHINESE).apply { setText(text) }
        val boundaries =
            generateSequence(words.first()) { words.next().takeIf { it != BreakIterator.DONE } }.toMutableSet()
        // A short Chinese clause reads as one phrase. Keep it whole as well as dictionary words.
        var start = 0
        text.forEachIndexed { i, c ->
            if (c in "，。、；：！？" || i == text.lastIndex) {
                val end = i + 1
                if (end - start <= SHORT_CLAUSE) boundaries.removeAll((start + 1 until end).toSet())
                start = end
            }
        }
        return buildString(text.length * 2) {
            text.forEachIndexed { i, c ->
                if (i > 0 && joins(text[i - 1], c, i in boundaries)) append(JOINER)
                append(c)
            }
        }
    }

    /** The text as written: without the joiners [keep] added. */
    fun plain(text: CharSequence): String = text.toString().replace(JOINER.toString(), "")

    private fun joins(
        before: Char,
        after: Char,
        boundary: Boolean,
    ): Boolean =
        when {
            before.isWhitespace() || after.isWhitespace() -> false
            before == HYPHEN || after == HYPHEN -> true
            else -> han(before) && han(after) && !boundary
        }

    private fun han(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN
}
