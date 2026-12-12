package com.personalaiagent.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the user said about a card after seeing the answer. */
enum class Rating { AGAIN, GOOD, EASY }

/**
 * One card's place in the schedule.
 *
 * [easePermille] is the multiplier stored as parts per thousand (2500 = 2.5), so
 * the whole schedule is integers: no rounding drift between devices, and a JSON
 * file that a human can read.
 */
@Serializable
data class CardProgress(
    val reviews: Int = 0,
    val intervalDays: Int = 0,
    val easePermille: Int = EASE_DEFAULT,
    /** Epoch millis at which this card becomes due again. */
    val dueAt: Long = 0L,
) {
    companion object {
        const val EASE_DEFAULT = 2500
        const val EASE_MIN = 1300
        const val EASE_MAX = 3000
    }
}

/** The whole deck's schedule, keyed by the card's question (stable across re-reads). */
@Serializable
data class DeckProgress(
    val cards: Map<String, CardProgress> = emptyMap(),
)

/**
 * A small, honest spaced-repetition schedule.
 *
 * It is deliberately not a full SM-2 clone with per-card hidden knobs: three
 * answers, an ease that moves slowly, and intervals that grow only when the card
 * was actually recalled. "Again" resets the card to now and makes it slightly
 * harder; "Easy" stretches it further and makes it slightly easier. Nothing is
 * stored outside the deck's own progress file, so the workspace stays the truth.
 */
object StudySchedule {

    const val MAX_INTERVAL_DAYS = 365
    private const val DAY_MILLIS = 24L * 60L * 60L * 1000L

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun review(previous: CardProgress?, rating: Rating, now: Long): CardProgress {
        val card = previous ?: CardProgress()
        return when (rating) {
            Rating.AGAIN -> card.copy(
                reviews = 0,
                intervalDays = 0,
                easePermille = (card.easePermille - 200).coerceAtLeast(CardProgress.EASE_MIN),
                // Due immediately: the point of "again" is to see it again today.
                dueAt = now,
            )
            Rating.GOOD -> {
                val ease = card.easePermille
                val interval = when (card.reviews) {
                    0 -> 1
                    1 -> 3
                    else -> ((card.intervalDays.toLong() * ease) / 1000L).toInt()
                }.coerceIn(1, MAX_INTERVAL_DAYS)
                card.copy(
                    reviews = card.reviews + 1,
                    intervalDays = interval,
                    dueAt = now + interval * DAY_MILLIS,
                )
            }
            Rating.EASY -> {
                val ease = (card.easePermille + 150).coerceAtMost(CardProgress.EASE_MAX)
                val interval = when (card.reviews) {
                    0 -> 2
                    1 -> 6
                    else -> ((card.intervalDays.toLong() * ease * 13) / 10_000L).toInt()
                }.coerceIn(1, MAX_INTERVAL_DAYS)
                card.copy(
                    reviews = card.reviews + 1,
                    intervalDays = interval,
                    easePermille = ease,
                    dueAt = now + interval * DAY_MILLIS,
                )
            }
        }
    }

    /** Cards to study now: never seen, or due. Order follows the deck. */
    fun dueIndices(cards: List<Flashcard>, progress: DeckProgress, now: Long): List<Int> =
        cards.indices.filter { index ->
            val state = progress.cards[cards[index].question]
            state == null || state.dueAt <= now
        }

    /** The soonest future review, or null when every card is due right now. */
    fun nextDueAt(cards: List<Flashcard>, progress: DeckProgress, now: Long): Long? =
        cards.mapNotNull { card -> progress.cards[card.question]?.dueAt?.takeIf { it > now } }.minOrNull()

    fun progressFor(progress: DeckProgress, card: Flashcard): CardProgress? =
        progress.cards[card.question]

    fun withReview(
        progress: DeckProgress,
        card: Flashcard,
        rating: Rating,
        now: Long,
    ): DeckProgress = progress.copy(
        cards = progress.cards + (card.question to review(progress.cards[card.question], rating, now)),
    )

    fun encode(progress: DeckProgress): String = json.encodeToString(DeckProgress.serializer(), progress)

    /** A broken or missing progress file means "nothing reviewed yet", never a crash. */
    fun decode(text: String): DeckProgress =
        runCatching { json.decodeFromString(DeckProgress.serializer(), text) }.getOrDefault(DeckProgress())

    /** `progress` file next to a deck called `name`. */
    fun progressPath(deckPath: String): String = deckPath.removeSuffix(".json") + ".progress.json"

}
