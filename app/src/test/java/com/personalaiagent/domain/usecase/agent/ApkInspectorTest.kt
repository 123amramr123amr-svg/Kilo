package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reads the fixture APK in `src/test/resources/fixtures/mini.apk`.
 *
 * The fixture is a real zip whose AndroidManifest.xml is a real binary AXML
 * document (made by `tools/make-apk-fixture.py`), so these tests exercise the
 * parser against the format a phone actually hands it.
 */
class ApkInspectorTest {

    private fun fixture(): ByteArray =
        javaClass.getResourceAsStream("/fixtures/mini.apk")?.use { it.readBytes() }
            ?: error("fixtures/mini.apk is missing")

    private fun snapshot(): ApkSnapshot {
        val result = ApkInspector.inspect(fixture())
        assertTrue("the fixture must read as an APK", result is Outcome.Success)
        return (result as Outcome.Success).value
    }

    @Test
    fun `the manifest is read out of binary xml`() {
        val manifest = snapshot().manifest
        assertNotNull("the manifest must parse", manifest)
        manifest!!
        assertEquals("com.example.mini", manifest.packageName)
        assertEquals("1.2", manifest.versionName)
        assertEquals(7L, manifest.versionCode)
        assertEquals(24, manifest.minSdk)
        assertEquals(34, manifest.targetSdk)
        assertEquals("0x7f010000", manifest.label)
        assertEquals(listOf("com.example.mini.MainActivity"), manifest.activities)
        assertEquals(listOf("com.example.mini.SyncService"), manifest.services)
        assertEquals(listOf("com.example.mini.BootReceiver"), manifest.receivers)
        assertEquals(listOf("com.example.mini.NotesProvider"), manifest.providers)
    }

    @Test
    fun `the label and theme resolve through the resource table`() {
        val apk = snapshot()
        val resources = apk.resources
        assertNotNull("resources.arsc must be read", resources)
        val label = resources!!.resolve(apk.manifest?.label)
        assertNotNull("the label reference must resolve", label)
        assertEquals("string/app_name", label!!.label)
        assertEquals("Mini App", label.value)

        val theme = resources.resolve(apk.manifest?.theme)
        assertEquals("style/AppTheme", theme?.label)
        assertEquals("Theme.Mini", theme?.value)
        assertEquals(3, resources.size)
    }

    @Test
    fun `a class summary comes out of the dex class table`() {
        val apk = fixture()
        val found = ApkInspector.findClass(apk, "com.example.mini.MainActivity")
        assertTrue("the class must be found: $found", found is Outcome.Success)
        val type = (found as Outcome.Success).value
        assertEquals("com.example.mini.MainActivity", type.name)
        assertEquals("android.app.Activity", type.superName)
        assertEquals(listOf("int counter"), type.fields.map { "${it.type} ${it.name}" })
        assertEquals(
            listOf("public void onCreate(Bundle)", "public void refresh()"),
            type.methods.map { it.signature },
        )
    }

    @Test
    fun `every class in the apk is listed with its methods`() {
        val classes = when (val result = ApkInspector.classesOf(fixture())) {
            is Outcome.Success -> result.value
            is Outcome.Failure -> error("classes must be read: ${result.error}")
        }
        assertEquals(
            listOf(
                "com.example.mini.MainActivity",
                "com.example.mini.data.ApiClient",
                "com.example.mini.data.model.Note",
            ),
            classes.map { it.name },
        )
        val note = classes.first { it.name.endsWith("Note") }
        // Fields keep the qualified type; method signatures use simple names.
        assertEquals(listOf("long id", "java.lang.String title"), note.fields.map { "${it.type} ${it.name}" })
        assertEquals(emptyList<String>(), note.methods.map { it.signature })
    }

    @Test
    fun `a class that is not there is reported, not invented`() {
        val result = ApkInspector.findClass(fixture(), "does.not.Exist")
        assertTrue(result is Outcome.Failure)
        assertEquals(AppError.InvalidInput("class_not_found"), (result as Outcome.Failure).error)
    }

    @Test
    fun `permissions are listed with their full names`() {
        val permissions = snapshot().manifest?.permissions.orEmpty()
        assertTrue(
            "both declared permissions must be there: $permissions",
            permissions.containsAll(
                listOf("android.permission.INTERNET", "android.permission.CAMERA"),
            ),
        )
    }

    @Test
    fun `entries native abis and the signature are reported`() {
        val apk = snapshot()
        assertTrue(apk.entries.any { it.name == "classes.dex" })
        assertTrue(apk.entries.any { it.name == "lib/arm64-v8a/libmini.so" })
        assertEquals(listOf("arm64-v8a"), apk.abis)
        assertEquals(1, apk.dexCount)
        assertTrue("META-INF/CERT.RSA means it is signed", apk.signed)
    }

    @Test
    fun `class names come out of the dex string table`() {
        val classes = snapshot().classes
        assertTrue("classes: $classes", classes.contains("Lcom/example/mini/MainActivity;"))
        assertTrue("classes: $classes", classes.contains("Lcom/example/mini/data/ApiClient;"))
    }

    @Test
    fun `searching finds a url and a class inside the apk`() {
        val url = ApkInspector.search(fixture(), "api.example.com")
        assertTrue(url is Outcome.Success)
        assertTrue(
            "the url must be found: $url",
            (url as Outcome.Success).value.any { it.contains("https://api.example.com/v1/notes") },
        )

        val klass = ApkInspector.search(fixture(), "MainActivity")
        assertTrue(
            "the class name must be found",
            (klass as Outcome.Success).value.any { it.contains("MainActivity") },
        )
    }

    @Test
    fun `something that is not an apk is refused, not parsed`() {
        val notAnApk = "just some text".toByteArray()
        val result = ApkInspector.inspect(notAnApk)
        assertTrue(result is Outcome.Failure)
        assertEquals(AppError.InvalidInput("not_an_apk"), (result as Outcome.Failure).error)
    }

    @Test
    fun `an empty search is an error the model can act on`() {
        val result = ApkInspector.search(fixture(), "   ")
        assertTrue(result is Outcome.Failure)
        assertEquals(AppError.InvalidInput("query"), (result as Outcome.Failure).error)
    }
}
