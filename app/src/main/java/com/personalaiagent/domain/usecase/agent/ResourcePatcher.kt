package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import java.io.ByteArrayOutputStream

/**
 * Changes a string inside `resources.arsc` — the one edit that does not need the
 * dex format at all.
 *
 * Why it is safe to do in place: the package chunks inside the table address values
 * by *index* into the file's string pool, never by byte offset. So rewriting the
 * pool and keeping every package chunk byte-for-byte yields a table that still
 * resolves, with the new text in it. Pools that carry style spans are refused
 * instead of quietly losing them.
 */
object ResourcePatcher {

    fun replaceValue(arsc: ByteArray, from: String, to: String): Outcome<ByteArray> {
        if (arsc.size < 12 || u16(arsc, 0) != 0x0002) {
            return Outcome.Failure(AppError.InvalidInput("no_resources"))
        }
        val poolStart = u16(arsc, 2).coerceAtLeast(12)
        if (poolStart + 28 > arsc.size || u16(arsc, poolStart) != 0x0001) {
            return Outcome.Failure(AppError.Unknown("arsc_pool_missing"))
        }
        val poolSize = u32(arsc, poolStart + 4)
        if (poolSize <= 0 || poolStart + poolSize > arsc.size) {
            return Outcome.Failure(AppError.Unknown("arsc_pool_broken"))
        }
        val flags = u32(arsc, poolStart + 16)
        val utf8 = flags and 0x100 != 0
        val stylesStart = u32(arsc, poolStart + 24)
        if (stylesStart != 0) return Outcome.Failure(AppError.InvalidInput("styled_pool_unsupported"))

        val strings = ArscParser.readPool(arsc, poolStart, 0)
        val matches = strings.indices.filter { strings[it] == from }
        if (matches.isEmpty()) return Outcome.Failure(AppError.InvalidInput("value_not_found"))

        val updated = strings.toMutableList()
        matches.forEach { updated[it] = to }
        val newPool = buildPool(updated, utf8)
        val rest = arsc.copyOfRange(poolStart + poolSize, arsc.size)
        val packageCount = u32(arsc, 8).coerceAtLeast(1)
        val table = ByteArrayOutputStream()
        table.write(chunkHeader(0x0002, 12, 12 + newPool.size + rest.size))
        table.write(pack32(packageCount))
        table.write(newPool)
        table.write(rest)
        val patched = table.toByteArray()
        // A table that no longer parses is worse than no edit at all.
        if (ArscParser.parse(patched) == null) {
            return Outcome.Failure(AppError.Unknown("patch_invalid"))
        }
        return Outcome.Success(patched)
    }

    /** Rebuilds a ResStringPool chunk with the same strings, one of them changed. */
    private fun buildPool(strings: List<String>, utf8: Boolean): ByteArray {
        val offsets = IntArray(strings.size)
        val data = ByteArrayOutputStream()
        strings.forEachIndexed { index, value ->
            offsets[index] = data.size()
            if (utf8) {
                val encoded = value.toByteArray(Charsets.UTF_8)
                writeUtf8Length(data, value.length)
                writeUtf8Length(data, encoded.size)
                data.write(encoded)
                data.write(0)
            } else {
                val encoded = value.toByteArray(Charsets.UTF_16LE)
                data.write(encoded.size / 2 and 0xff)
                data.write((encoded.size / 2 shr 8) and 0xff)
                data.write(encoded)
                data.write(0)
                data.write(0)
            }
        }
        val headerSize = 28
        val stringsStart = headerSize + offsets.size * 4
        var bodySize = offsets.size * 4 + data.size()
        val padding = (4 - bodySize % 4) % 4
        bodySize += padding

        val out = ByteArrayOutputStream()
        out.write(chunkHeader(0x0001, headerSize, headerSize + bodySize))
        out.write(pack32(strings.size))
        out.write(pack32(0))
        out.write(pack32(if (utf8) 0x100 else 0))
        out.write(pack32(stringsStart))
        out.write(pack32(0))
        offsets.forEach { out.write(pack32(it)) }
        out.write(data.toByteArray())
        repeat(padding) { out.write(0) }
        return out.toByteArray()
    }

    private fun writeUtf8Length(out: ByteArrayOutputStream, length: Int) {
        if (length > 0x7f) {
            out.write((length and 0x7f) or 0x80)
            out.write(length shr 7)
        } else {
            out.write(length)
        }
    }

    /** ResChunk_header: u16 type, u16 header size, u32 chunk size. */
    private fun chunkHeader(type: Int, headerSize: Int, size: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(type and 0xff); out.write((type shr 8) and 0xff)
        out.write(headerSize and 0xff); out.write((headerSize shr 8) and 0xff)
        out.write(pack32(size))
        return out.toByteArray()
    }

    private fun pack32(vararg values: Int): ByteArray {
        val out = ByteArrayOutputStream()
        values.forEach { value ->
            out.write(value and 0xff)
            out.write((value shr 8) and 0xff)
            out.write((value shr 16) and 0xff)
            out.write((value shr 24) and 0xff)
        }
        return out.toByteArray()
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
