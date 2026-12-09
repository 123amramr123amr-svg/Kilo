package com.personalaiagent.core

/**
 * A real PDF, assembled byte by byte for the tests: pages share one font, and
 * `MediaBox`/`Resources` sit on the page tree — the two things a naive page copier
 * gets wrong.
 */
internal fun buildPdfFixture(pages: Int, label: String = "", encrypted: Boolean = false): ByteArray {
    val objects = mutableListOf<Pair<String, String?>>()
    objects += "<< /Type /Catalog /Pages 2 0 R >>" to null
    val kids = (1..pages).joinToString(" ") { "${2 + it} 0 R" }
    objects += "<< /Type /Pages /Kids [$kids] /Count $pages /MediaBox [0 0 595 842] " +
        "/Resources << /Font << /F1 ${3 + pages} 0 R >> >> >>" to null
    for (page in 1..pages) {
        objects += "<< /Type /Page /Parent 2 0 R /Contents ${3 + pages + page} 0 R >>" to null
    }
    objects += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>" to null
    for (page in 1..pages) {
        objects += "<< >>" to "BT /F1 18 Tf 72 760 Td (Page $label$page hello) Tj ET\n"
    }

    val out = StringBuilder("%PDF-1.7\n")
    val offsets = mutableListOf<Int>()
    objects.forEachIndexed { index, (dict, stream) ->
        offsets += out.length
        val number = index + 1
        if (stream == null) {
            out.append("$number 0 obj\n$dict\nendobj\n")
        } else {
            val body = dict.removeSuffix(">>") + " /Length ${stream.toByteArray().size} >>"
            out.append("$number 0 obj\n$body\nstream\n$stream\nendstream\nendobj\n")
        }
    }
    val xref = out.length
    out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
    offsets.forEach { offset -> out.append(offset.toString().padStart(10, '0') + " 00000 n \n") }
    out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R")
    if (encrypted) out.append(" /Encrypt << /Filter /Standard /V 2 /R 3 >>")
    out.append(" >>\nstartxref\n$xref\n%%EOF\n")
    return out.toString().toByteArray(Charsets.ISO_8859_1)
}
