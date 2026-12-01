package com.personalaiagent.domain.usecase.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The diff is what the user reads before saying yes, so it has to be exact. */
class DiffTest {

    @Test
    fun `a new file is all additions`() {
        val diff = Diffs.compute(null, "one\ntwo\n")
        assertTrue(diff.created)
        assertFalse(diff.deleted)
        assertEquals(2, diff.added)
        assertEquals(0, diff.removed)
        assertTrue(diff.lines.all { it.kind == DiffLine.Kind.ADDED })
    }

    @Test
    fun `a deleted file is all removals`() {
        val diff = Diffs.compute("one\ntwo", null)
        assertTrue(diff.deleted)
        assertEquals(2, diff.removed)
        assertEquals(0, diff.added)
        assertTrue(diff.lines.all { it.kind == DiffLine.Kind.REMOVED })
    }

    @Test
    fun `an unchanged file has no diff at all`() {
        val diff = Diffs.compute("same\ntext\n", "same\ntext\n")
        assertFalse(diff.hasChanges)
        assertTrue(diff.lines.isEmpty())
    }

    @Test
    fun `only the changed line is marked, the rest is context`() {
        val diff = Diffs.compute("a\nb\nc\n", "a\nB\nc\n")
        assertEquals(1, diff.added)
        assertEquals(1, diff.removed)
        assertEquals(2, diff.lines.count { it.kind == DiffLine.Kind.CONTEXT })

        val removed = diff.lines.single { it.kind == DiffLine.Kind.REMOVED }
        val added = diff.lines.single { it.kind == DiffLine.Kind.ADDED }
        assertEquals("b", removed.text)
        assertEquals(2, removed.oldLine)
        assertEquals("B", added.text)
        assertEquals(2, added.newLine)

        // Everything before the change is context, so the user sees where it lands.
        assertEquals(DiffLine.Kind.CONTEXT, diff.lines.first().kind)
        assertEquals("a", diff.lines.first().text)
    }

    @Test
    fun `an insertion keeps the following lines as context`() {
        val diff = Diffs.compute("a\nc\n", "a\nb\nc\n")
        assertEquals(1, diff.added)
        assertEquals(0, diff.removed)
        assertEquals("b", diff.lines.first { it.kind == DiffLine.Kind.ADDED }.text)
        assertEquals(3, diff.lines.last().newLine)
    }

    @Test
    fun `long diffs are cut and say so`() {
        val before = (1..900).joinToString("\n") { "line $it" }
        val after = (1..900).joinToString("\n") { "changed $it" }
        val diff = Diffs.compute(before, after)
        assertTrue(diff.truncated)
        assertEquals(Diffs.MAX_LINES, diff.lines.size)
        // The counters still describe the whole change, not just the shown part.
        assertEquals(900, diff.added)
        assertEquals(900, diff.removed)
    }

    @Test
    fun `huge unrelated files fall back to replace instead of freezing`() {
        val before = (1..600).joinToString("\n") { "old $it" }
        val after = (1..600).joinToString("\n") { "new $it" }
        val diff = Diffs.compute(before, after)
        assertEquals(600, diff.removed)
        assertEquals(600, diff.added)
        assertFalse(diff.lines.any { it.kind == DiffLine.Kind.CONTEXT })
    }

    @Test
    fun `an empty file becoming text is a creation with content`() {
        val diff = Diffs.compute("", "hello")
        assertFalse(diff.created)
        assertEquals(1, diff.added)
        assertEquals(0, diff.removed)
    }

    @Test
    fun `diffing an empty file against nothing is quiet`() {
        val diff = Diffs.compute("", "")
        assertFalse(diff.hasChanges)
        assertTrue(diff.lines.isEmpty())
    }

    // ---------------------------------------------------- the part being reviewed

    @Test
    fun `a small change in a long file is not buried in context`() {
        val before = (1..60).joinToString("\n") { "line $it" }
        val after = before.replace("line 30", "line thirty")

        val diff = Diffs.compute(before, after)

        assertEquals(1, diff.added)
        assertEquals(1, diff.removed)
        // 3 before + folded + 3 after, the change, then 3 + folded + 3 again.
        assertEquals(16, diff.lines.size)
        val skipped = diff.lines.filter { it.kind == DiffLine.Kind.SKIPPED }
        assertEquals(2, skipped.size)
        assertTrue(skipped.all { it.hidden > 0 && it.text.isEmpty() })
        // Three lines of context on both edges of each folded run: 3+3 twice.
        assertEquals(12, diff.lines.count { it.kind == DiffLine.Kind.CONTEXT })
        assertFalse(diff.truncated)
    }

    @Test
    fun `the hidden counts add up to the lines that did not change`() {
        val before = (1..100).joinToString("\n") { "line $it" }
        val after = before.replace("line 50", "line fifty")

        val diff = Diffs.compute(before, after)

        val shown = diff.lines.count { it.kind == DiffLine.Kind.CONTEXT }
        val hidden = diff.lines.filter { it.kind == DiffLine.Kind.SKIPPED }.sumOf { it.hidden }
        // 100 unchanged lines: 99 of them stay unchanged around a single edit.
        assertEquals(99, shown + hidden)
    }

    @Test
    fun `a short file keeps all of its context`() {
        val diff = Diffs.compute("a\nb\nc\nd\ne\n", "a\nb\nC\nd\ne\n")
        assertTrue(diff.lines.none { it.kind == DiffLine.Kind.SKIPPED })
        assertEquals(4, diff.lines.count { it.kind == DiffLine.Kind.CONTEXT })
    }
}
