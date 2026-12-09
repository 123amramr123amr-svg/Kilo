package com.personalaiagent.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray

/** One card: a question, its answer, and an optional nudge before revealing it. */
@Serializable
data class Flashcard(
    val question: String,
    val answer: String,
    val hint: String = "",
)

@Serializable
data class FlashcardDeck(
    val title: String = "",
    val cards: List<Flashcard> = emptyList(),
)

/**
 * The deck file format, read leniently and written predictably.
 *
 * A deck is a plain JSON file in the workspace (`flashcards/<name>.json`), so the
 * agent can build one with `write_file` and the app can read it without a database,
 * and a user can fix a typo by hand. Both shapes are accepted — `{"cards":[...]}` and
 * a bare `[...]` — and the field names people actually type (`q`/`a`, `question`/
 * `answer`, `front`/`back`) are all understood.
 */
object FlashcardDecks {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; isLenient = true }

    const val FOLDER = "flashcards"

    fun parse(text: String): FlashcardDeck? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return null
        val cards: JsonArray
        val title: String
        when (root) {
            is JsonArray -> {
                cards = root
                title = ""
            }
            is JsonObject -> {
                cards = root["cards"]?.asArray() ?: return null
                title = root["title"]?.asText().orEmpty()
            }
            else -> return null
        }
        val parsed = cards.mapNotNull { element ->
            val card = element as? JsonObject ?: return@mapNotNull null
            val question = card.firstOf("question", "q", "front").trim()
            val answer = card.firstOf("answer", "a", "back").trim()
            if (question.isEmpty() || answer.isEmpty()) return@mapNotNull null
            Flashcard(question, answer, card.firstOf("hint"))
        }
        if (parsed.isEmpty()) return null
        return FlashcardDeck(title = title.ifBlank { "Deck" }, cards = parsed)
    }

    fun encode(deck: FlashcardDeck): String = json.encodeToString(FlashcardDeck.serializer(), deck)

    /** RFC 4180: quotes doubled, fields with a comma, quote or newline are quoted. */
    fun toCsv(deck: FlashcardDeck): String = buildString {
        append("question,answer,hint\n")
        deck.cards.forEach { card ->
            append(csvField(card.question)).append(',')
            append(csvField(card.answer)).append(',')
            append(csvField(card.hint)).append('\n')
        }
    }

    /** A safe workspace file name for an export; never empty, never a path. */
    fun csvFileName(title: String): String {
        val base = title.trim()
            .replace(Regex("[^\\p{L}\\p{N} _-]"), "")
            .replace(Regex("\\s+"), "-")
            .ifBlank { "deck" }
        return base.take(60) + ".csv"
    }

    private fun csvField(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    private fun JsonObject.firstOf(vararg names: String): String {
        names.forEach { name -> this[name]?.let { return it.asText() } }
        return ""
    }

    private fun kotlinx.serialization.json.JsonElement.asArray(): JsonArray? =
        runCatching { jsonArray }.getOrNull()

    private fun kotlinx.serialization.json.JsonElement.asText(): String =
        (this as? JsonPrimitive)?.contentOrNull.orEmpty()
}
