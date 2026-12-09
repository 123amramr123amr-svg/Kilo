package com.personalaiagent.core

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * A PDF page cutter that keeps the pages as pages.
 *
 * The obvious way to cut a PDF on a phone is to render each page to a bitmap and
 * paint the bitmaps into a new PDF. That works, and it quietly destroys the thing
 * people cut PDFs for: the text becomes a picture — not selectable, not searchable,
 * and blurry when zoomed.
 *
 * This file does the other thing. It reads the file's objects, walks the page tree,
 * copies the chosen pages together with everything they actually reference
 * (content streams, fonts, images, resources) and writes a fresh document with a
 * correct cross-reference table. Text stays text, images stay images, and a
 * compressed stream is copied byte for byte instead of being re-compressed.
 *
 * What it does not do, and says so in the UI: encrypted files are refused, and
 * annotations/links are dropped with the page's old parent tree.
 */
object PdfPages {

    /** A file cannot be read whole on a phone; this is generous and still bounded. */
    const val MAX_BYTES = 25 * 1024 * 1024

    data class Part(val bytes: ByteArray, val pages: List<Int>)

    data class Result(val bytes: ByteArray, val pageCount: Int)

    /** Reads the number of pages without copying anything. */
    fun pageCount(bytes: ByteArray): Int = source(bytes).pages().size

    fun cut(bytes: ByteArray, pages: List<Int>): Result =
        build(listOf(Part(bytes, pages)))

    fun merge(parts: List<Part>): Result = build(parts)

    /**
     * Parses what a person types into a page range: `1-3, 7`, `even`, `odd`, or
     * Arabic-Indic digits (`١-٣`). Returns null when anything is out of range, so
     * the caller can say "page 9 does not exist" instead of silently cutting less.
     */
    fun parseSelection(text: String, pageCount: Int): List<Int>? {
        if (pageCount <= 0) return null
        val normalized = normalizeDigits(text).lowercase().replace('–', '-').replace('—', '-')
        val tokens = normalized.split(',', ' ', '،').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        val all = (1..pageCount).toList()
        val picked = LinkedHashSet<Int>()
        for (token in tokens) {
            when (token) {
                "even", "زوجي", "الزوجية" -> picked += all.filter { it % 2 == 0 }
                "odd", "فردي", "الفردية" -> picked += all.filter { it % 2 == 1 }
                else -> {
                    val range = token.split('-').filter { it.isNotEmpty() }
                    if (range.isEmpty() || range.size > 2) return null
                    val start = range[0].toIntOrNull() ?: return null
                    val end = if (range.size == 2) range[1].toIntOrNull() ?: return null else start
                    if (start < 1 || end < 1 || start > pageCount || end > pageCount) return null
                    val step = if (start <= end) 1 else -1
                    var page = start
                    while (true) {
                        picked += page
                        if (page == end) break
                        page += step
                    }
                }
            }
        }
        return picked.sorted()
    }

    /** `[1, 2, 3, 7]` → `1-3, 7`, for showing a selection in a text field. */
    fun formatSelection(pages: List<Int>): String {
        if (pages.isEmpty()) return ""
        val sorted = pages.distinct().sorted()
        val out = StringBuilder()
        var index = 0
        while (index < sorted.size) {
            var end = index
            while (end + 1 < sorted.size && sorted[end + 1] == sorted[end] + 1) end++
            if (out.isNotEmpty()) out.append(", ")
            if (end == index) out.append(sorted[index]) else out.append(sorted[index]).append('-').append(sorted[end])
            index = end + 1
        }
        return out.toString()
    }

    // ------------------------------------------------------------------ building

    private val DROP = setOf(
        // The old parent is replaced by ours; the rest point into document-wide
        // structures (structure tree, piece info) that a two-page cut does not need
        // and would drag half the file along.
        "Annots", "StructParents", "PieceInfo", "Metadata", "Thumb", "Parent", "LastModified",
    )

