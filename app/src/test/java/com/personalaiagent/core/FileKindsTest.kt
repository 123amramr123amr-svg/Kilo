package com.personalaiagent.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FileKindsTest {

    @Test
    fun `documents are recognised whatever the case`() {
        assertEquals(FileKind.DOC, FileKinds.kindOf("report.PDF"))
        assertEquals(FileKind.DOC, FileKinds.kindOf("notes.md"))
        assertEquals(FileKind.DOC, FileKinds.kindOf("budget.xlsx"))
    }

    @Test
    fun `code, media and everything else land in their own bucket`() {
        assertEquals(FileKind.CODE, FileKinds.kindOf("Main.kt"))
        assertEquals(FileKind.CODE, FileKinds.kindOf("build.gradle"))
        assertEquals(FileKind.MEDIA, FileKinds.kindOf("photo.jpeg"))
        assertEquals(FileKind.MEDIA, FileKinds.kindOf("app-release.apk"))
        assertEquals(FileKind.OTHER, FileKinds.kindOf("data.bin"))
    }

    @Test
    fun `a name without a real extension is not a type`() {
        assertEquals("", FileKinds.extensionOf("archive"))
        assertEquals("", FileKinds.extensionOf("trailing."))
        assertEquals("", FileKinds.extensionOf(".hidden"))
        assertEquals(FileKind.OTHER, FileKinds.kindOf("archive"))
    }
}
