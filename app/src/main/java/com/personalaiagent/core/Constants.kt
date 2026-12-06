package com.personalaiagent.core

object AppConstants {
    const val DATABASE_NAME = "personal_ai_agent.db"
    const val SECURE_PREFS_NAME = "pai_secure_keys"
    const val DATASTORE_NAME = "pai_settings"

    /** Maximum number of previous turns sent back to the model. */
    const val MAX_CONTEXT_MESSAGES = 30

    /** Soft cap on the characters of history sent in one request (~6k tokens). */
    const val MAX_CONTEXT_CHARS = 24_000

    /** How many earlier conversations are summarised into the system prompt. */
    const val MEMORY_CONVERSATIONS = 3

    /** Characters of each remembered message. */
    const val MEMORY_MESSAGE_CHARS = 180

    /** Total characters of the cross-conversation memory block. */
    const val MEMORY_TOTAL_CHARS = 900

    /** A run with no event for this long is aborted instead of hanging forever. */
    const val RUN_STALL_TIMEOUT_MS = 120_000L

    /** Backups produced by this app version. */
    /**
     * 2 adds the agent team (roles without keys). Files written by version 1
     * still import — they simply restore no team — while a version-2 file is
     * refused by builds that cannot carry the team rather than losing it
     * silently on the way in.
     */
    const val BACKUP_SCHEMA_VERSION = 2

    const val CONNECT_TIMEOUT_SECONDS = 30L
    const val READ_TIMEOUT_SECONDS = 90L
    const val WRITE_TIMEOUT_SECONDS = 30L

    const val ANTHROPIC_VERSION = "2023-06-01"

    /** Maximum model → tool → model round trips for a single user message. */
    /**
     * Tool rounds in one run.
     *
     * It was 6, which is one exploration: find the files, read one, try one
     * command, and the run was dead — reported as an error, with no report of
     * what had been done. 40 is a real working budget for a task that touches
     * several files; when it runs out the model is asked for a closing report
     * instead of the run being thrown away (see SendMessageUseCase).
     */
    const val MAX_AGENT_ROUNDS = 40

    /** Largest file the agent may read in one call (chunked via offset/limit). */
    const val MAX_TOOL_READ_BYTES = 240_000

    /** Largest tool output forwarded back to the model. */
    const val MAX_TOOL_OUTPUT_CHARS = 24_000

    /** Largest file the workspace screen will display/edit. */
    const val MAX_EDITOR_BYTES = 1_200_000

    /** Rounds of the agent loop when the model keeps calling tools. */
    const val DEFAULT_AGENT_MAX_ROUNDS = 8
}