    private fun build(parts: List<Part>): Result {
        if (parts.isEmpty()) throw PdfPagesException("empty")
        val docs = parts.map { source(it.bytes) }
        if (docs.any { it.encrypted() }) throw PdfPagesException("encrypted")
        val copier = Copier()
        val catalogNumber = copier.alloc("catalog")
        val pagesNumber = copier.alloc("pages")

        val chosen = mutableListOf<Chosen>()
        parts.forEachIndexed { docIndex, part ->
            val nodes = docs[docIndex].pages()
            for (number in part.pages) {
                if (number < 1 || number > nodes.size) throw PdfPagesException("page_out_of_range")
                val node = nodes[number - 1]
                chosen += Chosen(copier.alloc("$docIndex:${node.number}"), docIndex, node.number, node.inherited)
            }
        }
        if (chosen.isEmpty()) throw PdfPagesException("no_pages")

        // Placeholders first: a page can reference an object that references the page
        // back (a form XObject inside a structure, for example), and the mapping has
        // to exist before the walk starts.
        chosen.forEach { copier.objects[it.newNumber] = Written(PdfValue.Null, null) }
        chosen.forEach { page ->
            val source = docs[page.doc].objects[page.sourceNumber]?.value as? PdfValue.Dict
                ?: throw PdfPagesException("broken_page")
            val entries = LinkedHashMap<String, PdfValue>()
            source.entries.forEach { (key, value) ->
                if (key !in DROP) entries[key] = copier.copy(value, page.doc)
            }
            page.inherited.forEach { (key, value) ->
                if (key !in entries) entries[key] = copier.copy(value, page.doc)
            }
            entries["Type"] = PdfValue.Name("Page")
            entries["Parent"] = PdfValue.Ref(pagesNumber, 0)
            copier.objects[page.newNumber] = Written(PdfValue.Dict(entries), null)
        }
        copier.drain(docs)

        copier.objects[catalogNumber] = Written(
            PdfValue.Dict(
                linkedMapOf("Type" to PdfValue.Name("Catalog"), "Pages" to PdfValue.Ref(pagesNumber, 0)),
            ),
            null,
        )
        copier.objects[pagesNumber] = Written(
            PdfValue.Dict(
                linkedMapOf(
                    "Type" to PdfValue.Name("Pages"),
                    "Kids" to PdfValue.Arr(chosen.map { PdfValue.Ref(it.newNumber, 0) }),
                    "Count" to PdfValue.Num(chosen.size.toString()),
                ),
            ),
            null,
        )

        val bytes = Writer.write(copier.objects, catalogNumber)
        return Result(bytes, chosen.size)
    }

    private class Written(val value: PdfValue, val stream: ByteArray?)

    /** One page on its way into the new document. */
    private class Chosen(
        val newNumber: Int,
        val doc: Int,
        val sourceNumber: Int,
        val inherited: Map<String, PdfValue>,
    )

    private class Copier {
        val objects = java.util.TreeMap<Int, Written>()
        private val mapping = HashMap<String, Int>()
        private val pending = ArrayDeque<Triple<Int, Int, Int>>()
        private var next = 0

        fun alloc(key: String): Int = mapping.getOrPut(key) { ++next }

        fun copy(value: PdfValue, doc: Int): PdfValue = when (value) {
            is PdfValue.Ref -> {
                val number = alloc("$doc:${value.number}")
                if (number !in objects) {
                    objects[number] = Written(PdfValue.Null, null)
                    pending.addLast(Triple(number, doc, value.number))
                }
                PdfValue.Ref(number, 0)
            }
            is PdfValue.Arr -> PdfValue.Arr(value.items.map { copy(it, doc) })
            is PdfValue.Dict -> {
                val entries = LinkedHashMap<String, PdfValue>()
                value.entries.forEach { (key, item) ->
                    if (key !in DROP) entries[key] = copy(item, doc)
                }
                PdfValue.Dict(entries)
            }
            else -> value
        }

