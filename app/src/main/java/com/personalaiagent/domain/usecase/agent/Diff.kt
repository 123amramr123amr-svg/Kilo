package com.personalaiagent.domain.usecase.agent

/** One line of a diff, with the line numbers it had on each side. */
data class DiffLine(
    val kind: Kind,
    val oldLine: Int?,
    val newLine: Int?,
    val text: String,
    /** For [Kind.SKIPPED]: how many unchanged lines were left out here. */
    val hidden: Int = 0,
) {
    enum class Kind { CONTEXT, ADDED, REMOVED, SKIPPED }
}

/** What changed in one file, ready for a preview. */
data class FileDiff(
    val lines: List<DiffLine>,
    val added: Int,
    val removed: Int,
    /** The file had no previous version (a creation). */
    val created: Boolean = false,
    /** The file is being removed. */
    val deleted: Boolean = false,
    /** The diff is longer than [Diffs.MAX_LINES]; only the start is shown. */
    val truncated: Boolean = false,
) {
    val hasChanges: Boolean get() = added > 0 || removed > 0
}

/**
 * A small, dependency-free line diff.
 *
 * The agent proposes a change, the user sees exactly what will be different, and
 * only then is the file touched. It is a longest-common-subsequence diff, bounded:
 * two huge unrelated files fall back to "all lines removed, all lines added"
 * instead of allocating a matrix that would freeze a phone.
 */
object Diffs {

    const val MAX_LINES = 400

    /**
     * Unchanged lines kept on each side of a change. A file is 90 % context; showing
     * all of it buries the two lines the user is being asked about.
     */
    const val CONTEXT_RADIUS = 3

    private const val MAX_MATRIX = 250_000

    fun compute(before: String?, after: String?): FileDiff {
        val created = before == null
        val deleted = after == null
        val oldLines = split(before)
        val newLines = split(after)

        if (oldLines == newLines) {
            return FileDiff(emptyList(), 0, 0, created = created, deleted = deleted)
        }

        val aligned = if (oldLines.size.toLong() * newLines.size > MAX_MATRIX) {
            // Too different to align: show it as a replacement, which is honest.
            oldLines.map { DiffLine(DiffLine.Kind.REMOVED, null, null, it) } +
                newLines.map { DiffLine(DiffLine.Kind.ADDED, null, null, it) }
        } else {
            align(oldLines, newLines)
        }
        val operations = collapseContext(aligned)

        val added = operations.count { it.kind == DiffLine.Kind.ADDED }
        val removed = operations.count { it.kind == DiffLine.Kind.REMOVED }
        return FileDiff(
            lines = operations.take(MAX_LINES),
            added = added,
            removed = removed,
            created = created,
            deleted = deleted,
            truncated = operations.size > MAX_LINES,
        )
    }

    /**
     * Keeps [CONTEXT_RADIUS] unchanged lines around each change and folds the rest
     * into a [DiffLine.Kind.SKIPPED] row, so a two-line edit in a 900-line file is a
     * two-line change with a "… 890 unchanged lines" row instead of a wall of text.
     */
    private fun collapseContext(lines: List<DiffLine>): List<DiffLine> {
        val kept = ArrayList<DiffLine>(lines.size)
        var index = 0
        while (index < lines.size) {
            if (lines[index].kind != DiffLine.Kind.CONTEXT) {
                kept += lines[index]
                index++
                continue
            }
            val start = index
            while (index < lines.size && lines[index].kind == DiffLine.Kind.CONTEXT) index++
            val run = lines.subList(start, index)
            if (run.size <= CONTEXT_RADIUS * 2 + 1) {
                kept += run
            } else {
                kept += run.take(CONTEXT_RADIUS)
                val hidden = run.size - CONTEXT_RADIUS * 2
                kept += DiffLine(
                    kind = DiffLine.Kind.SKIPPED,
                    oldLine = run[CONTEXT_RADIUS].oldLine,
                    newLine = run[CONTEXT_RADIUS].newLine,
                    text = "",
                    hidden = hidden,
                )
                kept += run.takeLast(CONTEXT_RADIUS)
            }
        }
        return kept
    }

    /** `""` is zero lines, and a trailing newline does not invent an empty one. */
    private fun split(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        return text.removeSuffix("\n").split('\n')
    }

    /** Classic LCS walk; equal lines become context, the rest become + / -. */
    private fun align(oldLines: List<String>, newLines: List<String>): List<DiffLine> {
        val n = oldLines.size
        val m = newLines.size
        val table = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                table[i][j] = if (oldLines[i] == newLines[j]) {
                    table[i + 1][j + 1] + 1
                } else {
                    maxOf(table[i + 1][j], table[i][j + 1])
                }
            }
        }

        val out = ArrayList<DiffLine>(n + m)
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                oldLines[i] == newLines[j] -> {
                    out += DiffLine(DiffLine.Kind.CONTEXT, i + 1, j + 1, oldLines[i])
                    i++
                    j++
                }
                table[i + 1][j] >= table[i][j + 1] -> {
                    out += DiffLine(DiffLine.Kind.REMOVED, i + 1, null, oldLines[i])
                    i++
                }
                else -> {
                    out += DiffLine(DiffLine.Kind.ADDED, null, j + 1, newLines[j])
                    j++
                }
            }
        }
        while (i < n) {
            out += DiffLine(DiffLine.Kind.REMOVED, i + 1, null, oldLines[i])
            i++
        }
        while (j < m) {
            out += DiffLine(DiffLine.Kind.ADDED, null, j + 1, newLines[j])
            j++
        }
        return out
    }
}
