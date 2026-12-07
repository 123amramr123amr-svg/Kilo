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

    /**
     * There is no ceiling on the steps of one run.
     *
     * 6 was one exploration, 40 was a working budget — both were numbers picked
     * before the task was known, and both ended real work with "the agent
     * reached the maximum number of steps". A run now goes on for as long as the
     * model keeps asking for tools and the results keep changing.
     *
     * What is left is a guard against a *loop*, not against a long task: the very
     * same call with the very same arguments [REPEAT_CALL_LIMIT] times in a row
     * means the model is stuck, and the run ends with a report instead of an error.
     */
    const val REPEAT_CALL_LIMIT = 8

    /**
     * Automatic reconnects when a stream is cut after text was already on screen.
     *
     * The provider dropped the connection, not the model: each reconnect asks it to
     * carry on from the last character. Four is enough for a flaky mobile link; the
     * answer keeps whatever arrived instead of being replaced by an error.
     */
    const val MAX_STREAM_CONTINUATIONS = 4

    /** Messages in one run before the oldest exchanges are dropped (not a step cap). */
    const val MAX_RUN_TURNS = 160

    /**
     * Largest APK the analysis tools will open.
     *
     * 63 MB is the size of a real app with a bundled toolchain, and it is read in
     * one pass into memory: bigger than this and the phone is better off being
     * told the file is too large than being pushed into an out-of-memory crash.
     */
    const val MAX_APK_BYTES = 64 * 1024 * 1024

    /** Largest file the agent may read in one call (chunked via offset/limit). */
    const val MAX_TOOL_READ_BYTES = 240_000

    /** Largest tool output forwarded back to the model. */
    const val MAX_TOOL_OUTPUT_CHARS = 24_000

    /** Largest file the workspace screen will display/edit. */
    const val MAX_EDITOR_BYTES = 1_200_000

    /** Rounds of the agent loop when the model keeps calling tools. */
    const val DEFAULT_AGENT_MAX_ROUNDS = 8
}
