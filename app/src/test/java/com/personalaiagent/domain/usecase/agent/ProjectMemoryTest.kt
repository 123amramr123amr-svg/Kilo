package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.Outcome
import com.personalaiagent.domain.usecase.FakeWorkspaceRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `AURA.md` is the phone-sized memory: one file, injected into every request. */
class ProjectMemoryTest {

    private val workspace = FakeWorkspaceRepository()
    private val memory = ProjectMemory(workspace)

    @Test
    fun `no file means no prompt block`() = runTest {
        assertEquals("", memory.read())
        assertEquals("", memory.promptBlock())
    }

    @Test
    fun `appending creates the file with a heading`() = runTest {
        assertTrue(memory.append("جاوب بالمصري") is Outcome.Success)

        val text = workspace.files[ProjectMemory.FILE_NAME].orEmpty()
        assertTrue(text.startsWith("# AURA.md"))
        assertTrue(text.contains("جاوب بالمصري"))
        assertTrue(memory.read().contains("جاوب بالمصري"))
    }

    @Test
    fun `a second note is appended after the first`() = runTest {
        memory.append("first rule")
        memory.append("second rule")

        val text = memory.read()
        assertTrue(text.indexOf("first rule") < text.indexOf("second rule"))
        assertTrue(text.contains("## ملاحظات"))
    }

    @Test
    fun `the prompt block names the file so the model knows where the rules come from`() = runTest {
        memory.write("# AURA.md\n\n- answer briefly")
        val block = memory.promptBlock()
        assertTrue(block.contains(ProjectMemory.FILE_NAME))
        assertTrue(block.contains("answer briefly"))
    }

    @Test
    fun `a very long file is trimmed before it reaches the model`() = runTest {
        memory.write("x".repeat(ProjectMemory.MAX_PROMPT_CHARS + 2_000))

        val block = memory.promptBlock()
        assertTrue(block.contains("أطول"))
        assertTrue(block.length < ProjectMemory.MAX_PROMPT_CHARS + 400)
    }

    @Test
    fun `points are trimmed so blank notes do nothing`() = runTest {
        assertTrue(memory.append("   ") is Outcome.Failure)
        assertFalse(workspace.files.containsKey(ProjectMemory.FILE_NAME))
    }

    @Test
    fun `the file cannot grow past its cap`() = runTest {
        memory.write("y".repeat(ProjectMemory.MAX_BYTES - 10))
        assertTrue(memory.append("one more rule") is Outcome.Failure)
    }

    @Test
    fun `multiline notes are flattened to one bullet`() = runTest {
        memory.append("line one\nline two")
        val text = memory.read()
        assertTrue(text.contains("- line one line two"))
    }
}
