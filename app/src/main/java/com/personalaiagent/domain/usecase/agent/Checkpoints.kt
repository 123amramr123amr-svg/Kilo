package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.IdGenerator
import com.personalaiagent.core.Outcome
import com.personalaiagent.core.TimeProvider
import com.personalaiagent.domain.repository.WorkspaceRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * One reversible file change: what the file held before, and what it holds now.
 *
 * `before == null` means the file did not exist, so restoring it means deleting it.
 * A file too large to keep a copy of is recorded with [restorable] = false — the
 * UI says so instead of pretending a rollback is available.
 */
@Serializable
data class Checkpoint(
    val id: String,
    val at: Long,
    val tool: String,
    val path: String,
    val before: String? = null,
    val existed: Boolean = true,
    val restorable: Boolean = true,
    val added: Int = 0,
    val removed: Int = 0,
)

/** The undo history the tools and the chat screen both talk to. */
interface CheckpointStore {
    suspend fun recent(limit: Int = 20): List<Checkpoint>
    suspend fun record(tool: String, path: String, before: String?, after: String?)
    suspend fun restore(id: String): Outcome<String>
    suspend fun clear()
}

/**
 * The "undo" history for the agent's writes.
 *
 * Claude Code keeps file snapshots and lets you rewind to any turn; this is the
 * smaller, phone-sized version of that idea: the last [MAX_ENTRIES] writes, saved
 * to the app's own directory so they survive a restart, each one restorable with
 * a single tap. Only text is kept, and only up to [MAX_BYTES] per file.
 */
class FileCheckpointStore(
    private val file: File,
    private val json: Json,
    private val time: TimeProvider,
    private val ids: IdGenerator,
    private val workspace: WorkspaceRepository,
) : CheckpointStore {

    private val mutex = Mutex()
    private var cache: MutableList<Checkpoint>? = null

    override suspend fun recent(limit: Int): List<Checkpoint> =
        mutex.withLock { loadLocked().take(limit) }

    override suspend fun record(tool: String, path: String, before: String?, after: String?) {
        val existed = before != null
        val restorable = (before?.length ?: 0) <= MAX_CHARS && (after?.length ?: 0) <= MAX_CHARS
        val diff = Diffs.compute(before, after)
        val entry = Checkpoint(
            id = ids.newId(),
            at = time.now(),
            tool = tool,
            path = path,
            before = if (restorable) before else null,
            existed = existed,
            restorable = restorable,
            added = diff.added,
            removed = diff.removed,
        )
        mutex.withLock {
            val list = loadLocked()
            list.add(0, entry)
            while (list.size > MAX_ENTRIES) list.removeAt(list.lastIndex)
            persistLocked(list)
        }
    }

    /** Puts the file back the way it was and consumes the entry. */
    override suspend fun restore(id: String): Outcome<String> = mutex.withLock {
        val list = loadLocked()
        val entry = list.firstOrNull { it.id == id }
            ?: return@withLock Outcome.Failure(AppError.Unknown("لا يوجد تغيير بهذا الرقم."))
        if (!entry.restorable) {
            return@withLock Outcome.Failure(
                AppError.Unknown(
                    "الملف أكبر من إننا نحتفظ بنسخة منه، فمش ممكن الرجوع للتغيير ده.",
                ),
            )
        }
        val result = withContext(Dispatchers.IO) {
            if (!entry.existed) {
                // The write created the file: undoing it removes the file.
                when (val deleted = workspace.delete(entry.path)) {
                    is Outcome.Failure -> deleted
                    is Outcome.Success -> Outcome.Success(entry.path)
                }
            } else {
                when (val written = workspace.write(entry.path, entry.before.orEmpty())) {
                    is Outcome.Failure -> written
                    is Outcome.Success -> Outcome.Success(entry.path)
                }
            }
        }
        if (result is Outcome.Success) {
            list.removeAll { it.id == id }
            persistLocked(list)
        }
        result
    }

    override suspend fun clear() {
        mutex.withLock {
            val empty = mutableListOf<Checkpoint>()
            cache = empty
            persistLocked(empty)
        }
    }

    // ------------------------------------------------------------------ storage

    private fun loadLocked(): MutableList<Checkpoint> {
        cache?.let { return it }
        val loaded = runCatching {
            if (!file.isFile) return@runCatching mutableListOf()
            json.decodeFromString<List<Checkpoint>>(file.readText()).toMutableList()
        }.getOrDefault(mutableListOf())
        cache = loaded
        return loaded
    }

    /**
     * Written to a sibling temp file and renamed, so a crash or a kill in the middle
     * of a write cannot leave a half JSON file that loses the whole undo history.
     */
    private fun persistLocked(list: List<Checkpoint>) {
        val payload = runCatching { json.encodeToString(list) }.getOrNull() ?: return
        val temp = File(file.path + ".tmp")
        runCatching {
            file.parentFile?.mkdirs()
            temp.writeText(payload)
            val moved = if (!file.exists()) {
                temp.renameTo(file)
            } else {
                file.delete() && temp.renameTo(file)
            }
            if (!moved) {
                // Some providers/filesystems refuse a rename: write in place.
                file.writeText(payload)
                temp.delete()
            }
        }.onFailure {
            runCatching { temp.delete() }
        }
    }

    private companion object {
        const val MAX_ENTRIES = 40
        /** 300k characters is already far more than a phone edit should need. */
        const val MAX_CHARS = 300_000
    }
}