        fun drain(docs: List<PdfSource>) {
            var guard = 0
            while (pending.isNotEmpty() && guard < MAX_OBJECTS) {
                guard++
                val (number, docIndex, sourceNumber) = pending.removeLast()
                val obj = docs[docIndex].objects[sourceNumber]
                if (obj == null) {
                    objects[number] = Written(PdfValue.Null, null)
                    continue
                }
                val value = obj.value
                if (obj.data != null && value is PdfValue.Dict) {
                    val entries = LinkedHashMap<String, PdfValue>()
                    value.entries.forEach { (key, item) ->
                        if (key !in DROP) entries[key] = copy(item, docIndex)
                    }
                    objects[number] = Written(PdfValue.Dict(entries), obj.data)
                } else {
                    objects[number] = Written(copy(value, docIndex), null)
                }
            }
        }
    }

    private const val MAX_OBJECTS = 200_000

    // ------------------------------------------------------------------ writing

    private object Writer {

        fun write(objects: java.util.TreeMap<Int, Written>, root: Int): ByteArray {
            val out = ByteArrayOutputStream(1 shl 16)
            out.bytes("%PDF-1.7\n")
            out.write(byteArrayOf(0x25, 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), 0x0A))
            val offsets = HashMap<Int, Int>()
            val size = (objects.lastKey() ?: 0) + 1
            for ((number, written) in objects) {
                offsets[number] = out.size()
                out.bytes("$number 0 obj\n")
                val stream = written.stream
                if (stream != null) {
                    val entries = LinkedHashMap<String, PdfValue>()
                    (written.value as? PdfValue.Dict)?.entries?.forEach { (key, value) ->
                        if (key != "Length") entries[key] = value
                    }
                    entries["Length"] = PdfValue.Num(stream.size.toString())
                    serialize(PdfValue.Dict(entries), out)
                    out.bytes("\nstream\n")
                    out.write(stream)
                    out.bytes("\nendstream\nendobj\n")
                } else {
                    serialize(written.value, out)
                    out.bytes("\nendobj\n")
                }
            }
            val xref = out.size()
            out.bytes("xref\n0 $size\n0000000000 65535 f \n")
            for (number in 1 until size) {
                val offset = offsets[number]
                if (offset == null) {
                    out.bytes("0000000000 65535 f \n")
                } else {
                    out.bytes(offset.toString().padStart(10, '0') + " 00000 n \n")
                }
            }
            out.bytes("trailer\n<< /Size $size /Root $root 0 R >>\nstartxref\n$xref\n%%EOF\n")
            return out.toByteArray()
        }

        private fun ByteArrayOutputStream.bytes(text: String) {
            write(text.toByteArray(Charsets.ISO_8859_1))
        }

