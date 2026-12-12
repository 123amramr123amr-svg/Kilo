package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome

data class DexField(val name: String, val type: String, val accessFlags: Int)

data class DexMethod(
    val name: String,
    val returnType: String,
    val parameters: List<String>,
    val accessFlags: Int,
) {
    /** `public void onCreate(Bundle)` — the shape a person recognises. */
    private fun simple(type: String): String =
        if (type.endsWith("[]")) simple(type.dropLast(2)) + "[]" else type.substringAfterLast('.')

    val signature: String
        get() {
            val prefix = DexFile.access(accessFlags)
            val head = if (prefix.isEmpty()) "" else "$prefix "
            // Simple names: `onCreate(Bundle)`, the way a class view reads.
            val parametersText = parameters.joinToString(", ") { simple(it) }
            return "$head${simple(returnType)} $name($parametersText)"
        }
}

data class DexClass(
    val descriptor: String,
    val name: String,
    val superName: String?,
    val accessFlags: Int,
    val fields: List<DexField>,
    val methods: List<DexMethod>,
) {
    val isPublic: Boolean get() = accessFlags and 0x1 != 0
    val isAbstract: Boolean get() = accessFlags and 0x400 != 0
    val isInterface: Boolean get() = accessFlags and 0x200 != 0
}

/**
 * Reads a dex file the way a person reads a class list.
 *
 * A dex is a set of indexed tables (strings, types, prototypes, fields, methods)
 * plus one `class_def` per class pointing at its `class_data` — the fields and
 * methods, encoded as index deltas. This walks exactly those tables and builds
 * names and signatures; it does not disassemble bytecode, so it can say *what* a
 * class contains, not *what* it does.
 */
object DexFile {

    fun isDex(bytes: ByteArray): Boolean =
        bytes.size >= 0x70 && bytes[0] == 'd'.code.toByte() && bytes[1] == 'e'.code.toByte() &&
            bytes[2] == 'x'.code.toByte()

    fun classes(bytes: ByteArray, limit: Int = 4_000): List<DexClass> {
        if (!isDex(bytes)) return emptyList()
        val out = ArrayList<DexClass>()
        val count = u32(bytes, 0x60)
        val offset = u32(bytes, 0x64)
        if (count <= 0 || offset <= 0) return emptyList()
        for (index in 0 until minOf(count, limit)) {
            val base = offset + index * 32
            if (base + 32 > bytes.size) break
            val parsed = readClass(bytes, base) ?: continue
            out += parsed
        }
        return out
    }

    /** Case-insensitive lookup by dotted name, descriptor, or a fragment of either. */
    fun find(bytes: ByteArray, query: String): DexClass? {
        val needle = query.trim().removePrefix("L").removeSuffix(";").lowercase()
        if (needle.isEmpty()) return null
        val all = classes(bytes)
        val exact = all.firstOrNull {
            it.name.lowercase() == needle || it.descriptor.lowercase().removePrefix("l").removeSuffix(";") == needle
        }
        if (exact != null) return exact
        return all.firstOrNull { it.name.lowercase().contains(needle) }
    }

    // ------------------------------------------------------------------ internals

    private fun readClass(bytes: ByteArray, base: Int): DexClass? {
        val classIndex = u32(bytes, base)
        val accessFlags = u32(bytes, base + 4)
        val superIndex = u32(bytes, base + 8)
        val classDataOffset = u32(bytes, base + 24)
        val descriptor = type(bytes, classIndex) ?: return null
        if (!descriptor.startsWith("L")) return null

        val fields = ArrayList<DexField>()
        val methods = ArrayList<DexMethod>()
        if (classDataOffset > 0 && classDataOffset < bytes.size) {
            var cursor = classDataOffset
            val staticFields = uleb(bytes, cursor).also { cursor = it.second }.first
            val instanceFields = uleb(bytes, cursor).also { cursor = it.second }.first
            val directMethods = uleb(bytes, cursor).also { cursor = it.second }.first
            val virtualMethods = uleb(bytes, cursor).also { cursor = it.second }.first

            var fieldIndex = 0
            repeat(staticFields + instanceFields) {
                val delta = uleb(bytes, cursor); cursor = delta.second
                val flags = uleb(bytes, cursor); cursor = flags.second
                fieldIndex += delta.first
                field(bytes, fieldIndex)?.let { (name, type, _) -> fields += DexField(name, type, flags.first) }
            }
            var methodIndex = 0
            repeat(directMethods + virtualMethods) {
                val delta = uleb(bytes, cursor); cursor = delta.second
                val flags = uleb(bytes, cursor); cursor = flags.second
                uleb(bytes, cursor).let { cursor = it.second } // code offset: bytecode is not read
                methodIndex += delta.first
                method(bytes, methodIndex)?.let { (name, returnType, parameters) ->
                    methods += DexMethod(name, returnType, parameters, flags.first)
                }
            }
        }
        return DexClass(
            descriptor = descriptor,
            name = pretty(descriptor),
            superName = if (superIndex == NO_INDEX) null else type(bytes, superIndex)?.let(::pretty),
            accessFlags = accessFlags,
            fields = fields,
            methods = methods,
        )
    }

