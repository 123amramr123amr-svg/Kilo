package com.personalaiagent.domain.usecase

/**
 * The rules that shape every answer, whichever provider produced it.
 *
 * They are static on purpose. Two reasons: the behaviour should not drift from
 * model to model, and a byte-identical prefix is what lets the provider cache the
 * start of the request (OpenAI-compatible endpoints do it automatically, Anthropic
 * through the explicit cache breakpoint). Anything that changes per turn — the
 * memory of earlier conversations — is appended *after* this block, so it can only
 * invalidate the tail.
 */
object AnswerPolicy {

    val RULES: String = """
        Answer rules (defaults — where the user's own instructions above disagree, follow the user):
        - Answer in the language the user writes in.
        - Start with the answer itself. No preamble, no "great question", no restating the question.
        - Be as short as the question allows; go long only when asked, or when the steps need it.
        - When you are unsure, say which part you are unsure about instead of inventing details.
        - Structure for a phone screen: short paragraphs, bullets for steps, fenced blocks for code.
    """.trimIndent()
}
