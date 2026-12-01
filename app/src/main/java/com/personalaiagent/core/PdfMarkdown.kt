package com.personalaiagent.core

/**
 * Turns plain text / light markdown into the blocks a PDF page is made of.
 *
 * Deliberately free of Android imports: the whole parsing rulebook is unit
 * tested on the JVM, and [com.personalaiagent.platform.PdfWriter] only draws
 * what this produces.
 */
enum class PdfStyle { TITLE, HEADING1, HEADING2, HEADING3, BODY, BULLET, NUMBERED, CODE, RULE }

/**
 * One paragraph of the document. [level] is the indentation depth of a bullet or
 * numbered item (0 = top level), and is 0 for everything else.
 */
data class PdfBlock(val style: PdfStyle, val text: String, val level: Int = 0)

object PdfMarkdown {

    /** Anything longer than this is cut: a phone PDF is not a book. */
    const val MAX_SOURCE_CHARS = 400_000

    private val RULE = Regex("^(-{3,}|\\*{3,}|_{3,})$")
    private val NUMBERED = Regex("^(\\d{1,3})[.)]\\s+(.*)$")
    private val LINK = Regex("\\[([^\\]]+)]\\(([^)\\s]+)\\)")

    fun parse(source: String): List<PdfBlock> {
        val blocks = mutableListOf<PdfBlock>()
        val code = StringBuilder()
        var inCode = false

        fun flushCode() {
            val body = code.toString().trimEnd('\n')
            if (body.isNotBlank()) blocks += PdfBlock(PdfStyle.CODE, body)
            code.setLength(0)
        }

        val text = source.replace("\r\n", "\n").replace('\r', '\n').take(MAX_SOURCE_CHARS)
        for (raw in text.split('\n')) {
            val line = raw.trimEnd()
            val trimmed = line.trimStart()

            if (trimmed.startsWith("```")) {
                if (inCode) {
                    flushCode()
                    inCode = false
                } else {
                    inCode = true
                }
                continue
            }
            if (inCode) {
                code.append(line).append('\n')
                continue
            }
            if (trimmed.isEmpty()) continue

            val indent = line.length - trimmed.length
            val level = (indent / 2).coerceIn(0, 4)

            when {
                trimmed.startsWith("#### ") ->
                    blocks += PdfBlock(PdfStyle.HEADING3, clean(trimmed.removePrefix("#### ")))
                trimmed.startsWith("### ") ->
                    blocks += PdfBlock(PdfStyle.HEADING3, clean(trimmed.removePrefix("### ")))
                trimmed.startsWith("## ") ->
                    blocks += PdfBlock(PdfStyle.HEADING2, clean(trimmed.removePrefix("## ")))
                trimmed.startsWith("# ") ->
                    blocks += PdfBlock(PdfStyle.HEADING1, clean(trimmed.removePrefix("# ")))
                RULE.matches(trimmed) -> blocks += PdfBlock(PdfStyle.RULE, "")
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") ->
                    blocks += PdfBlock(PdfStyle.BULLET, clean(trimmed.substring(2)), level)
                NUMBERED.matches(trimmed) -> blocks += PdfBlock(PdfStyle.NUMBERED, clean(trimmed), level)
                else -> blocks += PdfBlock(PdfStyle.BODY, clean(trimmed), level)
            }
        }
        flushCode()
        return blocks
    }

    /**
     * Links keep their address in brackets so a printed page is still usable, and
     * table pipes are dropped instead of printing as noise.
     */
    private fun clean(raw: String): String = LINK.replace(raw) { "${it.groupValues[1]} (${it.groupValues[2]})" }
        .trim()
        .removeSurrounding("|")
        .replace(Regex("\\s*\\|\\s*"), "  ·  ")
        .trim()
}
