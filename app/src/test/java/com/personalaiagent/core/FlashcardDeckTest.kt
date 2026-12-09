package com.personalaiagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlashcardDeckTest {

    @Test
    fun `a deck written the way the model usually writes it is read`() {
        val deck = FlashcardDeck(
            title = "Cell biology",
            cards = listOf(
                Flashcard("What is a ribosome?", "The protein factory of the cell."),
                Flashcard("What does the nucleus hold?", "The DNA."),
            ),
        )
        val parsed = FlashcardDecks.parse(FlashcardDecks.encode(deck))
        assertEquals(deck, parsed)
    }

    @Test
    fun `a bare array with short field names is accepted`() {
        val parsed = FlashcardDecks.parse("""[{"q":"2+2?","a":"4"},{"front":"3+3?","back":"6","hint":"count"}]""")
        assertEquals(2, parsed?.cards?.size)
        assertEquals(Flashcard("2+2?", "4", ""), parsed?.cards?.first())
        assertEquals("count", parsed?.cards?.last()?.hint)
    }

    @Test
    fun `a card with no answer is dropped instead of shown blank`() {
        val parsed = FlashcardDecks.parse("""{"cards":[{"q":"only a question"},{"q":"q","a":"a"}]}""")
        assertEquals(1, parsed?.cards?.size)
    }

    @Test
    fun `broken json is null, not an empty deck`() {
        assertNull(FlashcardDecks.parse("cards: nope"))
        assertNull(FlashcardDecks.parse("""{"title":"empty"}"""))
    }

    @Test
    fun `csv quotes commas, quotes and newlines`() {
        val deck = FlashcardDeck(
            "export",
            listOf(Flashcard("""What is "2, 3"?""", "A list\nwith a break", "")),
        )
        val csv = FlashcardDecks.toCsv(deck)
        assertTrue(csv.startsWith("question,answer,hint\n"))
        assertTrue(csv.contains("""What is ""2, 3""?""""))
        assertTrue(csv.contains("\"A list\nwith a break\""))
    }

    @Test
    fun `an export name is a file name, never a path`() {
        assertEquals("Cell-biology.csv", FlashcardDecks.csvFileName("Cell biology"))
        assertEquals("deck.csv", FlashcardDecks.csvFileName("  "))
        assertTrue(!FlashcardDecks.csvFileName("../escape").contains("/"))
    }
}
