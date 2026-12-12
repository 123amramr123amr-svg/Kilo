package com.personalaiagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The PDF page itself needs a device, but the rulebook that decides what a line
 * *is* is pure, so it is pinned here.
 */
class PdfMarkdownTest {

    private fun blocks(source: String) = PdfMarkdown.parse(source)

    @Test
    fun `headings of every level and deep ones fold into h3`() {
        val result = blocks(
            """
            # Report
            ## Section
            ### Detail
            #### Even deeper
            """.trimIndent(),
        )
        assertEquals(
            listOf(PdfStyle.HEADING1, PdfStyle.HEADING2, PdfStyle.HEADING3, PdfStyle.HEADING3),
            result.map { it.style },
        )
        assertEquals(listOf("Report", "Section", "Detail", "Even deeper"), result.map { it.text })
    }

    @Test
    fun `bullets keep their nesting depth`() {
        val result = blocks(
            """
            - first
              - nested
                - deeper
            * starred
            + plussed
            """.trimIndent(),
        )
        assertTrue(result.all { it.style == PdfStyle.BULLET })
        assertEquals(listOf("first", "nested", "deeper", "starred", "plussed"), result.map { it.text })
        assertEquals(listOf(0, 1, 2, 0, 0), result.map { it.level })
    }

    @Test
    fun `numbered items keep the number they were written with`() {
        val result = blocks(
            """
            1. Think
            2) Then write
            """.trimIndent(),
        )
        assertEquals(listOf(PdfStyle.NUMBERED, PdfStyle.NUMBERED), result.map { it.style })
        assertEquals(listOf("1. Think", "2) Then write"), result.map { it.text })
    }

    @Test
    fun `a fenced block is code - its lines are not parsed as markdown`() {
        val result = blocks(
            """
            Intro.

            ```
            # not a heading
            - not a bullet
            print("hi")
            ```

            After.
            """.trimIndent(),
        )
        assertEquals(listOf(PdfStyle.BODY, PdfStyle.CODE, PdfStyle.BODY), result.map { it.style })
        assertEquals("# not a heading\n- not a bullet\nprint(\"hi\")", result[1].text)
    }

    @Test
    fun `an unclosed fence still renders what follows as code`() {
        val result = blocks("text\n```\ncode only")
        assertEquals(PdfStyle.CODE, result.last().style)
        assertEquals("code only", result.last().text)
    }

    @Test
    fun `rules are recognised`() {
        val result = blocks("above\n\n---\n\nbelow")
        assertEquals(PdfStyle.RULE, result[1].style)
        assertEquals("", result[1].text)
    }

    @Test
    fun `links keep their address and table pipes do not print as noise`() {
        val result = blocks("See [the docs](https://example.com/x) and\n| a | b |")
        assertEquals("See the docs (https://example.com/x) and", result[0].text)
        assertEquals("a  ·  b", result[1].text)
    }

    @Test
    fun `arabic text and CRLF survive untouched`() {
        val result = blocks("# تقرير\r\n\r\n- أول بند\r\n- ثاني بند\r\n")
        assertEquals(PdfStyle.HEADING1, result[0].style)
        assertEquals("تقرير", result[0].text)
        assertEquals(listOf("أول بند", "ثاني بند"), result.drop(1).map { it.text })
    }

    @Test
    fun `blank input produces nothing instead of an empty block`() {
        assertTrue(blocks("").isEmpty())
        assertTrue(blocks("\n\n   \n").isEmpty())
    }

    @Test
    fun `a huge document is cut, not rendered for an hour`() {
        val result = blocks("x".repeat(PdfMarkdown.MAX_SOURCE_CHARS + 5_000))
        assertEquals(1, result.size)
        assertTrue(result[0].text.length <= PdfMarkdown.MAX_SOURCE_CHARS)
    }
}
