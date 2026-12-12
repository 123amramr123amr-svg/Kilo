package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import java.util.zip.ZipInputStream

/**
 * Turns one class of a dex file back into smali text.
 *
 * This is a disassembler, not a decompiler: it prints the bytecode the way
 * `baksmali` does — `.class`, `.super`, `.field`, `.method`, one instruction per
 * line with its operands — and says nothing about what the code means. It also
 * does not assemble: the reverse direction (smali → dex) is a separate problem and
 * is not offered.
 */
object SmaliDisassembler {

    fun classSmali(dex: ByteArray, query: String, instructionLimit: Int = 4_000): Outcome<String> {
        if (!DexFile.isDex(dex)) return Outcome.Failure(AppError.InvalidInput("not_a_dex"))
        val tables = DexTables(dex)
        val classOffset = tables.findClass(query)
            ?: return Outcome.Failure(AppError.InvalidInput("class_not_found"))
        return runCatching {
            Outcome.Success(render(dex, tables, classOffset, instructionLimit))
        }.getOrElse { Outcome.Failure(AppError.Unknown(it.message ?: "dex_unreadable")) }
    }

    /** Finds the class inside an APK and disassembles it. */
    fun apkClassSmali(apk: ByteArray, query: String, instructionLimit: Int = 4_000): Outcome<String> {
        return runCatching {
            ZipInputStream(apk.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name.endsWith(".dex") && !entry.name.contains('/')) {
                        val body = zip.readBytes()
                        if (DexFile.isDex(body) && DexTables(body).findClass(query) != null) {
                            return@use classSmali(body, query, instructionLimit)
                        }
                    }
                    zip.closeEntry()
                }
                Outcome.Failure(AppError.InvalidInput("class_not_found"))
            }
        }.getOrElse { Outcome.Failure(AppError.Unknown("apk_unreadable")) }
    }

    // ------------------------------------------------------------------ rendering

    private fun render(dex: ByteArray, tables: DexTables, classOffset: Int, limit: Int): String {
        val classIndex = tables.u32(classOffset)
        val accessFlags = tables.u32(classOffset + 4)
        val superIndex = tables.u32(classOffset + 8)
        val sourceIndex = tables.u32(classOffset + 16)
        val classDataOffset = tables.u32(classOffset + 24)
        val out = StringBuilder()

        val modifier = DexFile.access(accessFlags)
        out.append(".class")
        if (modifier.isNotEmpty()) out.append(' ').append(modifier)
        out.append(' ').append(tables.type(classIndex) ?: "?")
        out.append('\n')
        tables.type(superIndex)?.let { out.append(".super ").append(it).append('\n') }
        if (sourceIndex >= 0) tables.string(sourceIndex)?.let { out.append(".source \"").append(it).append("\"\n") }

        var cursor = classDataOffset
        if (cursor <= 0) return out.toString()
        val staticFields = tables.ulebAt(cursor); cursor = staticFields.second
        val instanceFields = tables.ulebAt(cursor); cursor = instanceFields.second
        val directMethods = tables.ulebAt(cursor); cursor = directMethods.second
        val virtualMethods = tables.ulebAt(cursor); cursor = virtualMethods.second

        var fieldIndex = 0
        repeat(staticFields.first + instanceFields.first) {
            val delta = tables.ulebAt(cursor); cursor = delta.second
            val flags = tables.ulebAt(cursor); cursor = flags.second
            fieldIndex += delta.first
            tables.fieldParts(fieldIndex)?.let { (name, type) ->
                out.append("\n.field ").append(DexFile.access(flags.first).ifEmpty { "public" })
                    .append(' ').append(name).append(':').append(type).append('\n')
            }
        }

        var emitted = 0
        var methodIndex = 0
        repeat(directMethods.first + virtualMethods.first) {
            val delta = tables.ulebAt(cursor); cursor = delta.second
            val flags = tables.ulebAt(cursor); cursor = flags.second
            val codeOffset = tables.ulebAt(cursor); cursor = codeOffset.second
            methodIndex += delta.first
            if (emitted >= limit) return@repeat
            val method = tables.methodParts(methodIndex) ?: return@repeat
            out.append("\n.method ").append(DexFile.access(flags.first).ifEmpty { "public" })
                .append(' ').append(method.name).append(method.prototype).append('\n')
            if (codeOffset.first > 0) {
                val registers = tables.u16(codeOffset.first)
                out.append("    .registers ").append(registers).append('\n')
                emitted += disassemble(dex, tables, codeOffset.first, out, limit - emitted)
            }
            out.append(".end method\n")
        }
        return out.toString()
    }

    /** Decodes one `code_item`; returns how many instructions were printed. */
    private fun disassemble(
        dex: ByteArray,
        tables: DexTables,
        codeOffset: Int,
        out: StringBuilder,
        limit: Int,
    ): Int {
        val insnsSize = tables.u32(codeOffset + 12)
        val base = codeOffset + 16
        if (insnsSize <= 0) return 0
        val bytes = dex.copyOfRange(base, minOf(base + insnsSize * 2, dex.size))
        val decoded = ArrayList<Decoded>()
        var pc = 0
        while (pc + 1 < bytes.size) {
            val unit = u16At(bytes, pc)
            val opcode = unit and 0xff
            if (opcode == 0 && (unit ushr 8) != 0) {
                val skip = payloadUnits(unit, bytes, pc)
                decoded += Decoded(pc, "$PAYLOAD_MARKER$pc", emptyList())
                pc += skip * 2
                continue
            }
            val op = Dalvik.lookup(opcode)
            if (op == null) {
                decoded += Decoded(pc, "nop # unknown opcode 0x%02x".format(opcode), emptyList())
                pc += 2
                continue
            }
            val instruction = decode(op, bytes, pc, tables)
            decoded += instruction
            pc += instruction.size
        }

        val targets = decoded.flatMap { it.targets }.toSet()
        var printed = 0
        decoded.forEach { instruction ->
            if (instruction.text.startsWith(PAYLOAD_MARKER)) {
                out.append("    # payload data (").append(instruction.text.removePrefix(PAYLOAD_MARKER))
                    .append(")\n")
                return@forEach
            }
            if (instruction.offset in targets) out.append("    :label_").append(hex(instruction.offset)).append('\n')
            if (printed >= limit) return@forEach
            out.append("    ").append(instruction.text).append('\n')
            printed++
        }
        return printed
    }

    private data class Decoded(val offset: Int, val text: String, val targets: List<Int>, val size: Int = 2)

    private fun payloadUnits(ident: Int, bytes: ByteArray, pc: Int): Int = when (ident) {
        0x0100 -> 4 + u16At(bytes, pc + 2)
        0x0200 -> 4 + 4 * u16At(bytes, pc + 2)
        0x0300 -> {
            val width = u16At(bytes, pc + 2)
            val count = u16At(bytes, pc + 4) or (u16At(bytes, pc + 6) shl 16)
            4 + ((count * width + 1) / 2)
        }
        else -> 1
    }

    private fun decode(op: Dalvik.Opcode, bytes: ByteArray, pc: Int, tables: DexTables): Decoded {
        val unit = (bytes[pc].toInt() and 0xff) or ((bytes[pc + 1].toInt() and 0xff) shl 8)
        val a = (unit shr 8) and 0x0f
        val b = (unit shr 12) and 0x0f
        val aa = (unit shr 8) and 0xff
        fun u16(at: Int): Int = u16At(bytes, at)
        fun s16(at: Int): Int = u16At(bytes, at).let { if (it >= 0x8000) it - 0x10000 else it }
        fun u32(at: Int): Int =
            (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                ((bytes[at + 2].toInt() and 0xff) shl 16) or ((bytes[at + 3].toInt() and 0xff) shl 24)

        fun reference(index: Int): String = when (op.reference) {
            Dalvik.Reference.STRING -> tables.string(index)?.let { quote(it) } ?: "string@$index"
            Dalvik.Reference.TYPE -> tables.type(index) ?: "type@$index"
            Dalvik.Reference.FIELD -> tables.field(index) ?: "field@$index"
            Dalvik.Reference.METHOD -> tables.method(index) ?: "method@$index"
            Dalvik.Reference.PROTO -> tables.proto(index) ?: "proto@$index"
            Dalvik.Reference.CALL_SITE -> "call_site@$index"
            Dalvik.Reference.METHOD_HANDLE -> "method_handle@$index"
            Dalvik.Reference.METHOD_TYPE -> "proto@$index"
            Dalvik.Reference.NONE -> "0x%04x".format(index)
        }

        val text: String
        val size: Int
        val targets: List<Int>
        when (op.format) {
            "10x" -> { text = op.name; size = 2; targets = emptyList() }
            "12x" -> { text = "${op.name} v$a, v$b"; size = 2; targets = emptyList() }
            "11n" -> {
                val literal = if (b >= 8) b - 16 else b
                text = "${op.name} v$a, #$literal"; size = 2; targets = emptyList()
            }
            "11x" -> { text = "${op.name} v$aa"; size = 2; targets = emptyList() }
            "10t" -> { val t = pc + (aa.toByte()).toInt() * 2; text = "${op.name} :label_${hex(t)}"; size = 2; targets = listOf(t) }
            "20t" -> { val t = pc + s16(pc + 2) * 2; text = "${op.name} :label_${hex(t)}"; size = 4; targets = listOf(t) }
            "22x" -> { text = "${op.name} v$aa, v${u16(pc + 2)}"; size = 4; targets = emptyList() }
            "21t" -> { val t = pc + s16(pc + 2) * 2; text = "${op.name} v$aa, :label_${hex(t)}"; size = 4; targets = listOf(t) }
            "21s" -> { text = "${op.name} v$aa, #${s16(pc + 2)}"; size = 4; targets = emptyList() }
            "21h" -> { text = "${op.name} v$aa, #0x%08x".format(s16(pc + 2) shl 16); size = 4; targets = emptyList() }
            "21c" -> { text = "${op.name} v$aa, ${reference(u16(pc + 2))}"; size = 4; targets = emptyList() }
            "23x" -> { text = "${op.name} v$aa, v${u16(pc + 2) and 0xff}, v${(u16(pc + 2) shr 8) and 0xff}"; size = 4; targets = emptyList() }
            "22b" -> { text = "${op.name} v$aa, v${(u16(pc + 2) and 0xff)}, #${(u16(pc + 2) shr 8).toByte()}"; size = 4; targets = emptyList() }
            "22t" -> { val t = pc + s16(pc + 2) * 2; text = "${op.name} v$a, v$b, :label_${hex(t)}"; size = 4; targets = listOf(t) }
            "22s" -> { text = "${op.name} v$a, v$b, #${s16(pc + 2)}"; size = 4; targets = emptyList() }
            "22c" -> { text = "${op.name} v$a, v$b, ${reference(u16(pc + 2))}"; size = 4; targets = emptyList() }
            "32x" -> { text = "${op.name} v${u16(pc + 2)}, v${u16(pc + 4)}"; size = 6; targets = emptyList() }
            "30t" -> { val t = pc + u32(pc + 2) * 2; text = "${op.name} :label_${hex(t)}"; size = 6; targets = listOf(t) }
            "31t" -> { val t = pc + u32(pc + 2) * 2; text = "${op.name} v$aa, :label_${hex(t)}"; size = 6; targets = listOf(t) }
            "31i" -> { text = "${op.name} v$aa, #${u32(pc + 2)}"; size = 6; targets = emptyList() }
            "31c" -> { text = "${op.name} v$aa, ${reference(u32(pc + 2))}"; size = 6; targets = emptyList() }
            "35c" -> {
                val count = (unit shr 12) and 0x0f
                val registers = (0 until count).map { index ->
                    when (index) {
                        0 -> unit shr 8 and 0x0f
                        1 -> unit shr 12 and 0x0f
                        2 -> u16(pc + 4) and 0x0f
                        3 -> (u16(pc + 4) shr 4) and 0x0f
                        else -> (u16(pc + 4) shr 8) and 0x0f
                    }
                }
                text = "${op.name} {${registers.joinToString(", ") { "v$it" }}}, ${reference(u16(pc + 2))}"
                size = 6; targets = emptyList()
            }
            "3rc" -> {
                val count = aa
                val first = u16(pc + 4)
                val range = if (count <= 1) "v$first" else "v$first .. v${first + count - 1}"
                text = "${op.name} {$range}, ${reference(u16(pc + 2))}"
                size = 6; targets = emptyList()
            }
            "45cc", "4rcc" -> {
                text = "${op.name} v$aa, ${tables.method(u16(pc + 2)) ?: "method@"} , ${tables.proto(u16(pc + 6)) ?: "proto@"}"
                size = 8; targets = emptyList()
            }
            "51l" -> {
                val low = u32(pc + 2).toLong() and 0xffffffffL
                val high = u32(pc + 6).toLong() and 0xffffffffL
                text = "${op.name} v$aa, #${(high shl 32) or low}"
                size = 10; targets = emptyList()
            }
            else -> { text = "${op.name} # unsupported format ${op.format}"; size = 2; targets = emptyList() }
        }
        return Decoded(pc, text, targets, size)
    }

    private fun quote(value: String): String = buildString {
        append('"')
        value.forEach { character ->
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character.code in 0x20..0x7e) append(character) else append("\\u%04x".format(character.code))
            }
        }
        append('"')
    }

    private fun hex(value: Int): String = "%04x".format(value)

    private fun u16At(bytes: ByteArray, at: Int): Int {
        if (at + 2 > bytes.size) return 0
        return (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8)
    }

    private const val PAYLOAD_MARKER = "\u0000payload:"
}

