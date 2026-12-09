package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import java.util.zip.ZipInputStream

/** What the binary AndroidManifest.xml of an APK says. */
data class ApkManifest(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long?,
    val minSdk: Int?,
    val targetSdk: Int?,
    val label: String?,
    val theme: String?,
    val icon: String?,
    val permissions: List<String>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
)

data class ApkEntry(val name: String, val bytes: Long)

/** Everything one read of an APK file can tell, without decompiling anything. */
data class ApkSnapshot(
    val totalBytes: Long,
    val manifest: ApkManifest?,
    val entries: List<ApkEntry>,
    val classes: List<String>,
    val abis: List<String>,
    val dexCount: Int,
    val signed: Boolean,
    /** The `resources.arsc` table, when the APK has one. */
    val resources: ResourceTable? = null,
)

/**
 * Reads an APK the way a person does before touching it: what is inside the zip,
 * what the manifest declares, which classes exist, which native ABIs it ships.
 *
 * This is the honest half of "an agent that works on APKs": reading is analysis,
 * and analysis needs no permission beyond the file the user opened. It does not
 * decompile to smali and it cannot rebuild or install anything — that needs a
 * toolchain (jadx, smali/baksmali, R8, apksig) and a different security model,
 * so it is not pretended here.
 *
 * Everything is pure Kotlin over a ByteArray: no Android framework, so the whole
 * thing is testable on the JVM.
 */
object ApkInspector {

