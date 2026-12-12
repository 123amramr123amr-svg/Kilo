package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import java.util.zip.ZipInputStream

/** One resource: `0x7f010000 style/AppTheme = "Theme.Mini"`. */
data class ResourceEntry(
    val id: String,
    val type: String,
    val name: String,
    val value: String?,
) {
    val label: String get() = "$type/$name"
}

/** The resource table of an APK, enough to look an id up and list what is there. */
class ResourceTable(val entries: List<ResourceEntry>) {

    private val byId: Map<String, ResourceEntry> = entries.associateBy { it.id }

    /** Resolves `0x7f010000` (the way a manifest stores `@string/app_name`). */
    fun resolve(reference: String?): ResourceEntry? {
        if (reference.isNullOrBlank()) return null
        val normalized = normalize(reference) ?: return null
        return byId[normalized]
    }

    fun search(query: String, limit: Int = 60): List<ResourceEntry> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return entries.take(limit)
        return entries.filter {
            it.name.lowercase().contains(needle) || it.type.lowercase().contains(needle) ||
                it.value?.lowercase()?.contains(needle) == true
        }.take(limit)
    }

    val size: Int get() = entries.size

    private fun normalize(reference: String): String? {
        val text = reference.trim().lowercase().removePrefix("@0x").removePrefix("0x")
        val value = text.toLongOrNull(16) ?: return null
        return "0x" + value.toString(16).padStart(8, '0')
    }
}

/**
 * Reads `resources.arsc` — the binary table every `@string/…` in an APK points at.
 *
 * The layout is a chunk tree: a table header, one string pool holding every value
 * as text, then one package per app id, and inside each package one chunk per
 * resource type (string, style, drawable…) holding fixed-size entries. Only plain
 * values are decoded; a style whose body is a bag of attributes is reported by
 * name and id, which is what a reader needs to say "this theme is AppTheme".
 */
object ArscParser {

    fun parse(bytes: ByteArray): ResourceTable? {
        if (bytes.size < 12 || u16(bytes, 0) != 0x0002) return null
        var position = u16(bytes, 2).coerceAtLeast(12)
        var values: List<String> = emptyList()
        val entries = ArrayList<ResourceEntry>()

        while (position + 8 <= bytes.size) {
            val type = u16(bytes, position)
            val headerSize = u16(bytes, position + 2)
            val size = u32(bytes, position + 4)
            if (size <= 0 || position + size > bytes.size) break
            when (type) {
                0x0001 -> if (values.isEmpty()) values = readPool(bytes, position, headerSize)
                0x0200 -> readPackage(bytes, position, headerSize, size, values, entries)
            }
            position += size
        }
        return if (entries.isEmpty()) null else ResourceTable(entries)
    }

    private fun readPackage(
        bytes: ByteArray,
        start: Int,
        headerSize: Int,
        size: Int,
        values: List<String>,
        out: MutableList<ResourceEntry>,
    ) {
        val packageId = u32(bytes, start + 8)
        if (packageId <= 0) return
        val typeStringsOffset = u32(bytes, start + 268)
        val keyStringsOffset = u32(bytes, start + 276)
        if (typeStringsOffset <= 0 || keyStringsOffset <= 0) return
        val typeStrings = readPool(bytes, start + typeStringsOffset, 0)
        val keyStrings = readPool(bytes, start + keyStringsOffset, 0)
        if (typeStrings.isEmpty() || keyStrings.isEmpty()) return

        var position = start + headerSize
        val end = start + size
        while (position + 8 <= end && position + 8 <= bytes.size) {
            val type = u16(bytes, position)
            val chunkHeader = u16(bytes, position + 2)
            val chunkSize = u32(bytes, position + 4)
            if (chunkSize <= 0) break
            if (type == 0x0201) {
                readType(bytes, position, chunkHeader, packageId, typeStrings, keyStrings, values, out)
            }
            position += chunkSize
        }
    }

