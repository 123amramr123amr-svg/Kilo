package com.personalaiagent.domain.usecase

import com.personalaiagent.domain.model.ToolCall
import com.personalaiagent.domain.usecase.agent.AgentToolCatalog
import com.personalaiagent.domain.usecase.agent.ChangeBroker
import com.personalaiagent.domain.usecase.agent.ProjectMemory
import com.personalaiagent.domain.usecase.agent.AgentToolExecutor
import com.personalaiagent.domain.usecase.agent.ToolContext
import com.personalaiagent.domain.usecase.agent.QuestionBroker
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolExecutorTest {

    private val workspace = FakeWorkspaceRepository()
    private val device = FakeDeviceControl()
    private val executor = testExecutor(workspace = workspace, device = device)

    private fun call(name: String, args: String) = ToolCall(id = "call-1", name = name, arguments = args)

    @Test
    fun `write then read returns the file content`() = runTest {
        val write = executor.execute(call(AgentToolCatalog.WRITE_FILE, """{"path":"notes/a.txt","content":"hello"}"""))
        assertTrue(write.ok)
        assertEquals("hello", workspace.files["notes/a.txt"])

        val read = executor.execute(call(AgentToolCatalog.READ_FILE, """{"path":"notes/a.txt"}"""))
        assertTrue(read.ok)
        assertTrue(read.output.contains("hello"))
    }

    @Test
    fun `append adds to the existing content`() = runTest {
        workspace.files["log.txt"] = "line1\n"
        val result = executor.execute(call(AgentToolCatalog.APPEND_FILE, """{"path":"log.txt","content":"line2"}"""))
        assertTrue(result.ok)
        assertEquals("line1\nline2", workspace.files["log.txt"])
    }

    @Test
    fun `a text file with any extension is written as-is`() = runTest {
        // The point of the review: nothing restricts the agent to a list of types.
        val source = "print('hi')\n"
        val py = executor.execute(call(AgentToolCatalog.WRITE_FILE, """{"path":"tools/build.py","content":"print('hi')\n"}"""))
        assertTrue(py.ok)
        assertEquals(source, workspace.files["tools/build.py"])

        val html = executor.execute(
            call(AgentToolCatalog.WRITE_FILE, """{"path":"site/index.html","content":"<h1>hi</h1>"}"""),
        )
        assertTrue(html.ok)
        assertEquals("<h1>hi</h1>", workspace.files["site/index.html"])
    }

    @Test
    fun `a binary path is refused with the right tool instead of writing text`() = runTest {
        val pdf = executor.execute(
            call(AgentToolCatalog.WRITE_FILE, """{"path":"report.pdf","content":"%PDF-1.4 fake"}"""),
        )
        assertFalse(pdf.ok)
        assertTrue(pdf.output.contains("export_pdf"))
        assertNull(workspace.files["report.pdf"])

        val apk = executor.execute(
            call(AgentToolCatalog.WRITE_FILE, """{"path":"app.apk","content":"not really"}"""),
        )
        assertFalse(apk.ok)
        assertTrue(apk.output.contains("cannot be produced on the phone"))
        assertNull(workspace.files["app.apk"])
    }

    @Test
    fun `list reports files`() = runTest {
        workspace.files["a.txt"] = "1"
        workspace.files["b.txt"] = "22"
        val result = executor.execute(call(AgentToolCatalog.LIST_FILES, "{\"path\":\"\"}"))
        assertTrue(result.ok)
        assertTrue(result.output.contains("a.txt"))
        assertTrue(result.output.contains("b.txt"))
    }

    @Test
    fun `missing file returns an error result instead of throwing`() = runTest {
        val result = executor.execute(call(AgentToolCatalog.READ_FILE, """{"path":"ghost.txt"}"""))
        assertFalse(result.ok)
        assertTrue(result.output.startsWith("ERROR"))
    }

    @Test
    fun `traversal attempt is rejected`() = runTest {
        val result = executor.execute(call(AgentToolCatalog.WRITE_FILE, """{"path":"../escape.txt","content":"x"}"""))
        assertFalse(result.ok)
        assertTrue(workspace.files.keys.none { it.contains("escape") })
    }

    @Test
    fun `unknown tool is rejected`() = runTest {
        val result = executor.execute(call("format_disk", "{}"))
        assertFalse(result.ok)
    }

    @Test
    fun `malformed json does not crash the agent`() = runTest {
        val result = executor.execute(call(AgentToolCatalog.READ_FILE, "{not json"))
        assertFalse(result.ok)
    }

    @Test
    fun `no workspace yields a helpful message`() = runTest {
        val empty = testExecutor(workspace = FakeWorkspaceRepository(workspace = null), json = Json)
        val result = empty.execute(call(AgentToolCatalog.LIST_FILES, "{\"path\":\"\"}"))
        assertFalse(result.ok)
        assertTrue(result.output.contains("workspace", ignoreCase = true))
    }

    @Test
    fun `delete removes the file`() = runTest {
        workspace.files["old.txt"] = "x"
        val result = executor.execute(call(AgentToolCatalog.DELETE_PATH, """{"path":"old.txt"}"""))
        assertTrue(result.ok)
        assertFalse(workspace.files.containsKey("old.txt"))
    }

    @Test
    fun `open_app launches the requested app`() = runTest {
        val device = FakeDeviceControl()
        val executor = testExecutor(
            workspace = workspace,
            device = device,
        )
        val result = executor.execute(call(AgentToolCatalog.OPEN_APP, """{"app":"WhatsApp"}"""))
        assertTrue(result.ok)
        assertEquals(listOf("open_app:com.whatsapp"), device.actions)
    }

    @Test
    fun `unknown app reports an error without crashing`() = runTest {
        val device = FakeDeviceControl()
        val executor = testExecutor(workspace = workspace, json = Json, device = device)
        val result = executor.execute(call(AgentToolCatalog.OPEN_APP, """{"app":"Nope"}"""))
        assertFalse(result.ok)
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `web search and url open reach the device layer`() = runTest {
        val device = FakeDeviceControl()
        val executor = testExecutor(workspace = workspace, json = Json, device = device)
        executor.execute(call(AgentToolCatalog.WEB_SEARCH, """{"query":"طقس الغردقة"}"""))
        executor.execute(call(AgentToolCatalog.OPEN_URL, """{"url":"example.com"}"""))
        assertEquals(listOf("web_search:طقس الغردقة", "open_url:example.com"), device.actions)
    }

    @Test
    fun `generate_image saves the picture into the workspace`() = runTest {
        val generator = FakeImageGeneration()
        val executor = testExecutor(workspace = workspace, json = Json, image = generator)
        val result = executor.execute(
            call(AgentToolCatalog.GENERATE_IMAGE, """{"prompt":"قطة زرقاء","file_name":"cat.png"}"""),
            ToolContext(providerId = "p1", modelId = "gpt-image-1"),
        )
        assertTrue(result.ok)
        assertEquals("قطة زرقاء", generator.lastPrompt)
        assertTrue(workspace.files.keys.any { it == "generated/cat.png" })
    }

    @Test
    fun `generate_image without a provider fails clearly`() = runTest {
        val executor = testExecutor(workspace = workspace, json = Json)
        val result = executor.execute(call(AgentToolCatalog.GENERATE_IMAGE, """{"prompt":"x"}"""))
        assertFalse(result.ok)
    }

    @Test
    fun `read_file honours offset and limit`() = runTest {
        workspace.files["long.txt"] = "0123456789"
        val result = executor.execute(
            call(AgentToolCatalog.READ_FILE, """{"path":"long.txt","offset":2,"limit":4}"""),
        )
        assertTrue(result.ok)
        assertTrue(result.output.contains("2345"))
    }

    @Test
    fun `catalog exposes json schemas and a system prompt`() {
        assertEquals(32, AgentToolCatalog.tools.size)
        AgentToolCatalog.tools.forEach { tool ->
            val schema = Json.parseToJsonElement(tool.parametersJson)
            assertTrue(schema.toString().contains("object"))
        }
        assertTrue(AgentToolCatalog.systemPrompt("My files").contains("My files"))
    }

    // ------------------------------------------------------- phase-9 tool surface

    @Test
    fun `edit replaces a unique match and keeps the rest`() = runTest {
        workspace.files["a.txt"] = "one\ntwo\nthree"
        val result = executor.execute(
            call(AgentToolCatalog.EDIT, """{"path":"a.txt","old_string":"two","new_string":"TWO"}"""),
        )
        assertTrue(result.ok)
        assertEquals("one\nTWO\nthree", workspace.files["a.txt"])
    }

    @Test
    fun `edit refuses an ambiguous match instead of guessing`() = runTest {
        workspace.files["a.txt"] = "x\nx"
        val result = executor.execute(
            call(AgentToolCatalog.EDIT, """{"path":"a.txt","old_string":"x","new_string":"y"}"""),
        )
        assertFalse(result.ok)
        assertEquals("x\nx", workspace.files["a.txt"])
    }

    @Test
    fun `edit with replace_all changes every occurrence`() = runTest {
        workspace.files["a.txt"] = "x x x"
        val result = executor.execute(
            call(
                AgentToolCatalog.EDIT,
                """{"path":"a.txt","old_string":"x","new_string":"y","replace_all":true}""",
            ),
        )
        assertTrue(result.ok)
        assertEquals("y y y", workspace.files["a.txt"])
    }

    @Test
    fun `patch applies all edits or none`() = runTest {
        workspace.files["a.txt"] = "alpha\nbeta"
        val ok = executor.execute(
            call(
                AgentToolCatalog.PATCH,
                """{"path":"a.txt","edits":[{"old_string":"alpha","new_string":"A"},{"old_string":"beta","new_string":"B"}]}""",
            ),
        )
        assertTrue(ok.ok)
        assertEquals("A\nB", workspace.files["a.txt"])

        val failed = executor.execute(
            call(
                AgentToolCatalog.PATCH,
                """{"path":"a.txt","edits":[{"old_string":"A","new_string":"Z"},{"old_string":"missing","new_string":"Q"}]}""",
            ),
        )
        assertFalse(failed.ok)
        assertEquals("A\nB", workspace.files["a.txt"])
    }

    @Test
    fun `grep finds the line and reports path and number`() = runTest {
        workspace.files["src/Main.kt"] = "fun main() {}\nval x = 42"
        workspace.files["src/Other.kt"] = "val y = 1"
        val result = executor.execute(call(AgentToolCatalog.GREP, """{"pattern":"42"}"""))
        assertTrue(result.ok)
        assertTrue(result.output.contains("src/Main.kt:2"))
        assertFalse(result.output.contains("Other.kt"))
    }

    @Test
    fun `glob matches root files with a leading double star`() = runTest {
        workspace.files["build.gradle.kts"] = "x"
        workspace.files["app/src/Main.kt"] = "y"
        val result = executor.execute(call(AgentToolCatalog.GLOB, """{"pattern":"**/*.kt"}"""))
        assertTrue(result.ok)
        assertTrue(result.output.contains("app/src/Main.kt"))
        assertFalse(result.output.contains("build.gradle.kts"))
    }

    @Test
    fun `shell runs through the injected executor and reports the workdir`() = runTest {
        val shell = FakeShellExecutor()
        val executor = testExecutor(workspace = workspace, shell = shell)
        val result = executor.execute(call(AgentToolCatalog.SHELL, """{"command":"ls -la","timeout_seconds":5}"""))
        assertTrue(result.ok)
        assertEquals(listOf("ls -la"), shell.commands)
        assertEquals(5_000L, shell.lastTimeout)
    }

    @Test
    fun `shell refuses a destructive command before touching the device`() = runTest {
        val shell = FakeShellExecutor()
        val executor = testExecutor(workspace = workspace, shell = shell)
        val result = executor.execute(call(AgentToolCatalog.SHELL, """{"command":"rm -rf /"}"""))
        assertFalse(result.ok)
        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun `skill without a name lists what is installed`() = runTest {
        val result = executor.execute(call(AgentToolCatalog.SKILL, "{}"))
        assertTrue(result.ok)
        assertTrue(result.output.contains("code-review"))
    }

    @Test
    fun `skill with a name returns its body`() = runTest {
        val result = executor.execute(call(AgentToolCatalog.SKILL, """{"name":"code-review"}"""))
        assertTrue(result.ok)
        assertTrue(result.output.contains("list real problems"))
    }

    @Test
    fun `skill with an unknown name says so and lists the real ones`() = runTest {
        val result = executor.execute(call(AgentToolCatalog.SKILL, """{"name":"nope"}"""))
        assertFalse(result.ok)
        assertTrue(result.output.contains("code-review"))
    }

    @Test
    fun `diagnostics flags an unclosed bracket`() = runTest {
        workspace.files["Main.kt"] = "fun main() {\n    println(1)\n"
        val result = executor.execute(call(AgentToolCatalog.DIAGNOSTICS, """{"path":"Main.kt"}"""))
        assertTrue(result.output.contains("never closed") || result.output.contains("unclosed"))
    }

    @Test
    fun `question suspends until the user answers`() = runTest {
        val broker = QuestionBroker()
        val executor = testExecutor(workspace = workspace, questions = broker)
        val pending = async { executor.execute(call(AgentToolCatalog.QUESTION, """{"question":"Which file?"}""")) }
        // The broker publishes the question, the "user" answers it.
        val asked = broker.pending.first { it != null }!!
        assertEquals("Which file?", asked.question)
        broker.answer("a.txt")
        val result = pending.await()
        assertTrue(result.ok)
        assertTrue(result.output.contains("a.txt"))
    }

    // ------------------------------------------------------- the approval gate

    @Test
    fun `a write waits for the user and only then changes the file`() = runTest {
        val settings = FakeSettingsRepository()
        val changes = ChangeBroker(settings)
        val checkpoints = FakeCheckpointStore()
        val gated = testExecutor(
            workspace = workspace,
            settings = settings,
            changes = changes,
            checkpoints = checkpoints,
        )

        val pending = async {
            gated.execute(call(AgentToolCatalog.WRITE_FILE, """{"path":"gated.txt","content":"hi"}"""))
        }
        changes.pending.first { it != null }

        // Nothing has been written while the dialog is up.
        assertFalse(workspace.files.containsKey("gated.txt"))
        assertEquals("gated.txt", changes.pending.value!!.path)
        assertEquals(1, changes.pending.value!!.diff.added)

        changes.approve()
        val result = pending.await()
        assertTrue(result.ok)
        assertEquals("hi", workspace.files["gated.txt"])
        assertEquals(1, checkpoints.entries.size)
        assertNull(checkpoints.entries.first().before)
    }

    @Test
    fun `a rejected write tells the model nothing changed`() = runTest {
        val settings = FakeSettingsRepository()
        val changes = ChangeBroker(settings)
        val checkpoints = FakeCheckpointStore()
        val gated = testExecutor(
            workspace = workspace,
            settings = settings,
            changes = changes,
            checkpoints = checkpoints,
        )
        workspace.files["keep.txt"] = "original"

        val pending = async {
            gated.execute(call(AgentToolCatalog.WRITE_FILE, """{"path":"keep.txt","content":"overwritten"}"""))
        }
        changes.pending.first { it != null }
        changes.reject()

        val result = pending.await()
        assertFalse(result.ok)
        assertTrue(result.output.contains("NOT modified"))
        assertEquals("original", workspace.files["keep.txt"])
        assertTrue(checkpoints.entries.isEmpty())
    }

    @Test
    fun `an approved edit records the text it replaced`() = runTest {
        val settings = FakeSettingsRepository()
        val changes = ChangeBroker(settings)
        val checkpoints = FakeCheckpointStore()
        val gated = testExecutor(
            workspace = workspace,
            settings = settings,
            changes = changes,
            checkpoints = checkpoints,
        )
        workspace.files["doc.txt"] = "one\ntwo\n"

        val pending = async {
            gated.execute(
                call(
                    AgentToolCatalog.EDIT,
                    """{"path":"doc.txt","old_string":"two","new_string":"2"}""",
                ),
            )
        }
        changes.pending.first { it != null }
        changes.approve()
        assertTrue(pending.await().ok)

        assertEquals("one\n2\n", workspace.files["doc.txt"])
        assertEquals("one\ntwo\n", checkpoints.entries.first().before)
    }

    @Test
    fun `remember writes a rule into AURA dot md and can be undone`() = runTest {
        val checkpoints = FakeCheckpointStore()
        val withMemory = testExecutor(workspace = workspace, checkpoints = checkpoints)

        val result = withMemory.execute(
            call(AgentToolCatalog.REMEMBER, """{"note":"always answer in Egyptian Arabic"}"""),
        )
        assertTrue(result.ok)
        assertTrue(workspace.files[ProjectMemory.FILE_NAME].orEmpty().contains("Egyptian Arabic"))
        assertEquals(ProjectMemory.FILE_NAME, checkpoints.entries.single().path)
        assertNull(checkpoints.entries.single().before)
    }

    @Test
    fun `a tool that throws costs the call, not the whole answer`() = runTest {
        val device = FakeDeviceControl().apply { throwOnOpen = IllegalStateException("OEM intent exploded") }
        val executor = testExecutor(workspace = workspace, device = device)

        val result = executor.execute(call(AgentToolCatalog.OPEN_APP, """{"app":"WhatsApp"}"""))

        assertFalse(result.ok)
        assertTrue(result.output.startsWith("ERROR"))
        assertTrue(result.output.contains("OEM intent exploded"))
        // The executor is still usable afterwards.
        assertTrue(executor.execute(call(AgentToolCatalog.LIST_FILES, "{}")).ok)
    }

    @Test
    fun `an empty shell command says which argument is missing`() = runTest {
        val result = executor.execute(call(AgentToolCatalog.SHELL, "{}"))
        assertFalse(result.ok)
        // It used to say "Invalid path (empty command)", which sent the model
        // hunting for a path problem it did not have.
        assertFalse(result.output.contains("Invalid path"))
        assertTrue(result.output.contains("`command`"))
    }

    @Test
    fun `reading a binary file is answered in one honest line`() = runTest {
        workspace.files["app.apk"] = "PK\u0003\u0004binary"
        val result = executor.execute(call(AgentToolCatalog.READ_FILE, """{"path":"app.apk"}"""))
        assertTrue("a binary read is an answer, not a crash", result.ok)
        assertTrue(result.output.contains("binary file"))
        assertTrue(result.output.contains("read_file only returns text"))
    }


    @Test
    fun `apk_info answers with the package and permissions of a real apk`() = runTest {
        workspace.binaries["app.apk"] = javaClass.getResourceAsStream("/fixtures/mini.apk")!!
            .use { it.readBytes() }
        val result = executor.execute(call(AgentToolCatalog.APK_INFO, """{"path":"app.apk"}"""))

        assertTrue(result.ok)
        assertTrue(result.output, result.output.contains("package: com.example.mini"))
        assertTrue(result.output, result.output.contains("android.permission.INTERNET"))
        assertTrue(result.output, result.output.contains("activities"))
    }

    @Test
    fun `apk_files lists entries by prefix, apk_search finds text`() = runTest {
        workspace.binaries["app.apk"] = javaClass.getResourceAsStream("/fixtures/mini.apk")!!
            .use { it.readBytes() }

        val files = executor.execute(
            call(AgentToolCatalog.APK_FILES, """{"path":"app.apk","prefix":"lib/"}"""),
        )
        assertTrue(files.ok)
        assertTrue(files.output, files.output.contains("lib/arm64-v8a/libmini.so"))

        val search = executor.execute(
            call(AgentToolCatalog.APK_SEARCH, """{"path":"app.apk","query":"api.example"}"""),
        )
        assertTrue(search.ok)
        assertTrue(search.output, search.output.contains("https://api.example.com/v1/notes"))
    }

    @Test
    fun `apk_smali disassembles a class from the workspace`() = runTest {
        workspace.binaries["app.apk"] = javaClass.getResourceAsStream("/fixtures/mini.apk")!!
            .use { it.readBytes() }
        val result = executor.execute(
            call(AgentToolCatalog.APK_SMALI, """{"path":"app.apk","class":"MainActivity"}"""),
        )
        assertTrue(result.output, result.ok)
        assertTrue(result.output, result.output.contains(".class public Lcom/example/mini/MainActivity;"))
        assertTrue(result.output, result.output.contains("const-string v0, \"https://api.example.com/v1/notes\""))
    }

    @Test
    fun `an apk is patched, signed and handed to the installer`() = runTest {
        workspace.binaries["app.apk"] = javaClass.getResourceAsStream("/fixtures/mini.apk")!!
            .use { it.readBytes() }

        val patched = executor.execute(
            call(
                AgentToolCatalog.APK_PATCH,
                """{"path":"app.apk","out":"new.apk","from":"Mini App","to":"Kilo Studio"}""",
            ),
        )
        assertTrue(patched.output, patched.ok)
        assertTrue(patched.output, patched.output.contains("Unsigned"))

        // The new APK reads back from the workspace with the new label.
        val info = executor.execute(call(AgentToolCatalog.APK_INFO, """{"path":"new.apk"}"""))
        assertTrue(info.output, info.output.contains("label: Kilo Studio (string/app_name)"))

        val signed = executor.execute(
            call(AgentToolCatalog.APK_SIGN, """{"path":"new.apk","out":"signed.apk"}"""),
        )
        assertTrue(signed.output, signed.ok)
        assertTrue(signed.output, signed.output.contains("signature verified"))

        val installed = executor.execute(call(AgentToolCatalog.APK_INSTALL, """{"path":"signed.apk"}"""))
        assertTrue(installed.output, installed.ok)
        assertTrue(device.actions.any { it.startsWith("install:signed.apk:") })
    }

    @Test
    fun `an unsigned apk is refused by the installer, not by the platform`() = runTest {
        workspace.binaries["raw.apk"] = javaClass.getResourceAsStream("/fixtures/mini.apk")!!
            .use { it.readBytes() }
        val result = executor.execute(call(AgentToolCatalog.APK_INSTALL, """{"path":"raw.apk"}"""))
        assertFalse(result.ok)
        assertTrue(result.output, result.output.contains("apk_sign"))
    }

    @Test
    fun `apk_class summarises a class, apk_resources lists the table`() = runTest {
        workspace.binaries["app.apk"] = javaClass.getResourceAsStream("/fixtures/mini.apk")!!
            .use { it.readBytes() }

        val klass = executor.execute(
            call(AgentToolCatalog.APK_CLASS, """{"path":"app.apk","class":"MainActivity"}"""),
        )
        assertTrue(klass.ok)
        assertTrue(klass.output, klass.output.contains("com.example.mini.MainActivity"))
        assertTrue(klass.output, klass.output.contains("public void onCreate(Bundle)"))

        val resources = executor.execute(
            call(AgentToolCatalog.APK_RESOURCES, """{"path":"app.apk","query":"app_name"}"""),
        )
        assertTrue(resources.ok)
        assertTrue(resources.output, resources.output.contains("string/app_name = Mini App"))

        val info = executor.execute(call(AgentToolCatalog.APK_INFO, """{"path":"app.apk"}"""))
        assertTrue(info.ok)
        assertTrue(info.output, info.output.contains("label: Mini App (string/app_name)"))
    }

    @Test
    fun `apk tools refuse a file that is not an apk`() = runTest {
        workspace.binaries["notes.txt"] = "plain text".toByteArray()
        val result = executor.execute(call(AgentToolCatalog.APK_INFO, """{"path":"notes.txt"}"""))

        assertFalse(result.ok)
        assertTrue(result.output, result.output.contains("ERROR"))
    }


    @Test
    fun `a half-written source file is called out instead of silently saved`() = runTest {
        // The defect this guards against: an answer cut by the output limit wrote a
        // file that saved fine and failed to compile much later.
        val write = executor.execute(
            call(
                AgentToolCatalog.WRITE_FILE,
                """{"path":"src/Main.kt","content":"fun main() { println(1)"}""",
            ),
        )
        assertTrue(write.ok)
        assertTrue(write.output, write.output.contains("looks incomplete"))
        assertTrue("append_file is the way forward", write.output.contains("append_file"))
    }

    @Test
    fun `a balanced source file gets no warning`() = runTest {
        val write = executor.execute(
            call(
                AgentToolCatalog.WRITE_FILE,
                """{"path":"src/Ok.kt","content":"fun main() { println(1) }"}""",
            ),
        )
        assertTrue(write.ok)
        assertFalse(write.output, write.output.contains("looks incomplete"))
    }

    @Test
    fun `an oversized write is refused with a way to finish the job`() = runTest {
        val huge = "x".repeat(com.personalaiagent.core.AppConstants.MAX_TOOL_WRITE_CHARS + 1)
        val write = executor.execute(
            call(
                AgentToolCatalog.WRITE_FILE,
                """{"path":"big.txt","content":"$huge"}""",
            ),
        )
        assertFalse("a write that cannot arrive whole is refused", write.ok)
        assertTrue(write.output, write.output.contains("append_file"))
        assertFalse("nothing half-written on disk", workspace.files.containsKey("big.txt"))
    }

    @Test
    fun `pdf_pages cuts a workspace pdf and writes the result as a pdf`() = runTest {
        workspace.binaries["pdf/report.pdf"] = com.personalaiagent.core.buildPdfFixture(pages = 3)

        val result = executor.execute(
            call(AgentToolCatalog.PDF_PAGES, """{"path":"pdf/report.pdf","pages":"2-3"}"""),
        )

        assertTrue(result.output, result.ok)
        val written = workspace.binaries["pdf/report-cut.pdf"]
        assertTrue("the cut file was written", written != null)
        assertEquals(2, com.personalaiagent.core.PdfPages.pageCount(written!!))
        val text = String(written, Charsets.ISO_8859_1)
        assertTrue(text.contains("(Page 2 hello)"))
        assertTrue(!text.contains("(Page 1 hello)"))
    }

    @Test
    fun `pdf_pages explains an encrypted pdf instead of pretending`() = runTest {
        workspace.binaries["pdf/locked.pdf"] =
            com.personalaiagent.core.buildPdfFixture(pages = 2, encrypted = true)

        val result = executor.execute(
            call(AgentToolCatalog.PDF_PAGES, """{"path":"pdf/locked.pdf","pages":"1"}"""),
        )

        assertFalse(result.ok)
        assertTrue(result.output, result.output.contains("encrypted"))
    }
}