        private fun serialize(value: PdfValue, out: ByteArrayOutputStream) {
            when (value) {
                is PdfValue.Ref -> out.bytes("${value.number} ${value.generation} R")
                is PdfValue.Name -> {
                    val name = StringBuilder("/")
                    value.value.forEach { char ->
                        val code = char.code
                        val safe = code in 0x21..0x7E && char !in "#/[]<>()%{ }"
                        if (safe) name.append(char) else name.append('#').append("%02X".format(code and 0xFF))
                    }
                    out.bytes(name.toString())
                }
                is PdfValue.Num -> out.bytes(value.raw)
                is PdfValue.Bool -> out.bytes(if (value.value) "true" else "false")
                PdfValue.Null -> out.bytes("null")
                is PdfValue.Str -> {
                    if (value.hex) {
                        out.bytes("<" + value.bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) } + ">")
                    } else {
                        val text = StringBuilder("(")
                        value.bytes.forEach { byte ->
                            val code = byte.toInt() and 0xFF
                            when {
                                code == 0x28 || code == 0x29 || code == 0x5C -> text.append('\\').append(code.toChar())
                                code < 32 || code > 126 -> text.append('\\').append("%03o".format(code))
                                else -> text.append(code.toChar())
                            }
                        }
                        out.bytes(text.append(')').toString())
                    }
                }
                is PdfValue.Arr -> {
                    out.bytes("[")
                    value.items.forEachIndexed { index, item ->
                        if (index > 0) out.bytes(" ")
                        serialize(item, out)
                    }
                    out.bytes("]")
                }
                is PdfValue.Dict -> {
                    out.bytes("<<")
                    value.entries.forEach { (key, item) ->
                        out.bytes("/")
                        out.bytes(key)
                        out.bytes(" ")
                        serialize(item, out)
                        out.bytes(" ")
                    }
                    out.bytes(">>")
                }
            }
        }
    }

    // ------------------------------------------------------------------ reading

    private fun source(bytes: ByteArray): PdfSource {
        if (bytes.size < 8) throw PdfPagesException("not_pdf")
        if (bytes.size > MAX_BYTES) throw PdfPagesException("too_large")
        val head = String(bytes.copyOfRange(0, minOf(bytes.size, 5)), Charsets.ISO_8859_1)
        if (!head.startsWith("%PDF")) throw PdfPagesException("not_pdf")
        return PdfSource(bytes)
    }

    private fun normalizeDigits(text: String): String = buildString(text.length) {
        text.forEach { char ->
            when (char) {
                in '\u0660'..'\u0669' -> append('0' + (char - '\u0660'))
                in '\u06F0'..'\u06F9' -> append('0' + (char - '\u06F0'))
                else -> append(char)
            }
        }
    }

    private const val MAX_DEPTH = 64
}

/** A PDF that cannot be cut, with a reason the UI can translate. */
class PdfPagesException(val reason: String) : Exception(reason)

internal sealed interface PdfValue {
    data class Num(val raw: String) : PdfValue
    data class Name(val value: String) : PdfValue
    data class Str(val bytes: ByteArray, val hex: Boolean) : PdfValue
    data class Arr(val items: List<PdfValue>) : PdfValue
    data class Dict(val entries: LinkedHashMap<String, PdfValue>) : PdfValue
    data class Ref(val number: Int, val generation: Int) : PdfValue
    data class Bool(val value: Boolean) : PdfValue
    data object Null : PdfValue
}

internal class PdfObject(
    val number: Int,
    val value: PdfValue,
    val dataStart: Int = -1,
    var data: ByteArray? = null,
)

/**
 * The file as objects, found by scanning rather than by trusting the xref table.
 *
 * A phone gets PDFs that were produced by a dozen tools, some with broken offsets
 * and some with the whole object table compressed inside an object stream. Scanning
 * for `N 0 obj` and reading the object streams finds the real objects in both cases;
 * a cross-reference table that is off by a few bytes would otherwise reject a file
 * that is perfectly readable.
 */
internal class PdfSource(val raw: ByteArray) {

    val text: String = String(raw, Charsets.ISO_8859_1)
    val objects = HashMap<Int, PdfObject>()
    private val trailers = mutableListOf<PdfValue.Dict>()

    init {
        scan()
        readObjectStreams()
        fixStreamLengths()
    }

    data class PageNode(val number: Int, val inherited: Map<String, PdfValue>)

    fun encrypted(): Boolean = trailers.any { it.entries.containsKey("Encrypt") } ||
        objects.values.any { obj ->
            val dict = obj.value as? PdfValue.Dict
            dict != null && dict.entries["Type"] == PdfValue.Name("XRef") && dict.entries.containsKey("Encrypt")
        }

    fun resolve(value: PdfValue?): PdfValue? {
        var current = value
        var depth = 0
        while (current is PdfValue.Ref && depth < MAX_DEPTH) {
            current = objects[current.number]?.value
            depth++
        }
        return current
    }

    fun numberOf(value: PdfValue?): Int? =
        (resolve(value) as? PdfValue.Num)?.raw?.let { runCatching { it.toInt() }.getOrNull() }