    private fun readType(
        bytes: ByteArray,
        start: Int,
        headerSize: Int,
        packageId: Int,
        typeStrings: List<String>,
        keyStrings: List<String>,
        values: List<String>,
        out: MutableList<ResourceEntry>,
    ) {
        val typeId = bytes[start + 8].toInt() and 0xff
        if (typeId <= 0) return
        val flags = bytes[start + 9].toInt() and 0xff
        val entryCount = u32(bytes, start + 12)
        val entriesStart = u32(bytes, start + 16)
        if (entryCount <= 0 || entriesStart <= 0) return
        val typeName = typeStrings.getOrNull(typeId - 1) ?: return
        val sparse = flags and 0x01 != 0
        val offsetsBase = start + headerSize
        val entriesBase = start + entriesStart
        for (index in 0 until minOf(entryCount, 100_000)) {
            val entryIndex: Int
            val entryOffset: Int
            if (sparse) {
                val pair = offsetsBase + index * 4
                if (pair + 4 > bytes.size) break
                entryIndex = u16(bytes, pair)
                entryOffset = u16(bytes, pair + 2) * 4
            } else {
                val slot = offsetsBase + index * 4
                if (slot + 4 > bytes.size) break
                val offset = u32(bytes, slot)
                if (offset == -1) continue
                entryIndex = index
                entryOffset = offset
            }
            val entry = entriesBase + entryOffset
            if (entry + 16 > bytes.size) continue
            val entryFlags = u16(bytes, entry + 2)
            val keyIndex = u32(bytes, entry + 4)
            val keyName = keyStrings.getOrNull(keyIndex) ?: continue
            var value: String? = null
            if (entryFlags and 0x0001 == 0) {
                val valueType = bytes[entry + 11].toInt() and 0xff
                val data = u32(bytes, entry + 12)
                value = when {
                    valueType == 0x03 -> values.getOrNull(data)
                    valueType == 0x01 -> "0x" + (data.toLong() and 0xffffffffL).toString(16).padStart(8, '0')
                    valueType == 0x10 || valueType == 0x11 -> (data.toLong() and 0xffffffffL).toString()
                    valueType == 0x12 -> if (data != 0) "true" else "false"
                    else -> null
                }
            }
            val id = (packageId shl 24) or (typeId shl 16) or (entryIndex and 0xffff)
            out += ResourceEntry("0x" + id.toString(16).padStart(8, '0'), typeName, keyName, value)
        }
    }

    internal fun readPool(bytes: ByteArray, start: Int, knownHeaderSize: Int): List<String> {
        if (start + 28 > bytes.size) return emptyList()
        val headerSize = if (knownHeaderSize > 0) knownHeaderSize else u16(bytes, start + 2)
        val count = u32(bytes, start + 8)
        val flags = u32(bytes, start + 16)
        val stringsStart = u32(bytes, start + 20)
        if (count <= 0 || count > 200_000) return emptyList()
        val utf8 = flags and 0x100 != 0
        val out = ArrayList<String>(minOf(count, 20_000))
        for (index in 0 until minOf(count, 20_000)) {
            val offset = u32(bytes, start + headerSize + index * 4)
            val base = start + stringsStart + offset
            if (base + 2 > bytes.size) break
            out += if (utf8) readUtf8(bytes, base) else readUtf16(bytes, base)
        }
        return out
    }

    private fun readUtf8(bytes: ByteArray, base: Int): String {
        var cursor = base
        var length = bytes[cursor].toInt() and 0xff
        cursor++
        if (length and 0x80 != 0) {
            length = ((length and 0x7f) shl 8) or (bytes[cursor].toInt() and 0xff)
            cursor++
        }
        var byteLength = bytes[cursor].toInt() and 0xff
        cursor++
        if (byteLength and 0x80 != 0) {
            byteLength = ((byteLength and 0x7f) shl 8) or (bytes[cursor].toInt() and 0xff)
            cursor++
        }
        val end = minOf(cursor + byteLength, bytes.size)
        return String(bytes, cursor, (end - cursor).coerceAtLeast(0), Charsets.UTF_8)
    }

    private fun readUtf16(bytes: ByteArray, base: Int): String {
        var cursor = base
        var length = u16(bytes, cursor)
        cursor += 2
        if (length and 0x8000 != 0) {
            length = ((length and 0x7fff) shl 16) or u16(bytes, cursor)
            cursor += 2
        }
        val end = minOf(cursor + length * 2, bytes.size)
        return String(bytes, cursor, (end - cursor).coerceAtLeast(0), Charsets.UTF_16LE)
    }

    private fun u16(bytes: ByteArray, offset: Int): Int {
        if (offset + 2 > bytes.size) return -1
        return (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
    }

    private fun u32(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return -1
        return (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
    }
}

/** Reads a resource table straight out of an APK without loading the whole zip. */
object ApkResources {

    fun table(apk: ByteArray, maxBytes: Int = 16 * 1024 * 1024): Outcome<ResourceTable> {
        return runCatching {
            ZipInputStream(apk.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name == "resources.arsc") {
                        val body = readUpTo(zip, maxBytes)
                        val table = ArscParser.parse(body)
                            ?: return@use Outcome.Failure(AppError.InvalidInput("no_resources"))
                        return@use Outcome.Success(table)
                    }
                    zip.closeEntry()
                }
                Outcome.Failure(AppError.InvalidInput("no_resources"))
            }
        }.getOrElse { Outcome.Failure(AppError.Unknown("apk_unreadable")) }
    }

    private fun readUpTo(input: ZipInputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (total < max) {
            val read = input.read(buffer, 0, minOf(buffer.size, max - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }
}
