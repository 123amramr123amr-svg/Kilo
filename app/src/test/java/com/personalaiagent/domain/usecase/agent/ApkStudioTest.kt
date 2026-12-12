package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The write half of APK work: repack, edit a resource, sign, and end with a file
 * the platform would accept. Everything runs on the JVM against the real fixture,
 * so signing is checked with apksig's own verifier rather than trusted.
 */
class ApkStudioTest {

    private fun fixture(): ByteArray =
        javaClass.getResourceAsStream("/fixtures/mini.apk")?.use { it.readBytes() }
            ?: error("fixtures/mini.apk is missing")

    private fun archive(): ApkArchive {
        val result = ApkArchiveReader.read(fixture())
        assertTrue("the fixture must open: $result", result is Outcome.Success)
        return (result as Outcome.Success).value
    }

    private fun arsc(): ByteArray = archive().get("resources.arsc")!!

    // -------------------------------------------------------------- repacking

    @Test
    fun `an archive is read, one entry replaced and written back intact`() {
        val original = archive()
        val rebuilt = original.replace("res/raw/note.txt", "patched note".toByteArray()).toBytes()

        val reread = ApkArchiveReader.read(rebuilt)
        assertTrue(reread is Outcome.Success)
        val entries = (reread as Outcome.Success).value
        assertEquals(original.entries.size, entries.entries.size)
        assertEquals(
            "patched note",
            entries.get("res/raw/note.txt")?.toString(Charsets.UTF_8),
        )
        assertNotNull("the manifest must survive a repack", entries.get("AndroidManifest.xml"))
    }

    @Test
    fun `an old signature is removed before a new one is written`() {
        val cleaned = archive().withoutOldSignature()
        assertTrue(cleaned.entries.none { it.name == "META-INF/CERT.RSA" })
        assertNotNull(cleaned.get("classes.dex"))
    }

    // --------------------------------------------------------------- patching

    @Test
    fun `one text value in resources arsc is replaced`() {
        val patched = ResourcePatcher.replaceValue(arsc(), "Mini App", "Kilo Studio")
        assertTrue("the patch must apply: $patched", patched is Outcome.Success)
        val table = ArscParser.parse((patched as Outcome.Success).value)
        assertNotNull(table)
        assertEquals(3, table!!.size)
        val label = table.resolve("0x7f010000")
        assertEquals("string/app_name", label?.label)
        assertEquals("Kilo Studio", label?.value)
    }

    @Test
    fun `text that is not in the table is refused, not invented`() {
        val result = ResourcePatcher.replaceValue(arsc(), "Not In This App", "x")
        assertTrue(result is Outcome.Failure)
        assertTrue((result as Outcome.Failure).error.toString().contains("value_not_found"))
    }

    // ---------------------------------------------------------------- signing

    @Test
    fun `a generated key carries a certificate that verifies`() {
        val key = SigningKeys.create()
        assertTrue("key creation: $key", key is Outcome.Success)
        val signing = (key as Outcome.Success).value
        signing.certificate.verify(signing.certificate.publicKey)
        assertTrue(signing.certificate.subjectX500Principal.name.contains("CN=kilo"))
        assertTrue(signing.certificate.notAfter.after(signing.certificate.notBefore))
        assertEquals(95, signing.fingerprint.length) // 32 hex bytes joined by ':'
    }

    @Test
    fun `an apk signed with a fresh key verifies, and an unsigned one does not`() {
        val unsigned = archive().withoutOldSignature().toBytes()
        assertTrue(
            "the fixture itself is unsigned by apksig: ${ApkSignerTool.verifyReport(unsigned)}",
            !ApkSignerTool.verify(unsigned),
        )

        val key = (SigningKeys.create() as Outcome.Success).value
        val signed = ApkSignerTool.sign(unsigned, key)
        assertTrue("signing: $signed", signed is Outcome.Success)
        val bytes = (signed as Outcome.Success).value
        assertTrue(
            "the signature must verify: ${ApkSignerTool.verifyReport(bytes)}",
            ApkSignerTool.verify(bytes),
        )
        assertTrue("the signature block must be there", bytes.size > unsigned.size)
    }

    // -------------------------------------------------------------- end to end

    @Test
    fun `patch, sign, and the app the phone sees has the new label`() {
        val original = archive()
        val patchedTable = (ResourcePatcher.replaceValue(
            original.get("resources.arsc")!!,
            "Mini App",
            "Kilo Studio",
        ) as Outcome.Success).value
        val rebuilt = original.replace("resources.arsc", patchedTable).toBytes()

        val key = (SigningKeys.create() as Outcome.Success).value
        val signed = (ApkSignerTool.sign(rebuilt, key) as Outcome.Success).value

        val inspect = ApkInspector.inspect(signed)
        assertTrue(inspect is Outcome.Success)
        val snapshot = (inspect as Outcome.Success).value
        assertEquals("com.example.mini", snapshot.manifest?.packageName)
        assertEquals("Kilo Studio", snapshot.resources?.resolve(snapshot.manifest?.label)?.value)
        assertTrue("a real signature must be readable back", snapshot.signed)
        assertTrue(ApkSignerTool.verify(signed))
    }
}