    fun pages(): List<PageNode> {
        val result = mutableListOf<PageNode>()
        val root = catalog()?.entries?.get("Pages")
        if (root is PdfValue.Ref) walk(root, emptyMap(), result, 0)
        if (result.isEmpty()) {
            objects.values
                .filter { (it.value as? PdfValue.Dict)?.entries?.get("Type") == PdfValue.Name("Page") }
                .sortedBy { it.number }
                .forEach { obj ->
                    val dict = obj.value as PdfValue.Dict
                    result += PageNode(obj.number, inherited(dict))
                }
        }
        return result
    }

    fun catalog(): PdfValue.Dict? {
        trailers.forEach { trailer ->
            val root = resolve(trailer.entries["Root"])
            if (root is PdfValue.Dict) return root
        }
        return objects.values
            .mapNotNull { it.value as? PdfValue.Dict }
            .firstOrNull { it.entries["Type"] == PdfValue.Name("Catalog") }
    }

    private fun walk(ref: PdfValue.Ref, inherited: Map<String, PdfValue>, out: MutableList<PageNode>, depth: Int) {
        if (depth > MAX_DEPTH) return
        val dict = objects[ref.number]?.value as? PdfValue.Dict ?: return
        val merged = LinkedHashMap(inherited)
        INHERITABLE.forEach { key -> dict.entries[key]?.let { merged[key] = it } }
        val kids = resolve(dict.entries["Kids"])
        if (kids is PdfValue.Arr) {
            kids.items.forEach { kid -> if (kid is PdfValue.Ref) walk(kid, merged, out, depth + 1) }
        } else if (dict.entries["Type"] == PdfValue.Name("Page") || dict.entries.containsKey("Contents")) {
            out += PageNode(ref.number, merged)
        }
    }

    private fun inherited(page: PdfValue.Dict): Map<String, PdfValue> {
        val chain = mutableListOf<PdfValue.Dict>()
        var current: PdfValue.Dict? = page
        var depth = 0
        while (current != null && depth < MAX_DEPTH) {
            chain += current
            current = resolve(current.entries["Parent"]) as? PdfValue.Dict
            depth++
        }
        val inherited = LinkedHashMap<String, PdfValue>()
        INHERITABLE.forEach { key ->
            chain.firstOrNull { it.entries.containsKey(key) }?.entries?.get(key)?.let { inherited[key] = it }
        }
        return inherited
    }

    private fun scan() {
        for (match in OBJECT_HEADER.findAll(text)) {
            val number = match.groupValues[1].toIntOrNull() ?: continue
            val parser = PdfValueParser(text, match.range.last + 1)
            val value = runCatching { parser.parseValue() }.getOrNull() ?: continue
            parser.skipJunk()
            var dataStart = -1
            var data: ByteArray? = null
            if (text.startsWith("stream", parser.pos)) {
                var start = parser.pos + 6
                if (text.startsWith("\r\n", start)) {
                    start += 2
                } else if (start < text.length && (text[start] == '\r' || text[start] == '\n')) {
                    start += 1
                }
                val end = text.indexOf("endstream", start)
                if (end < 0) continue
                var trimmed = end
                while (trimmed > start && (text[trimmed - 1] == '\r' || text[trimmed - 1] == '\n')) trimmed--
                dataStart = start
                data = raw.copyOfRange(start, trimmed)
            }
            objects[number] = PdfObject(number, value, dataStart, data)
        }
        TRAILER.findAll(text).forEach { match ->
            val parser = PdfValueParser(text, match.range.last + 1)
            val value = runCatching { parser.parseValue() }.getOrNull()
            if (value is PdfValue.Dict) trailers += value
        }
    }

    private fun fixStreamLengths() {
        objects.values.forEach { obj ->
            val dict = obj.value as? PdfValue.Dict ?: return@forEach
            if (obj.dataStart < 0) return@forEach
            val length = numberOf(dict.entries["Length"]) ?: return@forEach
            val end = obj.dataStart + length
            if (length < 0 || end > raw.size) return@forEach
            val after = END_STREAM.find(text, end)
            if (after != null && after.range.first == end) {
                obj.data = raw.copyOfRange(obj.dataStart, end)
            }
        }
    }

