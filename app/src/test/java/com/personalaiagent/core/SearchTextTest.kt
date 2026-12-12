package com.personalaiagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Arabic typing is forgiving: the same word is written with or without hamza,
 * with ة or ه, with or without diacritics. A search that only matches bytes is
 * useless, so the folding is the feature.
 */
class SearchTextTest {

    @Test
    fun `plain ascii is found case-insensitively`() {
        val index = SearchText.indexOf("Hello World", "world")
        assertEquals(6, index)
    }

    @Test
    fun `hamza forms match the bare alef`() {
        assertTrue(SearchText.contains("أحمد كتب", "احمد"))
        assertTrue(SearchText.contains("إسلام", "اسلام"))
        assertTrue(SearchText.contains("آمن", "امن"))
    }

    @Test
    fun `diacritics and tatweel are ignored`() {
        assertTrue(SearchText.contains("الحَمْدُ لله", "الحمد"))
        assertTrue(SearchText.contains("مـــهم", "مهم"))
    }

    @Test
    fun `ta marbuta and alef maqsura fold to their plain forms`() {
        assertTrue(SearchText.contains("مكتبة", "مكتبه"))
        assertTrue(SearchText.contains("على", "علي"))
    }

    @Test
    fun `the returned index points at the original, not the folded, text`() {
        val text = "كتب أحمد رسالة"
        val index = SearchText.indexOf(text, "احمد")
        assertEquals(text.indexOf("أحمد"), index)
        assertEquals("أحمد", text.substring(index, index + 4))
    }

    @Test
    fun `an empty query matches nothing instead of everything`() {
        assertEquals(-1, SearchText.indexOf("anything", ""))
        assertFalse(SearchText.contains("anything", "   "))
    }

    @Test
    fun `the snippet is a readable window around the hit`() {
        val text = "أ".repeat(200) + " هدف " + "ب".repeat(200)
        val snippet = SearchText.snippet(text, "هدف", radius = 20)
        assertTrue(snippet.contains("هدف"))
        assertTrue(snippet.length < text.length)
    }
}
