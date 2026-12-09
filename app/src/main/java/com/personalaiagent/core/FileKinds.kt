package com.personalaiagent.core

/**
 * Rough file kind, decided by extension.
 *
 * It exists so the workspace browser can group a listing without asking the
 * storage layer anything: the same name always lands in the same bucket, and the
 * buckets are visible in one place instead of being spread across the UI.
 */
enum class FileKind { DOC, CODE, MEDIA, OTHER }

object FileKinds {

    private val DOC = setOf("pdf", "md", "txt", "doc", "docx", "rtf", "epub", "csv", "xls", "xlsx", "ppt", "pptx")
    private val CODE = setOf(
        "kt", "kts", "java", "js", "ts", "jsx", "tsx", "py", "rb", "go", "rs", "c", "h", "cpp", "cs",
        "php", "swift", "dart", "scala", "json", "xml", "yaml", "yml", "gradle", "html", "css", "sh",
    )
    private val MEDIA = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "mp3", "wav", "ogg", "m4a", "mp4", "webm",
        "apk", "zip",
    )

    /**
     * The extension after the last dot, lowercased.
     *
     * Empty for `archive` (no dot), `a.` (dot last) and `.hidden` (dot first): a
     * leading dot marks a hidden file, not a file type.
     */
    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.lastIndex) return ""
        return name.substring(dot + 1).lowercase()
    }

    fun kindOf(name: String): FileKind = when (extensionOf(name)) {
        in DOC -> FileKind.DOC
        in CODE -> FileKind.CODE
        in MEDIA -> FileKind.MEDIA
        else -> FileKind.OTHER
    }
}
