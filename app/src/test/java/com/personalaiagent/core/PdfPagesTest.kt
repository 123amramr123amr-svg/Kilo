package com.personalaiagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPagesTest {

    // ------------------------------------------------------------------ tests

    @Test
    fun `the page count comes from the page tree, not from guessing`() {
        assertEquals(3, PdfPages.pageCount(buildPdfFixture(pages = 3)))
        assertEquals(5, PdfPages.pageCount(buildPdfFixture(pages = 5)))
    }

    @Test
    fun `cutting keeps the chosen pages as pages, text included`() {
        val cut = PdfPages.cut(buildPdfFixture(pages = 3), listOf(2, 3))

        assertEquals(2, cut.pageCount)
        val text = String(cut.bytes, Charsets.ISO_8859_1)
        assertTrue("page 2 content travelled", text.contains("(Page 2 hello)"))
        assertTrue("page 3 content travelled", text.contains("(Page 3 hello)"))
        assertTrue("page 1 was not asked for", !text.contains("(Page 1 hello)"))
        // The page tree's inherited MediaBox is materialised on each copied page, so
        // the new file does not depend on a parent that no longer exists.
        assertTrue(text.contains("/MediaBox [0 0 595 842]"))
        // The font the pages draw with was copied along with them.
        assertTrue(text.contains("/BaseFont /Helvetica"))
    }

    @Test
    fun `the written cross-reference table points at the objects it claims`() {
        val cut = PdfPages.cut(buildPdfFixture(pages = 2), listOf(1))
        val text = String(cut.bytes, Charsets.ISO_8859_1)
        val startXref = text.lastIndexOf("startxref")
        assertTrue(startXref > 0)
        val xrefOffset = text.substringAfter("startxref").trim().substringBefore('\n').trim().toInt()
        assertTrue("startxref points at the table", text.startsWith("xref", xrefOffset))

        val header = text.substring(xrefOffset).lines()[1]
        val size = header.split(' ').last().toInt()
        assertTrue("the table lists every object", size >= 5)
        val lines = text.substring(xrefOffset).lines()
        for (number in 1 until size) {
            val entry = lines[2 + number]
            val offset = entry.substring(0, 10).trim().toInt()
            assertTrue(
                "entry $number points at object $number, not ${offset}",
                text.startsWith("$number 0 obj", offset),
            )
        }
    }

    @Test
    fun `merging keeps both documents in the order given`() {
        val first = PdfPages.cut(buildPdfFixture(pages = 2, label = "A"), listOf(2))
        val second = PdfPages.cut(buildPdfFixture(pages = 2, label = "B"), listOf(1, 2))
        val merged = PdfPages.merge(listOf(PdfPages.Part(first.bytes, listOf(1)), PdfPages.Part(second.bytes, listOf(1, 2))))

        assertEquals(3, merged.pageCount)
        val text = String(merged.bytes, Charsets.ISO_8859_1)
        assertTrue(text.contains("(Page A2 hello)"))
        assertTrue(text.contains("(Page B1 hello)"))
        assertTrue(text.contains("(Page B2 hello)"))
        val firstAt = text.indexOf("(Page A2 hello)")
        val secondAt = text.indexOf("(Page B1 hello)")
        assertTrue("the first part comes first", firstAt < secondAt)
    }

    @Test
    fun `a page range is read the way people type it`() {
        assertEquals(listOf(1, 2, 3), PdfPages.parseSelection("1-3", 5))
        assertEquals(listOf(1, 4), PdfPages.parseSelection("1, 4", 5))
        assertEquals(listOf(1, 2, 3, 5), PdfPages.parseSelection("1-3,5", 5))
        assertEquals(listOf(2, 4), PdfPages.parseSelection("even", 5))
        assertEquals(listOf(1, 3, 5), PdfPages.parseSelection("odd", 5))
        assertEquals("Arabic-Indic digits work too", listOf(1, 2), PdfPages.parseSelection("١-٢", 5))
        assertEquals("no spaces needed", listOf(2), PdfPages.parseSelection("2", 5))
    }

    @Test
    fun `a range that points outside the file is rejected, not trimmed`() {
        assertNull("page 9 does not exist", PdfPages.parseSelection("9", 5))
        assertNull(PdfPages.parseSelection("3-7", 5))
        assertNull(PdfPages.parseSelection("", 5))
        assertNull(PdfPages.parseSelection("two", 5))
        assertNull(PdfPages.parseSelection("1-3", 0))
    }

    @Test
    fun `a selection is printed back as a compact range`() {
        assertEquals("1-3, 5", PdfPages.formatSelection(listOf(1, 2, 3, 5)))
        assertEquals("2", PdfPages.formatSelection(listOf(2, 2)))
        assertEquals("", PdfPages.formatSelection(emptyList()))
    }

    @Test
    fun `an encrypted file is refused instead of half-cut`() {
        val error = assertThrows(PdfPagesException::class.java) {
            PdfPages.cut(buildPdfFixture(pages = 2, encrypted = true), listOf(1))
        }
        assertEquals("encrypted", error.reason)
    }

    @Test
    fun `something that is not a pdf is refused with the right reason`() {
        val error = assertThrows(PdfPagesException::class.java) { PdfPages.pageCount("hello".toByteArray()) }
        assertEquals("not_pdf", error.reason)
    }

    @Test
    fun `asking for a page that does not exist fails loudly`() {
        val error = assertThrows(PdfPagesException::class.java) {
            PdfPages.cut(buildPdfFixture(pages = 2), listOf(3))
        }
        assertEquals("page_out_of_range", error.reason)
    }
}