/** Direct access to the dex tables a disassembler needs. */
internal class DexTables(private val bytes: ByteArray) {

    fun u16(at: Int): Int {
        if (at + 2 > bytes.size) return 0
        return (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8)
    }

    fun u32(at: Int): Int {
        if (at + 4 > bytes.size) return 0
        return (bytes[at].toInt() and 0xff) or
            ((bytes[at + 1].toInt() and 0xff) shl 8) or
            ((bytes[at + 2].toInt() and 0xff) shl 16) or
            ((bytes[at + 3].toInt() and 0xff) shl 24)
    }

    fun ulebAt(start: Int): Pair<Int, Int> {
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

    fun string(index: Int): String? {
        if (index < 0 || index >= u32(0x38)) return null
        val offset = u32(u32(0x3c) + index * 4)
        if (offset <= 0 || offset >= bytes.size) return null
        val (length, start) = ulebAt(offset)
        val end = minOf(start + length, bytes.size)
        return String(bytes, start, (end - start).coerceAtLeast(0), Charsets.UTF_8)
    }

    fun type(index: Int): String? {
        if (index < 0 || index >= u32(0x40)) return null
        return string(u32(u32(0x44) + index * 4))
    }

    fun proto(index: Int): String? {
        if (index < 0 || index >= u32(0x48)) return null
        val base = u32(0x4c) + index * 12
        val returnType = type(u32(base + 4)) ?: return null
        val parameters = ArrayList<String>()
        val parametersOffset = u32(base + 8)
        if (parametersOffset > 0) {
            val size = u32(parametersOffset)
            for (position in 0 until minOf(size, 64)) {
                type(u16(parametersOffset + 4 + position * 2))?.let { parameters += it }
            }
        }
        return "(${parameters.joinToString("")})$returnType"
    }

    fun field(index: Int): String? {
        val parts = fieldParts(index) ?: return null
        val base = u32(0x54) + index * 8
        val owner = type(u16(base)) ?: return null
        return "$owner->${parts.first}:${parts.second}"
    }

    fun fieldParts(index: Int): Pair<String, String>? {
        if (index < 0 || index >= u32(0x50)) return null
        val base = u32(0x54) + index * 8
        val name = string(u32(base + 4)) ?: return null
        val type = type(u16(base + 2)) ?: return null
        return name to type
    }

    fun method(index: Int): String? {
        val parts = methodParts(index) ?: return null
        val base = u32(0x5c) + index * 8
        val owner = type(u16(base)) ?: return null
        return "$owner->${parts.name}${parts.prototype}"
    }

    fun methodParts(index: Int): MethodParts? {
        if (index < 0 || index >= u32(0x58)) return null
        val base = u32(0x5c) + index * 8
        val name = string(u32(base + 4)) ?: return null
        val prototype = proto(u16(base + 2)) ?: return null
        return MethodParts(name, prototype)
    }

    /** Offset of the `class_def` whose class matches [query]. */
    fun findClass(query: String): Int? {
        val needle = query.trim().removePrefix("L").removeSuffix(";").lowercase()
        if (needle.isEmpty()) return null
        val count = u32(0x60)
        val offset = u32(0x64)
        if (count <= 0 || offset <= 0) return null
        var partial: Int? = null
        for (index in 0 until count) {
            val base = offset + index * 32
            if (base + 32 > bytes.size) break
            val descriptor = type(u32(base)) ?: continue
            // A descriptor uses slashes, a query usually dots: compare in one form.
            val name = descriptor.removePrefix("L").removeSuffix(";").replace('/', '.').lowercase()
            if (name == needle) return base
            if (partial == null && name.contains(needle)) partial = base
        }
        return partial
    }

    data class MethodParts(val name: String, val prototype: String)
}
