package com.personalaiagent.core

/**
 * Matching for the in-chat search box.
 *
 * Searching Arabic with a plain `contains` is useless in practice: people type
 * «احمد» for «أحمد», «مصطفي» for «مصطفى», and rarely write the diacritics that
 * the model output sometimes carries. This folds both sides to one canonical
 * form before comparing, and keeps a map back to the original text so a result
 * can show a real snippet instead of a normalised one.
 */
object SearchText {

    private const val DIACRITICS_START = '\u0610'
    private const val DIACRITICS_END = '\u065F'
    private const val TATWEEL = '\u0640'

    /**
     * Folds [text] into its comparison form and remembers where each folded
     * character came from.
     */
    private fun fold(text: String): Pair<String, IntArray> {
        val out = StringBuilder(text.length)
        val origin = ArrayList<Int>(text.length)
        for (index in text.indices) {
            val raw = text[index]
            if (raw in DIACRITICS_START..DIACRITICS_END || raw == TATWEEL || raw == '\u0670') continue
            val folded = when (raw) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى', 'ئ' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                else -> raw
            }
            out.append(folded.lowercaseChar())
            origin.add(index)
        }
        return out.toString() to origin.toIntArray()
    }

    /** Index in the **original** text, or -1. */
    fun indexOf(haystack: String, needle: String): Int {
        if (needle.isBlank()) return -1
        val (foldedHay, origin) = fold(haystack)
        val (foldedNeedle, _) = fold(needle)
        if (foldedNeedle.isEmpty()) return -1
        val at = foldedHay.indexOf(foldedNeedle)
        return if (at < 0) -1 else origin[at]
    }

    fun contains(haystack: String, needle: String): Boolean = indexOf(haystack, needle) >= 0

    /** A one-line context around the match, with ellipses where text was cut. */
    fun snippet(text: String, needle: String, radius: Int = 42): String {
        val at = indexOf(text, needle)
        if (at < 0) return text.take(radius * 2)
        val start = (at - radius).coerceAtLeast(0)
        val end = (at + needle.length + radius).coerceAtMost(text.length)
        val body = text.substring(start, end).replace('\n', ' ').trim()
        return (if (start > 0) "… " else "") + body + (if (end < text.length) " …" else "")
    }
}