    private fun readObjectStreams() {
        objects.values.toList().forEach { obj ->
            val dict = obj.value as? PdfValue.Dict ?: return@forEach
            if (dict.entries["Type"] != PdfValue.Name("ObjStm") || obj.data == null) return@forEach
            val decoded = runCatching { inflate(obj) }.getOrNull() ?: return@forEach
            val count = numberOf(dict.entries["N"]) ?: return@forEach
            val first = numberOf(dict.entries["First"]) ?: return@forEach
            if (count <= 0 || first < 0 || first > decoded.size) return@forEach
            val body = String(decoded, Charsets.ISO_8859_1)
            val header = body.substring(0, first).trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
            var index = 0
            while (index + 1 < header.size && index / 2 < count) {
                val objectNumber = header[index]
                val offset = header[index + 1]
                index += 2
                if (objectNumber in objects) continue
                val start = first + offset
                if (start < 0 || start >= body.length) continue
                val value = runCatching { PdfValueParser(body, start).parseValue() }.getOrNull() ?: continue
                objects[objectNumber] = PdfObject(objectNumber, value)
            }
        }
    }

    private fun inflate(obj: PdfObject): ByteArray {
        val dict = obj.value as PdfValue.Dict
        val filter = resolve(dict.entries["Filter"])
        val filters = when (filter) {
            is PdfValue.Arr -> filter.items.mapNotNull { (resolve(it) as? PdfValue.Name)?.value }
            is PdfValue.Name -> listOf(filter.value)
            else -> emptyList()
        }
        var data: ByteArray = obj.data ?: throw PdfPagesException("no_stream")
        filters.forEach { name ->
            if (name != "FlateDecode" && name != "Fl") throw PdfPagesException("filter")
            data = unflate(data)
        }
        return data
    }

    private fun unflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        return try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream(maxOf(data.size * 2, 1024))
            val buffer = ByteArray(8 * 1024)
            var guard = 0
            while (!inflater.finished() && guard < 100_000) {
                val read = inflater.inflate(buffer)
                if (read == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buffer, 0, read)
                }
                guard++
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    companion object {
        private val INHERITABLE = listOf("Resources", "MediaBox", "CropBox", "Rotate")
        private const val MAX_DEPTH = 64
        private val OBJECT_HEADER = Regex("""(?<![0-9])(\d{1,10})\s+(\d{1,5})\s+obj\b""")
        private val TRAILER = Regex("""trailer""")
        private val END_STREAM = Regex("""\s*endstream""")
    }
}

/** Reads one PDF value at a position in the file's Latin-1 view. */
internal class PdfValueParser(private val text: String, var pos: Int = 0) {

    fun skipJunk() {
        while (pos < text.length) {
            val char = text[pos]
            if (char == ' ' || char == '\t' || char == '\r' || char == '\n' || char == '\u000C' || char == '\u0000') {
                pos++
            } else if (char == '%') {
                while (pos < text.length && text[pos] != '\r' && text[pos] != '\n') pos++
            } else {
                return
            }
        }
    }

    fun parseValue(): PdfValue {
        skipJunk()
        if (pos >= text.length) throw PdfPagesException("eof")
        if (text.startsWith("<<", pos)) return parseDict()
        if (text[pos] == '[') return parseArray()
        if (text[pos] == '/') return PdfValue.Name(parseName())
        if (text[pos] == '(') return parseLiteral()
        if (text[pos] == '<') return parseHex()
        if (text.startsWith("true", pos)) {
            pos += 4
            return PdfValue.Bool(true)
        }
        if (text.startsWith("false", pos)) {
            pos += 5
            return PdfValue.Bool(false)
        }
        if (text.startsWith("null", pos)) {
            pos += 4
            return PdfValue.Null
        }
        val match = NUMBER.find(text, pos)
        if (match != null && match.range.first == pos) {
            val raw = match.value
            pos = match.range.last + 1
            if (!raw.contains('.')) {
                val ref = REFERENCE.find(text, pos)
                if (ref != null && ref.range.first == pos) {
                    pos = ref.range.last + 1
                    return PdfValue.Ref(raw.toInt(), ref.groupValues[1].toInt())
                }
            }
            return PdfValue.Num(raw)
        }
        throw PdfPagesException("unexpected_value")
    }

