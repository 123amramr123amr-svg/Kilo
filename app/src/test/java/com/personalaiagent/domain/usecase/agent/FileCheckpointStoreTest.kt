package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.Outcome
import com.personalaiagent.domain.usecase.FakeIds
import com.personalaiagent.domain.usecase.FakeTime
import com.personalaiagent.domain.usecase.FakeWorkspaceRepository
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Undo has to work after a restart, and has to admit when it cannot. */
class FileCheckpointStoreTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val workspace = FakeWorkspaceRepository()

    private fun store(file: File = File(Files.createTempDirectory("cp").toFile(), "checkpoints.json")) =
        FileCheckpointStore(file, json, FakeTime(), FakeIds(), workspace)

    @Test
    fun `restoring an edit puts the old text back`() = runTest {
        val store = store()
        workspace.files["notes.txt"] = "old text"
        store.record("write_file", "notes.txt", "old text", "new text")
        workspace.files["notes.txt"] = "new text"

        val entry = store.recent().single()
        assertEquals("notes.txt", entry.path)
        // Counts come from the same diff the approval dialog shows.
        assertEquals(1, entry.added)
        assertEquals(1, entry.removed)

        val result = store.restore(entry.id)
        assertTrue(result is Outcome.Success)
        assertEquals("old text", workspace.files["notes.txt"])
        assertTrue(store.recent().isEmpty())
    }

    @Test
    fun `restoring a created file deletes it again`() = runTest {
        val store = store()
        store.record("write_file", "fresh.txt", null, "hello")
        workspace.files["fresh.txt"] = "hello"

        val entry = store.recent().single()
        assertFalse(entry.existed)
        assertNull(entry.before)

        assertTrue(store.restore(entry.id) is Outcome.Success)
        assertFalse(workspace.files.containsKey("fresh.txt"))
    }

    @Test
    fun `a huge file is recorded but cannot be restored`() = runTest {
        val store = store()
        val huge = "x".repeat(300_001)
        store.record("write_file", "big.txt", huge, "small")

        val entry = store.recent().single()
        assertFalse(entry.restorable)
        assertNull(entry.before)
        assertTrue(store.restore(entry.id) is Outcome.Failure)
    }

    @Test
    fun `the log survives a new instance`() = runTest {
        val file = File(Files.createTempDirectory("cp").toFile(), "checkpoints.json")
        store(file).record("write_file", "a.txt", null, "one")

        val reopened = store(file)
        val entry = reopened.recent().single()
        assertEquals("a.txt", entry.path)
        assertEquals("write_file", entry.tool)
    }

    @Test
    fun `the log keeps the newest forty entries`() = runTest {
        val store = store()
        repeat(45) { index -> store.record("write_file", "file-$index.txt", null, "x") }

        val recent = store.recent(limit = 100)
        assertEquals(40, recent.size)
        assertEquals("file-44.txt", recent.first().path)
        assertEquals("file-5.txt", recent.last().path)
    }

    @Test
    fun `clearing empties the log on disk too`() = runTest {
        val file = File(Files.createTempDirectory("cp").toFile(), "checkpoints.json")
        val store = store(file)
        store.record("write_file", "a.txt", null, "one")
        store.clear()

        assertTrue(store.recent().isEmpty())
        assertTrue(store(file).recent().isEmpty())
    }

    @Test
    fun `a corrupt log loads as empty instead of crashing`() = runTest {
        val file = File(Files.createTempDirectory("cp").toFile(), "checkpoints.json")
        file.writeText("{not json at all")
        val store = store(file)

        assertTrue(store.recent().isEmpty())
        // And it repairs itself on the next write.
        store.record("write_file", "a.txt", null, "one")
        assertEquals(1, store(file).recent().size)
    }

    @Test
    fun `writing the log leaves no temp file behind`() = runTest {
        val dir = Files.createTempDirectory("cp").toFile()
        val file = File(dir, "checkpoints.json")
        val store = store(file)
        store.record("write_file", "a.txt", null, "one")

        assertTrue(file.isFile)
        assertFalse(File(file.path + ".tmp").exists())
    }

    @Test
    fun `restoring an unknown id fails instead of doing something random`() = runTest {
        val store = store()
        store.record("write_file", "a.txt", null, "one")
        val result = store.restore("nope")
        assertTrue(result is Outcome.Failure)
        assertEquals(1, store.recent().size)
    }
}
