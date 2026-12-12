package com.personalaiagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyScheduleTest {

    private val day = 24L * 60L * 60L * 1000L
    private val now = 1_700_000_000_000L
    private val card = Flashcard("What is 2+2?", "4")

    @Test
    fun `a card that was never studied is due immediately`() {
        val due = StudySchedule.dueIndices(listOf(card), DeckProgress(), now)
        assertEquals(listOf(0), due)
    }

    @Test
    fun `good answers grow the interval 1 then 3 then by the ease`() {
        var state = StudySchedule.review(null, Rating.GOOD, now)
        assertEquals("first good answer: tomorrow", 1, state.intervalDays)
        state = StudySchedule.review(state, Rating.GOOD, now)
        assertEquals("second: three days", 3, state.intervalDays)
        state = StudySchedule.review(state, Rating.GOOD, now)
        assertEquals("third: three days times ease 2.5", 7, state.intervalDays)
        assertEquals(now + 7 * day, state.dueAt)
    }

    @Test
    fun `easy answers stretch further and raise the ease`() {
        val first = StudySchedule.review(null, Rating.EASY, now)
        assertEquals(2, first.intervalDays)
        assertEquals(CardProgress.EASE_DEFAULT + 150, first.easePermille)
        val second = StudySchedule.review(first, Rating.EASY, now)
        assertEquals(6, second.intervalDays)
        val third = StudySchedule.review(second, Rating.EASY, now)
        assertTrue("6 days times 2.65 times 1.3", third.intervalDays >= 20)
    }

    @Test
    fun `again resets the card, lowers the ease and keeps it due now`() {
        var state = StudySchedule.review(null, Rating.GOOD, now)
        state = StudySchedule.review(state, Rating.GOOD, now)
        val again = StudySchedule.review(state, Rating.AGAIN, now)
        assertEquals(0, again.reviews)
        assertEquals(0, again.intervalDays)
        assertEquals(now, again.dueAt)
        assertEquals(CardProgress.EASE_DEFAULT - 200, again.easePermille)
    }

    @Test
    fun `the ease never leaves its floor or ceiling`() {
        var easy = CardProgress(easePermille = CardProgress.EASE_MAX)
        repeat(5) { easy = StudySchedule.review(easy, Rating.EASY, now) }
        assertEquals(CardProgress.EASE_MAX, easy.easePermille)

        var hard = CardProgress(easePermille = CardProgress.EASE_MIN)
        repeat(5) { hard = StudySchedule.review(hard, Rating.AGAIN, now) }
        assertEquals(CardProgress.EASE_MIN, hard.easePermille)
    }

    @Test
    fun `intervals are capped so a deck does not disappear for years`() {
        var state = CardProgress(reviews = 9, intervalDays = 300, easePermille = CardProgress.EASE_MAX)
        state = StudySchedule.review(state, Rating.EASY, now)
        assertEquals(StudySchedule.MAX_INTERVAL_DAYS, state.intervalDays)
    }

    @Test
    fun `only due cards are offered, and the next due date is known`() {
        val deck = listOf(card, Flashcard("Capital of France?", "Paris"))
        val progress = DeckProgress(
            cards = mapOf(
                card.question to StudySchedule.review(null, Rating.GOOD, now),
                "Capital of France?" to CardProgress(reviews = 1, intervalDays = 4, dueAt = now + 4 * day),
            ),
        )
        assertEquals("nothing is due today", emptyList<Int>(), StudySchedule.dueIndices(deck, progress, now))
        assertEquals(listOf(0), StudySchedule.dueIndices(deck, progress, now + 2 * day))
        assertEquals(now + day, StudySchedule.nextDueAt(deck, progress, now))
    }

    @Test
    fun `progress survives a round trip and broken json means nothing reviewed`() {
        val progress = StudySchedule.withReview(DeckProgress(), card, Rating.GOOD, now)
        val restored = StudySchedule.decode(StudySchedule.encode(progress))
        assertEquals(progress, restored)
        assertEquals(DeckProgress(), StudySchedule.decode("not json at all"))
        assertEquals("flashcards/deck.progress.json", StudySchedule.progressPath("flashcards/deck.json"))
    }

    @Test
    fun `a card due now has no next due date`() {
        assertNull(StudySchedule.nextDueAt(listOf(card), DeckProgress(), now))
    }
}
