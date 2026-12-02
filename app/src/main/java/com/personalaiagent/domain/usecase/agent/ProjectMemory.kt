package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import com.personalaiagent.domain.repository.WorkspaceRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `AURA.md` — the project rules file, the phone-sized answer to `CLAUDE.md`.
 *
 * A plain markdown file in the workspace root that is read into the system prompt
 * on every request, so "always answer in Egyptian Arabic", "never touch the
 * invoices folder" or "our currency is EGP" survive a new conversation. The agent
 * can also add its own notes to it with the `remember` tool, which is the small
 * version of Claude Code's auto-memory.
 */
@Singleton
class ProjectMemory @Inject constructor(
    private val workspace: WorkspaceRepository,
) {

    /** The rules, trimmed to [MAX_PROMPT_CHARS]; empty when there is no file. */
    suspend fun read(): String {
        val file = (workspace.read(FILE_NAME, MAX_BYTES) as? Outcome.Success)?.value ?: return ""
        return file.content.trim()
    }

    /** Whether the rules file is there at all — an empty file is not a new one. */
    suspend fun exists(): Boolean = workspace.read(FILE_NAME, 1) is Outcome.Success

    /** What the model sees: capped, and labelled so it knows where it came from. */
    suspend fun promptBlock(): String {
        val text = read()
        if (text.isBlank()) return ""
        val capped = if (text.length <= MAX_PROMPT_CHARS) text else text.take(MAX_PROMPT_CHARS) +
            "\n… (الملف أطول من كده — الباقي مش متحمّل)"
        return "The user's project rules, from $FILE_NAME in the workspace. Follow them:\n$capped"
    }

    suspend fun write(content: String): Outcome<Unit> = when (val result = workspace.write(FILE_NAME, content)) {
        is Outcome.Failure -> result
        is Outcome.Success -> Outcome.Success(Unit)
    }

    /** Appends one note under a stable heading, creating the file when needed. */
    suspend fun append(note: String): Outcome<Unit> {
        val clean = note.trim().replace("\r", "")
        if (clean.isBlank()) return Outcome.Failure(AppError.InvalidInput("empty_note"))
        val existing = read()
        val next = if (existing.isBlank()) {
            buildString {
                append("# AURA.md\n\n")
                append("قواعد وملاحظات المساعد في مجلد العمل ده.\n\n")
                append("## ملاحظات\n- ").append(clean.replace("\n", " ")).append('\n')
            }
        } else {
            existing.trimEnd() + "\n- " + clean.replace("\n", " ") + "\n"
        }
        if (next.length > MAX_BYTES) {
            return Outcome.Failure(AppError.InvalidInput("rules_file_too_large"))
        }
        return write(next)
    }

    companion object {
        const val FILE_NAME = "AURA.md"
        const val MAX_BYTES = 64_000
        const val MAX_PROMPT_CHARS = 6_000
    }
}