    private fun parseDict(): PdfValue.Dict {
        pos += 2
        val entries = LinkedHashMap<String, PdfValue>()
        while (true) {
            skipJunk()
            if (text.startsWith(">>", pos)) {
                pos += 2
                return PdfValue.Dict(entries)
            }
            if (pos >= text.length) throw PdfPagesException("dict_end")
            val key = parseName()
            entries[key] = parseValue()
        }
    }

    private fun parseArray(): PdfValue.Arr {
        pos++
        val items = mutableListOf<PdfValue>()
        while (true) {
            skipJunk()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return PdfValue.Arr(items)
            }
            if (pos >= text.length) throw PdfPagesException("array_end")
            items += parseValue()
        }
    }

    private fun parseName(): String {
        if (pos >= text.length || text[pos] != '/') throw PdfPagesException("name")
        pos++
        val out = StringBuilder()
        while (pos < text.length) {
            val char = text[pos]
            if (char in " \t\r\n\u000C\u0000/[]<>()%") break
            if (char == '#') {
                if (pos + 2 >= text.length) break
                val code = text.substring(pos + 1, pos + 3).toIntOrNull(16) ?: break
                out.append(code.toChar())
                pos += 3
            } else {
                out.append(char)
                pos++
            }
        }
        return out.toString()
    }

    private fun parseLiteral(): PdfValue.Str {
        pos++
        val out = ByteArrayOutputStream()
        var depth = 1
        while (pos < text.length) {
            val char = text[pos]
            when {
                char == '\\' -> {
                    pos++
                    if (pos >= text.length) break
                    val escaped = text[pos]
                    when {
                        escaped == 'n' -> {
                            out.write(10)
                            pos++
                        }
                        escaped == 'r' -> {
                            out.write(13)
                            pos++
                        }
                        escaped == 't' -> {
                            out.write(9)
                            pos++
                        }
                        escaped == 'b' -> {
                            out.write(8)
                            pos++
                        }
                        escaped == 'f' -> {
                            out.write(12)
                            pos++
                        }
                        escaped == '(' || escaped == ')' || escaped == '\\' -> {
                            out.write(escaped.code)
                            pos++
                        }
                        escaped == '\n' -> pos++
                        escaped.isDigit() -> {
                            var value = 0
                            var digits = 0
                            while (digits < 3 && pos < text.length && text[pos].isDigit()) {
                                value = value * 8 + (text[pos] - '0')
                                pos++
                                digits++
                            }
                            out.write(value and 0xFF)
                        }
                        else -> {
                            out.write(escaped.code)
                            pos++
                        }
                    }
                }
                char == '(' -> {
                    depth++
                    out.write('('.code)
                    pos++
                }
                char == ')' -> {
                    depth--
                    pos++
                    if (depth == 0) return PdfValue.Str(out.toByteArray(), false)
                    out.write(')'.code)
                }
                else -> {
                    out.write(char.code)
                    pos++
                }
            }
        }
        throw PdfPagesException("string_end")
    }

    private fun parseHex(): PdfValue.Str {
        pos++
        val end = text.indexOf('>', pos)
        if (end < 0) throw PdfPagesException("hex_end")
        val digits = text.substring(pos, end).filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        pos = end + 1
        val padded = if (digits.length % 2 == 0) digits else digits + "0"
        val bytes = ByteArray(padded.length / 2) { index ->
            padded.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
        return PdfValue.Str(bytes, true)
    }

    companion object {
        private val NUMBER = Regex("""[+-]?\d*\.?\d+""")
        private val REFERENCE = Regex("""\s+(\d{1,5})\s+R\b""")
    }
}