    /** A zip whose first entry is not readable as an APK is reported as such. */
    fun inspect(bytes: ByteArray): Outcome<ApkSnapshot> {
        if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) {
            return Outcome.Failure(AppError.InvalidInput("not_an_apk"))
        }
        return runCatching {
            val entries = mutableListOf<ApkEntry>()
            val classes = linkedSetOf<String>()
            val abis = sortedSetOf<String>()
            var manifestBytes: ByteArray? = null
            var resourcesBytes: ByteArray? = null
            var dexCount = 0
            var signed = false

            ZipInputStream(bytes.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    val body = when {
                        name == "AndroidManifest.xml" -> readUpTo(zip, MAX_MANIFEST_BYTES)
                        name.endsWith(".dex") && isTopLevel(name) -> readUpTo(zip, MAX_DEX_BYTES)
                        name == "resources.arsc" -> readUpTo(zip, MAX_RESOURCES_BYTES)
                        else -> ByteArray(0)
                    }
                    entries += ApkEntry(name, if (body.isNotEmpty()) body.size.toLong() else entry.size.coerceAtLeast(0))
                    if (name == "AndroidManifest.xml") manifestBytes = body
                    if (name == "resources.arsc") resourcesBytes = body
                    if (name.endsWith(".dex") && isTopLevel(name)) {
                        dexCount++
                        val real = DexFile.classes(body)
                        if (real.isNotEmpty()) classes += real.map { it.descriptor }
                        else classes += classDescriptors(body)
                    }
                    if (name.startsWith("lib/")) {
                        name.split('/').getOrNull(1)?.let { if (it.isNotBlank()) abis += it }
                    }
                    if (name.startsWith("META-INF/") && (name.endsWith(".RSA") || name.endsWith(".DSA") ||
                            name.endsWith(".EC") || name.endsWith(".SF"))
                    ) {
                        signed = true
                    }
                    zip.closeEntry()
                }
            }
            val manifest = manifestBytes?.let { parseManifest(it) }
            val resources = resourcesBytes?.let { ArscParser.parse(it) }
            Outcome.Success(
                ApkSnapshot(
                    totalBytes = bytes.size.toLong(),
                    manifest = manifest,
                    entries = entries,
                    classes = classes.toList(),
                    abis = abis.toList(),
                    dexCount = dexCount,
                    signed = signed || entries.any { it.name == "META-INF/CERT.RSA" } ||
                        hasSigningBlock(bytes),
                    resources = resources,
                ),
            )
        }.getOrElse { Outcome.Failure(AppError.Unknown("apk_unreadable")) }
    }

    /**
     * Finds [query] inside the text an APK carries: class names, resource names,
     * URLs and the word soup of the string tables. Case-insensitive.
     */
    fun search(bytes: ByteArray, query: String, limit: Int = 60): Outcome<List<String>> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return Outcome.Failure(AppError.InvalidInput("query"))
        if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) {
            return Outcome.Failure(AppError.InvalidInput("not_an_apk"))
        }
        return runCatching {
            val hits = linkedSetOf<String>()
            ZipInputStream(bytes.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (hits.size < limit) {
                        val interesting = entry.name.endsWith(".dex") ||
                            entry.name == "resources.arsc" ||
                            entry.name == "AndroidManifest.xml" ||
                            entry.name.endsWith(".txt") || entry.name.endsWith(".json") ||
                            entry.name.endsWith(".xml")
                        if (interesting) {
                            val body = readUpTo(zip, MAX_SEARCH_BYTES)
                            readableStrings(body).forEach { text ->
                                if (hits.size < limit && text.lowercase().contains(needle)) {
                                    hits += text.take(300)
                                }
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            Outcome.Success(hits.toList())
        }.getOrElse { Outcome.Failure(AppError.Unknown("apk_unreadable")) }
    }

    /**
     * True when the APK carries an APK Signing Block, which is where v2 and v3
     * signatures live — outside the zip entries, so the v1 file scan misses them.
     */
    fun hasSigningBlock(bytes: ByteArray): Boolean {
        val magic = SIGNING_BLOCK_MAGIC
        var position = (bytes.size - SCAN_WINDOW).coerceAtLeast(0)
        while (position + magic.size <= bytes.size) {
            var matches = true
            for (index in magic.indices) {
                if (bytes[position + index] != magic[index]) {
                    matches = false
                    break
                }
            }
            if (matches) return true
            position++
        }
        return false
    }

    /** Every class a dex records in its class table, across all dex files. */
    fun classesOf(apk: ByteArray, limit: Int = 4_000): Outcome<List<DexClass>> = runCatching {
        val found = ArrayList<DexClass>()
        ZipInputStream(apk.inputStream().buffered()).use { zip ->
            while (found.size < limit) {
                val entry = zip.nextEntry ?: break
                if (entry.name.endsWith(".dex") && !entry.name.contains('/')) {
                    val body = readUpTo(zip, MAX_DEX_BYTES)
                    found += DexFile.classes(body, limit - found.size)
                }
                zip.closeEntry()
            }
        }
        Outcome.Success(found.toList())
    }.getOrElse { Outcome.Failure(AppError.Unknown("apk_unreadable")) }

    /** One class by dotted name, descriptor or fragment; null when absent. */
    fun findClass(apk: ByteArray, query: String): Outcome<DexClass> = runCatching {
        var hit: DexClass? = null
        ZipInputStream(apk.inputStream().buffered()).use { zip ->
            while (hit == null) {
                val entry = zip.nextEntry ?: break
                if (entry.name.endsWith(".dex") && !entry.name.contains('/')) {
                    val body = readUpTo(zip, MAX_DEX_BYTES)
                    hit = DexFile.find(body, query)
                }
                zip.closeEntry()
            }
        }
        hit?.let { Outcome.Success(it) }
            ?: Outcome.Failure(AppError.InvalidInput("class_not_found"))
    }.getOrElse { Outcome.Failure(AppError.Unknown("apk_unreadable")) }

    // ------------------------------------------------------------------ manifest

    fun parseManifest(axml: ByteArray): ApkManifest? {
        val elements = AxmlParser.parse(axml) ?: return null
        var packageName = ""
        var versionName: String? = null
        var versionCode: Long? = null
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var label: String? = null
        var theme: String? = null
        var icon: String? = null
        val permissions = mutableListOf<String>()
        val activities = mutableListOf<String>()
        val services = mutableListOf<String>()
        val receivers = mutableListOf<String>()
        val providers = mutableListOf<String>()

        for (element in elements) {
            when (element.name) {
                "manifest" -> {
                    packageName = element.string("package").orEmpty()
                    versionName = element.string("versionName")
                    versionCode = element.long("versionCode")
                }

                "uses-sdk" -> {
                    minSdk = element.int("minSdkVersion")
                    targetSdk = element.int("targetSdkVersion")
                }

                "uses-permission" -> element.string("name")?.let { permissions += it }
                "application" -> {
                    label = element.string("label")
                    theme = element.string("theme")
                    icon = element.string("icon")
                }
                "activity" -> element.string("name")?.let { activities += it }
                "service" -> element.string("name")?.let { services += it }
                "receiver" -> element.string("name")?.let { receivers += it }
                "provider" -> element.string("name")?.let { providers += it }
            }
        }
        if (packageName.isBlank()) return null
        return ApkManifest(
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            label = label,
            theme = theme,
            icon = icon,
            permissions = permissions,
            activities = activities,
            services = services,
            receivers = receivers,
            providers = providers,
        )
    }

    // ---------------------------------------------------------------------- dex

    /**
     * Class descriptors (`Lcom/example/Thing;`) from a dex file.
     *
     * A dex keeps names in a plain string table, so a scan of the bytes finds the
     * same names `dexlib` would list, without parsing instructions — good enough
     * to answer "what is in this app" and cheap enough for a phone. Names shorter
     * than four characters or containing spaces are rejected so a scan cannot
     * invent a class out of binary noise.
     */
    fun classDescriptors(dex: ByteArray): List<String> {
        if (dex.size < 8) return emptyList()
        val out = LinkedHashSet<String>()
        val builder = StringBuilder()
        var index = 0
        while (index < dex.size) {
            if (dex[index] == 'L'.code.toByte()) {
                builder.setLength(0)
                var walk = index + 1
                while (walk < dex.size) {
                    val c = dex[walk].toInt().toChar()
                    val allowed = c.isLetterOrDigit() || c == '/' || c == '_' || c == '$' || c == '-'
                    if (!allowed) break
                    builder.append(c)
                    walk++
                    if (builder.length > MAX_CLASS_NAME) break
                }
                if (walk < dex.size && dex[walk] == ';'.code.toByte() &&
                    builder.length >= 3 && builder.contains('/')
                ) {
                    out += "L$builder;"
                }
                index = walk
            } else {
                index++
            }
        }
        return out.toList()
    }

    // ----------------------------------------------------------------- internals

    private fun isTopLevel(name: String): Boolean = !name.contains('/')

    /** Printable runs of at least four characters, the way `strings(1)` finds them. */
    private fun readableStrings(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        val builder = StringBuilder()
        for (byte in bytes) {
            val c = byte.toInt().toChar()
            if (c.code in 0x20..0x7e) {
                builder.append(c)
            } else {
                if (builder.length >= 4) out += builder.toString()
                builder.setLength(0)
            }
            if (out.size >= MAX_STRINGS_SCANNED) return out
        }
        if (builder.length >= 4) out += builder.toString()
        return out
    }

    /** Reads one zip entry, keeping at most [max] bytes of it. */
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

    private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
    private const val MAX_DEX_BYTES = 24 * 1024 * 1024
    private const val MAX_RESOURCES_BYTES = 8 * 1024 * 1024
    private const val MAX_SEARCH_BYTES = 16 * 1024 * 1024
    private const val MAX_CLASS_NAME = 200
    private const val MAX_STRINGS_SCANNED = 20_000
    private const val SCAN_WINDOW = 256 * 1024
    private val SIGNING_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
}

/** One element of a binary XML document with its attributes as text. */
data class AxmlElement(
    val name: String,
    private val attributes: Map<String, String>,
) {
    fun string(name: String): String? = attributes[name]

    fun int(name: String): Int? = attributes[name]?.toIntOrNull()

    fun long(name: String): Long? = attributes[name]?.toLongOrNull()
}

/**
 * The binary XML (AXML) reader for `AndroidManifest.xml`.
 *
 * A manifest inside an APK is not text: it is a chunked structure with a string
 * pool and attributes addressed by index. This walks it and produces the same
 * element/attribute pairs a person sees after `apktool d`, which is all the
 * inspector needs. Anything it cannot understand stops the walk instead of
 * guessing.
 */
object AxmlParser {

    fun parse(bytes: ByteArray): List<AxmlElement>? {
        if (bytes.size < 8) return null
        if (readU16(bytes, 0) != 0x0003) return null
        var strings: List<String> = emptyList()
        val elements = mutableListOf<AxmlElement>()
        var position = 8
        while (position + 8 <= bytes.size) {
            val type = readU16(bytes, position)
            val headerSize = readU16(bytes, position + 2)
            val size = readU32(bytes, position + 4)
            if (size <= 0 || position + size > bytes.size) break
            when (type) {
                0x0001 -> strings = readStringPool(bytes, position, headerSize)
                0x0102 -> readElement(bytes, position, headerSize, strings)?.let { elements += it }
            }
            position += size
        }
        return if (elements.isEmpty()) null else elements
    }

    private fun readElement(
        bytes: ByteArray,
        start: Int,
        headerSize: Int,
        strings: List<String>,
    ): AxmlElement? {
        val nameIndex = readU32(bytes, start + 20)
        val name = strings.getOrNull(nameIndex) ?: return null
        val attributeStart = readU16(bytes, start + 24)
        val attributeSize = readU16(bytes, start + 26)
        val attributeCount = readU16(bytes, start + 28)
        if (attributeSize < 20 || attributeCount < 0) return null
        // Attributes follow the element extension, which begins after the node
        // header (chunk header + line + comment = 16 bytes).
        val attributesBase = start + 16 + attributeStart
        val attributes = LinkedHashMap<String, String>()
        for (index in 0 until attributeCount) {
            val base = attributesBase + index * attributeSize
            if (base + 20 > bytes.size) break
            // ns(4) name(4) rawValue(4) then a typed value: size(2) res0(1) type(1) data(4)
            val attributeName = strings.getOrNull(readU32(bytes, base + 4)) ?: continue
            val rawValue = readU32(bytes, base + 8)
            val valueType = bytes[base + 15].toInt() and 0xff
            val data = readU32(bytes, base + 16)
            val value = when {
                rawValue in 0 until strings.size -> strings[rawValue]
                valueType == 0x03 -> strings.getOrNull(data)
                valueType == 0x12 -> if (data != 0) "true" else "false"
                // 0x01 = a reference like @string/app_name, kept as an id so the
                // resource table can resolve it; 0x11 = a plain hex int.
                valueType == 0x01 || valueType == 0x11 ->
                    "0x" + (data.toLong() and 0xffffffffL).toString(16).padStart(8, '0')
                valueType == 0x10 -> (data.toLong() and 0xffffffffL).toString()
                else -> null
            } ?: continue
            attributes[attributeName] = value
        }
        return AxmlElement(name, attributes)
    }

    private fun readStringPool(bytes: ByteArray, start: Int, headerSize: Int): List<String> {
        val count = readU32(bytes, start + 8)
        val flags = readU32(bytes, start + 16)
        val stringsStart = readU32(bytes, start + 20)
        val utf8 = (flags and 0x100) != 0
        if (count <= 0 || count > 200_000) return emptyList()
        val out = ArrayList<String>(minOf(count, 20_000))
        val offsetsBase = start + headerSize
        for (index in 0 until minOf(count, 20_000)) {
            val offset = readU32(bytes, offsetsBase + index * 4)
            val base = start + stringsStart + offset
            if (base + 2 > bytes.size) break
            out += if (utf8) readUtf8String(bytes, base) else readUtf16String(bytes, base)
        }
        return out
    }

    private fun readUtf8String(bytes: ByteArray, base: Int): String {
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

    private fun readUtf16String(bytes: ByteArray, base: Int): String {
        var cursor = base
        var length = readU16(bytes, cursor)
        cursor += 2
        if (length and 0x8000 != 0) {
            length = ((length and 0x7fff) shl 16) or readU16(bytes, cursor)
            cursor += 2
        }
        val end = minOf(cursor + length * 2, bytes.size)
        return String(bytes, cursor, (end - cursor).coerceAtLeast(0), Charsets.UTF_16LE)
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int {
        if (offset + 2 > bytes.size) return -1
        return (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
    }

    private fun readU32(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return -1
        return (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
    }
}