    private fun field(bytes: ByteArray, index: Int): Triple<String, String, Int>? {
        val base = u32(bytes, 0x54) + index * 8
        if (base + 8 > bytes.size) return null
        val typeIndex = u16(bytes, base + 2)
        val nameIndex = u32(bytes, base + 4)
        val name = string(bytes, nameIndex) ?: return null
        val fieldType = type(bytes, typeIndex)?.let(::pretty) ?: return null
        return Triple(name, fieldType, index)
    }

    private fun method(bytes: ByteArray, index: Int): Triple<String, String, List<String>>? {
        val base = u32(bytes, 0x5c) + index * 8
        if (base + 8 > bytes.size) return null
        val protoIndex = u16(bytes, base + 2)
        val nameIndex = u32(bytes, base + 4)
        val name = string(bytes, nameIndex) ?: return null
        val protoBase = u32(bytes, 0x4c) + protoIndex * 12
        if (protoBase + 12 > bytes.size) return null
        val returnType = type(bytes, u32(bytes, protoBase + 4))?.let(::pretty) ?: return null
        val parameters = ArrayList<String>()
        val parametersOffset = u32(bytes, protoBase + 8)
        if (parametersOffset in 1 until bytes.size) {
            val size = u32(bytes, parametersOffset)
            for (position in 0 until minOf(size, 64)) {
                val typeIndex = u16(bytes, parametersOffset + 4 + position * 2)
                type(bytes, typeIndex)?.let(::pretty)?.let { parameters += it }
            }
        }
        return Triple(name, returnType, parameters)
    }

    private fun type(bytes: ByteArray, index: Int): String? {
        if (index < 0 || index >= u32(bytes, 0x40)) return null
        val stringIndex = u32(bytes, u32(bytes, 0x44) + index * 4)
        return string(bytes, stringIndex)
    }

    /** A string from the string table: uleb128 length, then MUTF-8 bytes. */
    private fun string(bytes: ByteArray, index: Int): String? {
        if (index < 0 || index >= u32(bytes, 0x38)) return null
        val offset = u32(bytes, u32(bytes, 0x3c) + index * 4)
        if (offset <= 0 || offset >= bytes.size) return null
        val (length, start) = uleb(bytes, offset)
        val end = minOf(start + length, bytes.size)
        return String(bytes, start, (end - start).coerceAtLeast(0), Charsets.UTF_8)
    }

    private fun uleb(bytes: ByteArray, start: Int): Pair<Int, Int> {
        var result = 0
        var shift = 0
        var cursor = start
        while (cursor < bytes.size) {
            val value = bytes[cursor].toInt() and 0xff
            cursor++
            result = result or ((value and 0x7f) shl shift)
            if (value and 0x80 == 0) break
            shift += 7
            if (shift > 35) break
        }
        return result to cursor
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

    /** `Lcom/example/Note;` → `com.example.Note`, `[I` → `int[]`. */
    fun pretty(descriptor: String): String = when {
        descriptor.startsWith("L") && descriptor.endsWith(";") ->
            descriptor.substring(1, descriptor.length - 1).replace('/', '.')
        descriptor.startsWith("[") -> pretty(descriptor.substring(1)) + "[]"
        else -> PRIMITIVES[descriptor] ?: descriptor
    }

    fun access(flags: Int): String = buildList {
        if (flags and 0x1 != 0) add("public")
        if (flags and 0x2 != 0) add("private")
        if (flags and 0x4 != 0) add("protected")
        if (flags and 0x8 != 0) add("static")
        if (flags and 0x10 != 0) add("final")
        if (flags and 0x400 != 0) add("abstract")
    }.joinToString(" ")

    private val PRIMITIVES = mapOf(
        "V" to "void", "Z" to "boolean", "B" to "byte", "S" to "short",
        "C" to "char", "I" to "int", "J" to "long", "F" to "float", "D" to "double",
    )

    private const val NO_INDEX = -1
}
