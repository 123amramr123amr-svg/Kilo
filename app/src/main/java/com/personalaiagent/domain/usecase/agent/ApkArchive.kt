package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One file inside an APK, kept as bytes so it can be replaced and written back. */
class ArchiveEntry(val name: String, val bytes: ByteArray, val directory: Boolean = false)

/**
 * An APK opened as what it is: a zip of files.
 *
 * This is the door to *changing* an APK without a compiler: swap one entry, write
 * the archive back, and the result is a new APK that android can install — once it
 * is signed. Nothing here rewrites code; it rewrites files.
 */
class ApkArchive(entries: List<ArchiveEntry>) {

    val entries: List<ArchiveEntry> = entries

    fun find(name: String): ArchiveEntry? = entries.firstOrNull { it.name == name }

    fun get(name: String): ByteArray? = find(name)?.bytes

    fun replace(name: String, bytes: ByteArray): ApkArchive =
        ApkArchive(entries.map { if (it.name == name) ArchiveEntry(name, bytes) else it })

    fun put(entry: ArchiveEntry): ApkArchive =
        if (entries.any { it.name == entry.name }) replace(entry.name, entry.bytes)
        else ApkArchive(entries + entry)

    fun remove(name: String): ApkArchive = ApkArchive(entries.filterNot { it.name == name })

    /** Drops `META-INF` signature files: a re-signed APK must not carry the old ones. */
    fun withoutOldSignature(): ApkArchive = ApkArchive(
        entries.filterNot { entry ->
            entry.name.startsWith("META-INF/") &&
                SIGNATURE_NAMES.any { entry.name.endsWith(it) } &&
                entry.name.count { it == '/' } == 1
        },
    )

    fun toBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { entry ->
                val zipEntry = ZipEntry(entry.name)
                zipEntry.time = FIXED_TIME
                if (entry.directory || entry.name.endsWith("/")) {
                    zip.putNextEntry(zipEntry)
                } else {
                    // Native libraries are stored uncompressed so the loader can map
                    // them without unpacking; everything else is deflated.
                    if (entry.name.startsWith("lib/") && entry.name.endsWith(".so")) {
                        val crc = java.util.zip.CRC32().apply { update(entry.bytes) }
                        zipEntry.method = ZipEntry.STORED
                        zipEntry.size = entry.bytes.size.toLong()
                        zipEntry.compressedSize = entry.bytes.size.toLong()
                        zipEntry.crc = crc.value
                    }
                    zip.putNextEntry(zipEntry)
                    zip.write(entry.bytes)
                }
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private companion object {
        /** 1980-01-01, the zip epoch: the same archive builds to the same bytes. */
        const val FIXED_TIME = 315_532_800_000L
        val SIGNATURE_NAMES = listOf(".RSA", ".DSA", ".EC", ".SF", "MANIFEST.MF")
    }
}

object ApkArchiveReader {

    /** Bounded so a hostile zip cannot exhaust the phone. */
    fun read(bytes: ByteArray, maxTotalBytes: Long = 128L * 1024 * 1024): Outcome<ApkArchive> {
        if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) {
            return Outcome.Failure(AppError.InvalidInput("not_an_apk"))
        }
        return runCatching {
            val entries = ArrayList<ArchiveEntry>()
            var total = 0L
            ZipInputStream(bytes.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) {
                        entries += ArchiveEntry(entry.name, ByteArray(0), directory = true)
                    } else {
                        val body = zip.readBytes()
                        total += body.size
                        if (total > maxTotalBytes) {
                            return@use Outcome.Failure(AppError.InvalidInput("apk_too_large"))
                        }
                        entries += ArchiveEntry(entry.name, body)
                    }
                    zip.closeEntry()
                }
            }
            Outcome.Success(ApkArchive(entries))
        }.getOrElse { Outcome.Failure(AppError.Unknown("apk_unreadable")) }
    }
}
