package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.AppConstants
import com.personalaiagent.core.PdfMarkdown
import com.personalaiagent.platform.PdfWriter
import com.personalaiagent.core.AppError
import com.personalaiagent.core.PdfPages
import com.personalaiagent.core.PdfPagesException
import com.personalaiagent.core.Outcome
import com.personalaiagent.core.SafPaths
import com.personalaiagent.core.WorkspacePaths
import com.personalaiagent.domain.model.AgentTool
import com.personalaiagent.domain.model.ToolCall
import com.personalaiagent.domain.model.ToolResult
import com.personalaiagent.domain.model.WorkspaceEntry
import com.personalaiagent.domain.repository.DeviceControl
import com.personalaiagent.domain.repository.ImageGeneration
import com.personalaiagent.domain.repository.SettingsRepository
import com.personalaiagent.domain.repository.WorkspaceRepository
import com.personalaiagent.platform.ShellExecutor
import javax.inject.Inject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The tools the agent may call. They all operate inside the user's workspace
 * folder; nothing else on the device is reachable.
 */
object AgentToolCatalog {

    const val LIST_FILES = "list_files"
    const val READ_FILE = "read_file"
    const val WRITE_FILE = "write_file"
    const val APPEND_FILE = "append_file"
    const val CREATE_FOLDER = "create_folder"
    const val DELETE_PATH = "delete_path"
    const val LIST_APPS = "list_apps"
    const val OPEN_APP = "open_app"
    const val WEB_SEARCH = "web_search"
    const val OPEN_URL = "open_url"
    const val GENERATE_IMAGE = "generate_image"
    const val EXPORT_PDF = "export_pdf"
    const val PDF_PAGES = "pdf_pages"

    // Code-agent tools. The old file tools stay accepted; these are the ones the
    // model is told about, because they cover the workflow of a real agent:
    // find → read → change a region → check.
    const val READ = "read"
    const val EDIT = "edit"
    const val PATCH = "patch"
    const val GREP = "grep"
    const val GLOB = "glob"
    const val SHELL = "shell"
    const val DIAGNOSTICS = "diagnostics"
    const val QUESTION = "question"
    const val SKILL = "skill"
    const val REMEMBER = "remember"

    // Reading an APK that is sitting in the workspace: what a person checks before
    // touching an unknown app (package, permissions, components, classes).
    const val APK_INFO = "apk_info"
    const val APK_FILES = "apk_files"
    const val APK_SEARCH = "apk_search"
    const val APK_CLASS = "apk_class"
    const val APK_RESOURCES = "apk_resources"
    const val APK_PATCH = "apk_patch"
    const val APK_SIGN = "apk_sign"
    const val APK_INSTALL = "apk_install"
    const val APK_SMALI = "apk_smali"

    val tools: List<AgentTool> = listOf(
        AgentTool(
            name = LIST_FILES,
            description = "List the files and folders inside the user's workspace. " +
                "Use \"\" for the workspace root or a relative folder such as \"documents\".",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative folder path, empty for the root"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = READ_FILE,
            description = "Read a UTF-8 text file from the workspace. Returns the content, " +
                "or an error when the file does not exist.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative file path"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = WRITE_FILE,
            description = "Create a text file in the workspace or overwrite an existing one. " +
                "Parent folders are created automatically.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative file path"},
                  "content":{"type":"string","description":"Full file content to write"}
                },"required":["path","content"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APPEND_FILE,
            description = "Append text to a file in the workspace, creating it if missing.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative file path"},
                  "content":{"type":"string","description":"Text to append"}
                },"required":["path","content"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = CREATE_FOLDER,
            description = "Create a folder (and any missing parents) in the workspace.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative folder path"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = GENERATE_IMAGE,
            description = "Create a picture from a text prompt with an image-capable model and " +
                "save it into the workspace. Use it when the user asks for an image to be drawn.",
            parametersJson = """
                {"type":"object","properties":{
                  "prompt":{"type":"string","description":"Detailed description of the image"},
                  "file_name":{"type":"string","description":"Optional file name, e.g. cat.png"},
                  "size":{"type":"string","description":"1024x1024, 1024x1536 or 1536x1024","default":"1024x1024"}
                },"required":["prompt"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = EXPORT_PDF,
            description = "Turn text into a real, shareable PDF and save it in the workspace. " +
                "Use it whenever the user asks for PDF, a printable report, a CV or a document " +
                "to send. Light markdown is understood (# headings, - bullets, 1. numbers, " +
                "```code```, --- rules) and Arabic and English both render correctly, right to " +
                "left. Pass \"content\" directly, or \"source_path\" to convert a text file that is " +
                "already in the workspace.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Where to save it, e.g. reports/week.pdf"},
                  "content":{"type":"string","description":"The text to render"},
                  "source_path":{"type":"string","description":"Or a workspace text file to convert"},
                  "title":{"type":"string","description":"Optional title printed at the top"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = PDF_PAGES,
            description = "Cut pages out of a PDF, or merge a second PDF into the cut, and save a " +
                "new file. Pages stay pages: text is still selectable and searchable, fonts and " +
                "images come along, and compressed streams are copied as they are. Ranges are " +
                "\"1-3, 5\" or \"even\" / \"odd\". Encrypted PDFs are refused — say so instead of " +
                "inventing pages.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Workspace path of the PDF to cut"},
                  "pages":{"type":"string","description":"Pages to keep: 1-3, 5, even, odd"},
                  "out":{"type":"string","description":"Where to save it (default: <name>-cut.pdf)"},
                  "merge":{"type":"string","description":"Optional second PDF; all of its pages are appended"}
                },"required":["path","pages"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = LIST_APPS,
            description = "List the apps installed on the phone that can be opened by name.",
            parametersJson = """{"type":"object","properties":{}}""",
        ),
        AgentTool(
            name = OPEN_APP,
            description = "Open an app on the phone by its name or package, e.g. \"WhatsApp\".",
            parametersJson = """
                {"type":"object","properties":{
                  "app":{"type":"string","description":"App name or package name"}
                },"required":["app"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = WEB_SEARCH,
            description = "Search the web on the user's device, e.g. searching inside the " +
                "browser for a query the user asked about.",
            parametersJson = """
                {"type":"object","properties":{
                  "query":{"type":"string","description":"Search terms"}
                },"required":["query"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = OPEN_URL,
            description = "Open a web link in the phone's browser.",
            parametersJson = """
                {"type":"object","properties":{
                  "url":{"type":"string","description":"http or https address"}
                },"required":["url"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = READ,
            description = "Read a text file with line numbers. Page a long file with " +
                "offset (first line, 1-based) and limit (number of lines, default 400).",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative file path"},
                  "offset":{"type":"integer","description":"First line to show, 1-based"},
                  "limit":{"type":"integer","description":"How many lines, default 400"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = EDIT,
            description = "Replace one exact piece of text inside a file. old_string must " +
                "appear exactly once (or set replace_all). Read the file first.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative file path"},
                  "old_string":{"type":"string","description":"Exact text to replace, including indentation"},
                  "new_string":{"type":"string","description":"Replacement text"},
                  "replace_all":{"type":"boolean","description":"Replace every occurrence instead of one"}
                },"required":["path","old_string","new_string"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = PATCH,
            description = "Apply several exact replacements to one file at once, all or " +
                "nothing. Use it for a change that touches more than one place.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative file path"},
                  "edits":{"type":"array","description":"Ordered list of replacements","items":{
                    "type":"object","properties":{
                      "old_string":{"type":"string"},
                      "new_string":{"type":"string"}
                    },"required":["old_string","new_string"]}}
                },"required":["path","edits"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = GREP,
            description = "Search file contents in the workspace (regular expression). " +
                "Returns file:line:text. Filter with glob, e.g. \"**/*.kt\".",
            parametersJson = """
                {"type":"object","properties":{
                  "pattern":{"type":"string","description":"Regular expression"},
                  "path":{"type":"string","description":"Folder to search, empty for the whole workspace"},
                  "glob":{"type":"string","description":"Only search files matching this pattern"},
                  "max_results":{"type":"integer","description":"Default 60"}
                },"required":["pattern"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = GLOB,
            description = "Find files by name pattern, e.g. \"**/*.kt\" or \"notes/*.md\". " +
                "Returns paths, newest first.",
            parametersJson = """
                {"type":"object","properties":{
                  "pattern":{"type":"string","description":"Glob pattern"},
                  "path":{"type":"string","description":"Folder to start from, empty for the workspace root"}
                },"required":["pattern"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = SHELL,
            description = "Run a real shell command on the phone (Android sh: ls, cat, grep, " +
                "sed, find, wc, head, tail, cp, mv, mkdir, rm, du, sort, uniq…). It runs inside " +
                "the workspace folder when that folder is on this device's storage. There is no " +
                "python and no root.",
            parametersJson = """
                {"type":"object","properties":{
                  "command":{"type":"string","description":"Shell command line"},
                  "timeout_seconds":{"type":"integer","description":"Default 20, max 60"}
                },"required":["command"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = DIAGNOSTICS,
            description = "Check a file for structural problems before telling the user it is " +
                "done: JSON validity, unbalanced brackets or XML tags, unterminated strings, " +
                "duplicate string resources. Not a compiler.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative file path"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = QUESTION,
            description = "Ask the user a question and wait for the answer. Use it only when " +
                "the request cannot be completed correctly without a decision (a path, a " +
                "choice between two options). Never use it to confirm something obvious.",
            parametersJson = """
                {"type":"object","properties":{
                  "question":{"type":"string","description":"One clear question"},
                  "options":{"type":"array","items":{"type":"string"},"description":"Up to 4 suggested answers"}
                },"required":["question"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = SKILL,
            description = "Load one of the installed skills, or list them. Call it with no " +
                "name to see what is available, then with the name to read its instructions.",
            parametersJson = """
                {"type":"object","properties":{
                  "name":{"type":"string","description":"Skill name, e.g. code-review"}
                }}
            """.trimIndent(),
        ),

        AgentTool(
            name = APK_INFO,
            description = "Read an APK file in the workspace and report what it declares: package, " +
                "version, min/target SDK, permissions, activities, services, receivers, providers, " +
                "native ABIs, dex count and whether it is signed. Reading only — no decompiling.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative path of the .apk file"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APK_FILES,
            description = "List the entries inside an APK (zip), with sizes, optionally only those " +
                "starting with a prefix such as lib/ or res/.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative path of the .apk file"},
                  "prefix":{"type":"string","description":"Optional entry prefix to filter by"},
                  "limit":{"type":"integer","description":"How many entries to list (default 80)"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APK_SEARCH,
            description = "Search the text inside an APK (class names, resource strings, URLs) for a " +
                "word and return the matching lines. Case-insensitive.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative path of the .apk file"},
                  "query":{"type":"string","description":"Text to look for"},
                  "limit":{"type":"integer","description":"Maximum matches (default 40)"}
                },"required":["path","query"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APK_CLASS,
            description = "Summarise one class inside an APK: its superclass, fields and method " +
                "signatures (read from the dex class table). Give a dotted name, a descriptor or a " +
                "fragment; the first match is returned.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative path of the .apk file"},
                  "class":{"type":"string","description":"Class name, e.g. com.example.MainActivity"}
                },"required":["path","class"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APK_RESOURCES,
            description = "List resources from an APK's resources.arsc (id, type/name, value) or " +
                "look some up: what @string/app_name or the theme actually resolves to.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative path of the .apk file"},
                  "query":{"type":"string","description":"Optional name/type/value filter"},
                  "limit":{"type":"integer","description":"Maximum entries (default 60)"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APK_PATCH,
            description = "Edit an APK: replace a text value in resources.arsc, repack the zip and " +
                "write a new .apk into the workspace. The result is unsigned — call apk_sign next. " +
                "This changes resources, not code.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"APK to read"},
                  "out":{"type":"string","description":"Where to write the new .apk"},
                  "from":{"type":"string","description":"Existing text to replace (exact)"},
                  "to":{"type":"string","description":"New text"}
                },"required":["path","out","from","to"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APK_SIGN,
            description = "Sign an APK with a fresh RSA key (JAR v1 plus APK Signature Scheme v2/v3) and " +
                "write the signed file into the workspace. Reports the certificate fingerprint.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"APK to sign"},
                  "out":{"type":"string","description":"Where to write the signed .apk"}
                },"required":["path","out"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APK_INSTALL,
            description = "Hand a signed APK to the system installer. The person still sees the " +
                "package name and permissions and presses install; nothing is installed silently.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Signed .apk in the workspace"}
                },"required":["path"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = APK_SMALI,
            description = "Disassemble one class of an APK to smali: .class/.super/.field/.method " +
                "with one instruction per line, exactly as baksmali prints it. Read-only — this " +
                "build has no assembler, so smali cannot be turned back into dex.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative path of the .apk file"},
                  "class":{"type":"string","description":"Class name, descriptor, or a fragment"},
                  "limit":{"type":"integer","description":"Maximum instructions (default 800)"}
                },"required":["path","class"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = REMEMBER,
            description = "Save a durable rule or preference into AURA.md in the workspace, so " +
                "every future conversation follows it. Use it when the user states a lasting " +
                "preference (language, naming, a folder that must not be touched), not for " +
                "one-off facts about the current task.",
            parametersJson = """
                {"type":"object","properties":{
                  "note":{"type":"string","description":"One short rule, in the user's own words"}
                },"required":["note"]}
            """.trimIndent(),
        ),
        AgentTool(
            name = DELETE_PATH,
            description = "Delete a file or an empty folder from the workspace. " +
                "Only use it when the user explicitly asks to delete something.",
            parametersJson = """
                {"type":"object","properties":{
                  "path":{"type":"string","description":"Relative path to delete"}
                },"required":["path"]}
            """.trimIndent(),
        ),
    )

    /** System prompt fragment that explains the workspace to the model. */
    fun systemPrompt(workspaceName: String, skills: List<String> = emptyList()): String = """
        You are an on-device agent running inside an Android app. The user's phone is
        your workspace: the folder "$workspaceName" is open to you through tools.

        Rules:
        - Use the file tools to actually perform file work. Never claim a file was
          created, read or edited unless the tool result confirms it.
        - Work like an engineer: find with glob/grep, read before changing, change
          with edit/patch (never rewrite a whole file for a small fix), then run
          diagnostics on what you changed and report the result.
        - shell runs a real Android shell inside the workspace folder. Use it for
          listing, counting and quick checks; it has no python, no compiler and no root.
        - Paths are relative to the workspace root. Do not use absolute paths or "..".
        - Read a file before rewriting it when the user asks for a change.
        - Prefer small, complete file contents; do not truncate with placeholders.
        - write_file writes any TEXT format: .py, .html, .css, .js, .ts, .kt, .java, .sql,
          .json, .csv, .md, .svg, .xml, .yml/.yaml, .ini, .sh, Dockerfile… Pick the right
          extension and the file is usable as-is; nothing limits you to a list.
        - export_pdf is the only way to make a real PDF (binary): use it for "PDF", a CV,
          a printable report or a document to share. Do not fake a PDF with .html.
        - You cannot build an APK: there is no Android SDK, compiler or Gradle on the phone.
          If the user wants an APK, write the complete project (and a CI workflow that
          builds it) and say plainly that it must be built on a computer or in CI.
        - apk_info / apk_files / apk_search read an APK that is in the workspace: package,
          version, permissions, components, entries, class names, strings. They are read-only:
          you cannot decompile to smali, rebuild, sign or install an APK. Say that plainly
          instead of promising a modification you cannot make.
        - apk_class summarises one class (superclass, fields, method signatures); apk_resources
          reads resources.arsc, so @string/app_name or a theme is shown as its real value.
        - apk_smali disassembles a class to smali (one instruction per line). It is read-only:
          there is no smali assembler here, so you cannot compile smali back into the APK. Do not
          pretend an edit was compiled — say what you can do instead.
        - You can build a new APK from one on the phone: apk_patch replaces a text value in
          resources.arsc and repacks it, apk_sign signs it (v2/v3, fresh key), apk_install opens
          the system installer. What you cannot do: rewrite code (no smali assembly), and you
          must never claim you did. An APK that is already installed cannot be replaced by a
          build signed with a different key — say that instead of letting the install fail.
        - Answer in the language the user writes in.
        - When the task is done, summarise briefly what changed and list the paths.

        Phone actions you may take (use them only when asked):
        - list_apps / open_app: open an installed app by name.
        - web_search / open_url: start a search or open a link on the device.
        - generate_image: draw a picture with an image model and save it in the workspace.
        - question: ask the user and wait for the answer when a decision is missing.
        - skill: load the instructions of one of the installed skills when it fits.
        - remember: save a lasting rule into AURA.md; the rules there are already in your context.
        You can open apps and links, but you cannot tap inside another app's screens.
    """.trimIndent() + if (skills.isEmpty()) {
        ""
    } else {
        "\n\nInstalled skills (call skill with the name to read its instructions " +
            "before doing that kind of work):\n" + skills.joinToString("\n") { "  - $it" }
    }
}

/** Per-run information the tools need (which provider/model to use). */
data class ToolContext(
    val providerId: String? = null,
    val modelId: String? = null,
)

class AgentToolExecutor @Inject constructor(
    private val workspace: WorkspaceRepository,
    private val json: Json,
    private val device: DeviceControl,
    private val imageGeneration: ImageGeneration,
    private val skills: SkillSource,
    private val shell: ShellExecutor,
    private val search: WorkspaceSearch,
    private val questions: QuestionBroker,
    private val settings: SettingsRepository,
    private val changes: ChangeBroker,
    private val checkpoints: CheckpointStore,
    private val projectMemory: ProjectMemory,
    private val pdfWriter: PdfWriter,
) {

    /** Executes one tool call and returns a compact, model-friendly result. */
    suspend fun execute(call: ToolCall, context: ToolContext = ToolContext()): ToolResult {
        val args = parseArguments(call.arguments)
        // One misbehaving tool (a provider that throws instead of returning an
        // Outcome, an OEM ActivityNotFoundException) must cost this tool call, not
        // the whole answer: the model gets the real cause and can adapt.
        val outcome: Outcome<String> = try {
            when (call.name) {
            AgentToolCatalog.LIST_FILES -> withPath(argumentString(args, "path")) { listFiles(it) }
            AgentToolCatalog.READ_FILE -> withPath(argumentString(args, "path")) {
                readFile(
                    path = it,
                    offset = ((args["offset"] as? JsonPrimitive)?.intOrNull ?: 0).coerceAtLeast(0),
                    limit = ((args["limit"] as? JsonPrimitive)?.intOrNull ?: 20_000).coerceIn(1, 120_000),
                )
            }
            AgentToolCatalog.WRITE_FILE -> withPath(argumentString(args, "path")) { safe ->
                writeFile(path = safe, content = argumentString(args, "content"), append = false)
            }
            AgentToolCatalog.APPEND_FILE -> withPath(argumentString(args, "path")) { safe ->
                writeFile(path = safe, content = argumentString(args, "content"), append = true)
            }
            AgentToolCatalog.CREATE_FOLDER -> withPath(argumentString(args, "path")) { createFolder(it) }
            AgentToolCatalog.DELETE_PATH -> withPath(argumentString(args, "path")) { deletePath(it) }
            AgentToolCatalog.READ -> withPath(argumentString(args, "path")) { safe ->
                readLines(
                    path = safe,
                    offset = argumentInt(args, "offset", 1).coerceAtLeast(1),
                    limit = argumentInt(args, "limit", 400).coerceIn(1, 4_000),
                )
            }
            AgentToolCatalog.EDIT -> withPath(argumentString(args, "path")) { safe ->
                editFile(
                    path = safe,
                    oldString = argumentString(args, "old_string"),
                    newString = argumentString(args, "new_string"),
                    replaceAll = argumentBoolean(args, "replace_all"),
                )
            }
            AgentToolCatalog.PATCH -> withPath(argumentString(args, "path")) { safe ->
                patchFile(safe, parseEdits(args))
            }
            AgentToolCatalog.GREP -> grepWorkspace(args)
            AgentToolCatalog.GLOB -> globWorkspace(args)
            AgentToolCatalog.SHELL -> runShell(args)
            AgentToolCatalog.DIAGNOSTICS -> withPath(argumentString(args, "path")) { diagnosticsOf(it) }
            AgentToolCatalog.QUESTION -> askUser(args)
            AgentToolCatalog.SKILL -> loadSkill(args)
            AgentToolCatalog.REMEMBER -> rememberNote(args)
            AgentToolCatalog.APK_INFO -> withPath(argumentString(args, "path")) { apkInfo(it) }
            AgentToolCatalog.APK_FILES -> withPath(argumentString(args, "path")) { safe ->
                apkFiles(
                    path = safe,
                    prefix = argumentString(args, "prefix"),
                    limit = argumentInt(args, "limit", 80).coerceIn(1, 500),
                )
            }
            AgentToolCatalog.APK_PATCH -> withPath(argumentString(args, "path")) { safe ->
                apkPatch(
                    path = safe,
                    out = argumentString(args, "out"),
                    from = argumentString(args, "from"),
                    to = argumentString(args, "to"),
                )
            }
            AgentToolCatalog.APK_SIGN -> withPath(argumentString(args, "path")) { safe ->
                apkSign(path = safe, out = argumentString(args, "out"))
            }
            AgentToolCatalog.APK_INSTALL -> withPath(argumentString(args, "path")) { apkInstall(it) }
            AgentToolCatalog.PDF_PAGES -> pdfPages(args)
            AgentToolCatalog.APK_SMALI -> withPath(argumentString(args, "path")) { safe ->
                apkSmali(
                    path = safe,
                    className = argumentString(args, "class"),
                    limit = argumentInt(args, "limit", 800).coerceIn(1, 5_000),
                )
            }
            AgentToolCatalog.APK_CLASS -> withPath(argumentString(args, "path")) { safe ->
                apkClass(path = safe, className = argumentString(args, "class"))
            }
            AgentToolCatalog.APK_RESOURCES -> withPath(argumentString(args, "path")) { safe ->
                apkResources(
                    path = safe,
                    query = argumentString(args, "query"),
                    limit = argumentInt(args, "limit", 60).coerceIn(1, 400),
                )
            }
            AgentToolCatalog.APK_SEARCH -> withPath(argumentString(args, "path")) { safe ->
                apkSearch(
                    path = safe,
                    query = argumentString(args, "query"),
                    limit = argumentInt(args, "limit", 40).coerceIn(1, 200),
                )
            }
            AgentToolCatalog.LIST_APPS -> listApps()
            AgentToolCatalog.OPEN_APP -> device.openApp(argumentString(args, "app"))
            AgentToolCatalog.WEB_SEARCH -> device.webSearch(argumentString(args, "query"))
            AgentToolCatalog.OPEN_URL -> device.openUrl(argumentString(args, "url"))
            AgentToolCatalog.GENERATE_IMAGE -> generateImage(args, context)
            AgentToolCatalog.EXPORT_PDF -> exportPdf(args)
            else -> Outcome.Failure(com.personalaiagent.core.AppError.InvalidInput("unknown_tool"))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Outcome.Failure(
                AppError.Unknown(
                    error.message?.takeIf { it.isNotBlank() }
                        ?: (error.javaClass.simpleName + " while running " + call.name),
                ),
            )
        }

        return when (outcome) {
            is Outcome.Success -> ToolResult(call.id, call.name, ok = true, output = outcome.value.take(AppConstants.MAX_TOOL_OUTPUT_CHARS))
            is Outcome.Failure -> ToolResult(
                callId = call.id,
                name = call.name,
                ok = false,
                output = "ERROR: ${failureText(outcome.error)}",
            )
        }
    }

    /**
     * Normalises a model-supplied path and refuses anything that would escape the
     * workspace (`..`, control characters, oversized names) before touching storage.
     */
    private suspend fun withPath(raw: String, block: suspend (String) -> Outcome<String>): Outcome<String> {
        val normalized = WorkspacePaths.normalize(raw)
            ?: return Outcome.Failure(AppError.InvalidInput("unsafe_path"))
        return block(normalized)
    }

    private suspend fun listFiles(path: String): Outcome<String> =
        when (val result = workspace.list(path)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                if (result.value.isEmpty()) {
                    Outcome.Success("The folder is empty.")
                } else {
                    val lines = result.value.map { entry -> describe(entry) }
                    Outcome.Success(
                        "Contents of \"${path.ifBlank { "/" }}\" (${result.value.size}):\n" +
                            lines.joinToString("\n"),
                    )
                }
            }
        }

    private suspend fun readFile(path: String, offset: Int, limit: Int): Outcome<String> {
        // Reading an APK/ZIP/image as UTF-8 returns binary noise that burns a round
        // and teaches the model nothing. One sentence is the honest answer.
        binaryReadNote(path)?.let { note -> return Outcome.Success(note) }
        return when (val result = workspace.read(path)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                val file = result.value
                val start = offset.coerceIn(0, file.content.length)
                val end = (start + limit).coerceAtMost(file.content.length)
                buildString {
                    append("File: ${file.path} (${file.size} bytes")
                    if (file.truncated) append(", truncated to ${file.content.length} chars")
                    append(")\n")
                    if (start > 0 || end < file.content.length) {
                        append("Showing characters $start..$end of ${file.content.length}\n")
                    }
                    append("-----\n")
                    append(file.content.substring(start, end))
                    if (end < file.content.length) {
                        append("\n----\n(more content: call read_file with offset=$end)")
                    }
                }.let { Outcome.Success(it) }
            }
        }
    }

    /** A one-line, honest answer for a file that is not text. */
    private fun binaryReadNote(path: String): String? {
        val extension = path.substringAfterLast('.', "").lowercase()
        if (extension !in BINARY_READ_EXTENSIONS) return null
        return "$path is a binary file (.$extension): read_file only returns text. " +
            "Use list_files or glob to inspect it, or tell the user plainly that this file has to be " +
            "opened on a computer."
    }

    /**
     * Cuts or merges PDFs with [PdfPages].
     *
     * The tool never renders pages: the bytes go straight into the page copier, so
     * what comes out is the same document minus the pages the user did not want.
     */
    private suspend fun pdfPages(args: JsonObject): Outcome<String> {
        val path = WorkspacePaths.normalize(argumentString(args, "path"))
            ?: return Outcome.Failure(AppError.InvalidInput("path"))
        val source = when (val read = workspace.readBytes(path)) {
            is Outcome.Failure -> return read
            is Outcome.Success -> read.value
        }
        val mergePath = argumentString(args, "merge").takeIf { it.isNotBlank() }?.let {
            WorkspacePaths.normalize(it) ?: return Outcome.Failure(AppError.InvalidInput("path"))
        }
        val second = mergePath?.let { merge ->
            when (val read = workspace.readBytes(merge)) {
                is Outcome.Failure -> return read
                is Outcome.Success -> read.value
            }
        }
        return try {
            val pageCount = PdfPages.pageCount(source)
            val selection = PdfPages.parseSelection(argumentString(args, "pages"), pageCount)
                ?: return Outcome.Failure(AppError.InvalidInput("pdf_range"))
            val parts = mutableListOf(PdfPages.Part(source, selection))
            if (second != null) {
                parts += PdfPages.Part(second, (1..PdfPages.pageCount(second)).toList())
            }
            val cut = PdfPages.merge(parts)
            val out = WorkspacePaths.normalize(
                argumentString(args, "out").ifBlank { path.substringBeforeLast('.') + "-cut.pdf" },
            ) ?: return Outcome.Failure(AppError.InvalidInput("path"))
            when (val written = workspace.writeBytes(out, cut.bytes, "application/pdf")) {
                is Outcome.Failure -> written
                is Outcome.Success -> Outcome.Success(
                    "Wrote $out: ${cut.pageCount} page(s) from a $pageCount-page file " +
                        "(kept ${PdfPages.formatSelection(selection)}). Text is preserved, not " +
                        "rasterised.",
                )
            }
        } catch (error: PdfPagesException) {
            Outcome.Failure(AppError.InvalidInput(pdfReason(error.reason)))
        }
    }

    private fun pdfReason(reason: String): String = when (reason) {
        "encrypted" -> "pdf_encrypted"
        "not_pdf" -> "not_a_pdf"
        "page_out_of_range", "no_pages" -> "pdf_range"
        "too_large" -> "pdf_too_large"
        else -> "pdf_failed"
    }

    private suspend fun writeFile(path: String, content: String, append: Boolean): Outcome<String> {
        binaryGuard(path)?.let { return it }
        if (content.length > AppConstants.MAX_TOOL_WRITE_CHARS) {
            return Outcome.Failure(AppError.InvalidInput("content_too_large"))
        }
        val before = (workspace.read(path, AppConstants.MAX_EDITOR_BYTES) as? Outcome.Success)
            ?.value?.content
        val next = if (append) (before ?: "") + content else content
        val tool = if (append) AgentToolCatalog.APPEND_FILE else AgentToolCatalog.WRITE_FILE
        if (!changes.request(tool, path, before, next)) return rejected(path)
        return when (val result = workspace.write(path, content, append)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                checkpoints.record(tool, path, before, next)
                Outcome.Success(
                    (if (append) "Appended to " else "Wrote ") + result.value.path +
                        " (${result.value.size} bytes)." + incompleteNote(path, next),
                )
            }
        }
    }

    /**
     * Says out loud when a written source file looks cut in half.
     *
     * A model that runs out of output tokens mid-file writes a file that still
     * saves fine and then fails to compile — the failure surfaces far from its
     * cause. Counting brackets catches the common case immediately, and the note
     * tells the model exactly how to finish the job (append the rest).
     */
    private fun incompleteNote(path: String, content: String): String {
        val extension = path.substringAfterLast('.', "").lowercase()
        if (extension !in CODE_EXTENSIONS) return ""
        val opens = content.count { it == '{' || it == '(' || it == '[' }
        val closes = content.count { it == '}' || it == ')' || it == ']' }
        val quotes = content.count { it == '"' } % 2
        if (opens == closes && quotes == 0) return ""
        val missing = (opens - closes).coerceAtLeast(0)
        return " NOTE: this file looks incomplete ($missing unclosed bracket(s)${if (quotes != 0) ", an odd number of quotes" else ""}). " +
            "Write the rest with append_file instead of rewriting the whole file."
    }

    /**
     * Text tools cannot write a binary file, and a "PDF" that is really UTF-8
     * text is worse than a clear refusal: it opens as garbage. The model gets a
     * sentence telling it the right tool (or the plain truth for an APK).
     */
    private val CODE_EXTENSIONS = setOf(
        "kt", "kts", "java", "js", "ts", "jsx", "tsx", "py", "rb", "go", "rs", "c", "h", "cpp",
        "cs", "php", "swift", "dart", "scala", "json", "xml", "yaml", "yml", "gradle", "html", "css",
    )

    private val BINARY_READ_EXTENSIONS = setOf(
        "apk", "aab", "jar", "aar", "dex", "so", "zip", "gz", "tar", "7z", "rar",
        "pdf", "docx", "xlsx", "pptx", "odt", "png", "jpg", "jpeg", "webp", "gif",
        "heic", "mp3", "mp4", "wav", "m4a", "ttf", "otf", "db", "sqlite",
    )

    private fun binaryGuard(path: String): Outcome<String>? {
        val extension = path.substringAfterLast('.', "").lowercase()
        if (extension.isEmpty()) return null
        val reason = when (extension) {
            "pdf" -> "A .pdf is binary. Use export_pdf (path + content, or source_path) " +
                "to create a real, viewable PDF."
            "apk", "aab", "jar", "aar", "dex", "so" ->
                "A .$extension cannot be produced on the phone: there is no Android SDK, " +
                    "compiler or Gradle here. Write the project sources instead (and a CI " +
                    "workflow if the user wants an APK), then say plainly that it has to be " +
                    "built on a computer or in CI."
            "zip", "gz", "tar", "7z", "rar", "docx", "xlsx", "pptx", "odt",
            "png", "jpg", "jpeg", "webp", "gif", "heic", "mp3", "mp4", "wav", "m4a" -> {
                val hint = if (extension in setOf("png", "jpg", "jpeg", "webp")) {
                    " Use generate_image to draw a picture."
                } else {
                    " That format is not supported on the phone."
                }
                "A .$extension is binary and cannot be written as text." + hint
            }
            else -> null
        } ?: return null
        return Outcome.Failure(com.personalaiagent.core.AppError.Unknown(reason))
    }

    /** The model must know the write was refused, not that it succeeded. */
    private suspend fun rejected(path: String): Outcome<String> = Outcome.Failure(
        AppError.Unknown(
            "The user rejected this change to \"$path\" — the file was NOT modified. " +
                "Do not retry the same edit; ask what to change instead.",
        ),
    )

    private suspend fun createFolder(path: String): Outcome<String> =
        when (val result = workspace.createFolder(path)) {
            is Outcome.Failure -> result
            is Outcome.Success -> Outcome.Success("Created folder ${result.value.path}.")
        }

    private suspend fun deletePath(path: String): Outcome<String> {
        val before = (workspace.read(path, AppConstants.MAX_EDITOR_BYTES) as? Outcome.Success)
            ?.value?.content
        if (!changes.request(AgentToolCatalog.DELETE_PATH, path, before, null)) return rejected(path)
        return when (val result = workspace.delete(path)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                checkpoints.record(AgentToolCatalog.DELETE_PATH, path, before, null)
                Outcome.Success("Deleted $path.")
            }
        }
    }

    // ---------------------------------------------------------- code tools

    /** `read`: line numbers, so the model can quote and edit precisely. */
    private suspend fun readLines(path: String, offset: Int, limit: Int): Outcome<String> =
        when (val result = workspace.read(path, AppConstants.MAX_TOOL_READ_BYTES)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                val file = result.value
                val lines = file.content.split('\n')
                val from = (offset - 1).coerceIn(0, maxOf(lines.size - 1, 0))
                val to = (from + limit).coerceAtMost(lines.size)
                buildString {
                    append("File: ${file.path} · ${lines.size} lines · ${file.size} bytes")
                    if (file.truncated) append(" (read truncated at ${file.content.length} chars)")
                    append('\n')
                    for (index in from until to) {
                        append((index + 1).toString().padStart(5))
                        append("│ ")
                        append(lines[index])
                        append('\n')
                    }
                    if (to < lines.size) {
                        append("… ${lines.size - to} more lines: call read with offset=${to + 1}")
                    }
                }.let { Outcome.Success(it) }
            }
        }

    private suspend fun editFile(
        path: String,
        oldString: String,
        newString: String,
        replaceAll: Boolean,
    ): Outcome<String> {
        if (oldString.isEmpty()) return Outcome.Failure(AppError.InvalidInput("empty_old_string"))
        val file = (workspace.read(path, AppConstants.MAX_EDITOR_BYTES) as? Outcome.Success)?.value
            ?: return Outcome.Failure(AppError.Unknown("not_found: $path"))
        val occurrences = countOccurrences(file.content, oldString)
        if (occurrences == 0) {
            return Outcome.Failure(
                AppError.Unknown(
                    "old_string not found in $path — read the file and copy the exact lines, " +
                        "including indentation",
                ),
            )
        }
        if (occurrences > 1 && !replaceAll) {
            return Outcome.Failure(
                AppError.Unknown(
                    "old_string appears $occurrences times in $path — add more context, or set replace_all",
                ),
            )
        }
        val updated = if (replaceAll) {
            file.content.replace(oldString, newString)
        } else {
            file.content.replaceFirst(oldString, newString)
        }
        if (!changes.request(AgentToolCatalog.EDIT, path, file.content, updated)) return rejected(path)
        return when (val written = workspace.write(path, updated)) {
            is Outcome.Failure -> written
            is Outcome.Success -> {
                checkpoints.record(AgentToolCatalog.EDIT, path, file.content, updated)
                Outcome.Success("Edited ${written.value.path}: $occurrences replacement(s), ${updated.length} chars now.")
            }
        }
    }

    private suspend fun patchFile(path: String, edits: List<Pair<String, String>>): Outcome<String> {
        if (edits.isEmpty()) return Outcome.Failure(AppError.InvalidInput("no_edits"))
        val file = (workspace.read(path, AppConstants.MAX_EDITOR_BYTES) as? Outcome.Success)?.value
            ?: return Outcome.Failure(AppError.Unknown("not_found: $path"))
        var content = file.content
        edits.forEachIndexed { index, (oldString, newString) ->
            if (oldString.isEmpty()) {
                return Outcome.Failure(AppError.Unknown("edit ${index + 1}: old_string is empty"))
            }
            val occurrences = countOccurrences(content, oldString)
            when {
                occurrences == 0 -> return Outcome.Failure(
                    AppError.Unknown("edit ${index + 1}: old_string not found — nothing was changed"),
                )
                occurrences > 1 -> return Outcome.Failure(
                    AppError.Unknown("edit ${index + 1}: old_string appears $occurrences times — nothing was changed"),
                )
                else -> content = content.replaceFirst(oldString, newString)
            }
        }
        if (!changes.request(AgentToolCatalog.PATCH, path, file.content, content)) return rejected(path)
        return when (val written = workspace.write(path, content)) {
            is Outcome.Failure -> written
            is Outcome.Success -> {
                checkpoints.record(AgentToolCatalog.PATCH, path, file.content, content)
                Outcome.Success("Patched ${written.value.path}: ${edits.size} edit(s), ${content.length} chars now.")
            }
        }
    }

    private suspend fun grepWorkspace(args: JsonObject): Outcome<String> {
        val pattern = argumentString(args, "pattern")
        if (pattern.isBlank()) return Outcome.Failure(AppError.InvalidInput("empty_pattern"))
        val folder = WorkspacePaths.normalize(argumentString(args, "path"))
            ?: return Outcome.Failure(AppError.InvalidInput("unsafe_path"))
        val files = search.walk(folder)
        val filtered = argumentString(args, "glob").takeIf { it.isNotBlank() }
            ?.let { pattern2 -> search.glob(pattern2, files) }
            ?: files
        val max = argumentInt(args, "max_results", 60).coerceIn(1, 200)
        val result = search.grep(pattern, filtered, maxHits = max)
        if (result.hits.isEmpty()) {
            return Outcome.Success(
                "No matches for \"$pattern\" in ${result.filesScanned} file(s).",
            )
        }
        return Outcome.Success(
            buildString {
                append("${result.hits.size} match(es) in ${result.filesMatched} file(s):\n")
                result.hits.forEach { hit ->
                    append(hit.path).append(':').append(hit.line).append(": ").append(hit.text).append('\n')
                }
                if (result.truncated) append("(stopped at the limit — narrow the pattern or the folder)")
            }.trim(),
        )
    }

    private suspend fun globWorkspace(args: JsonObject): Outcome<String> {
        val raw = argumentString(args, "pattern")
        if (raw.isBlank()) return Outcome.Failure(AppError.InvalidInput("empty_pattern"))
        val folder = WorkspacePaths.normalize(argumentString(args, "path"))
            ?: return Outcome.Failure(AppError.InvalidInput("unsafe_path"))
        val matches = search.glob(raw, search.walk(folder))
        if (matches.isEmpty()) return Outcome.Success("No files match \"$raw\".")
        return Outcome.Success(
            buildString {
                append("${matches.size} file(s) matching \"$raw\"${if (folder.isNotEmpty()) " in $folder" else ""}:\n")
                matches.take(200).forEach { entry -> append(entry.path).append('\n') }
                if (matches.size > 200) append("… ${matches.size - 200} more")
            }.trim(),
        )
    }

    private suspend fun runShell(args: JsonObject): Outcome<String> {
        val command = argumentString(args, "command")
        if (command.isBlank()) return Outcome.Failure(AppError.InvalidInput("empty_command"))
        com.personalaiagent.platform.ShellPolicy.denyReason(command)?.let { reason ->
            return Outcome.Failure(AppError.InvalidInput(reason))
        }
        val workspaceUri = settings.current().workspaceUri
        val localDir = SafPaths.existingDirectory(workspaceUri)
        val workdir = localDir ?: shell.homeDirectory()
        val timeout = argumentInt(args, "timeout_seconds", 20).coerceIn(1, 60) * 1_000L
        val result = shell.run(command, workdir, timeoutMillis = timeout)
        val header = buildString {
            append("$ ").append(command).append('\n')
            append("(cwd: ").append(result.workdir).append(", exit ").append(result.exitCode).append(")\n")
            if (localDir == null) {
                append(
                    "(note: the workspace folder is not on this phone's storage, so the command ran " +
                        "in the app's private home folder; use glob/grep/read for workspace files)\n",
                )
            }
        }
        return Outcome.Success(header + result.output)
    }

    private suspend fun diagnosticsOf(path: String): Outcome<String> =
        when (val result = workspace.read(path, AppConstants.MAX_EDITOR_BYTES)) {
            is Outcome.Failure -> result
            is Outcome.Success -> Outcome.Success(
                Diagnostics.check(path, result.value.content).render(),
            )
        }

    /** `remember`: append a lasting rule to AURA.md. */
    private suspend fun rememberNote(args: JsonObject): Outcome<String> {
        val note = argumentString(args, "note").trim()
        if (note.isBlank()) return Outcome.Failure(AppError.InvalidInput("empty_note"))
        // `null` means the file is new, so undoing the note deletes it.
        val before = if (projectMemory.exists()) projectMemory.read() else null
        return when (val saved = projectMemory.append(note)) {
            is Outcome.Failure -> saved
            is Outcome.Success -> {
                // Rules are text in the workspace, so they belong in the undo log too.
                checkpoints.record(
                    AgentToolCatalog.REMEMBER,
                    ProjectMemory.FILE_NAME,
                    before,
                    projectMemory.read(),
                )
                Outcome.Success(
                    "Saved to ${ProjectMemory.FILE_NAME}; it applies to every conversation from now on.",
                )
            }
        }
    }

    private suspend fun askUser(args: JsonObject): Outcome<String> {
        val question = argumentString(args, "question")
        if (question.isBlank()) return Outcome.Failure(AppError.InvalidInput("empty_question"))
        val options = (args["options"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        val answer = questions.ask(question, options)
        return Outcome.Success("The user answered: $answer")
    }

    private fun loadSkill(args: JsonObject): Outcome<String> {
        val all = skills.all()
        if (all.isEmpty()) return Outcome.Success("No skills are installed.")
        val requested = argumentString(args, "name")
        if (requested.isBlank()) {
            return Outcome.Success(
                "Installed skills (call skill with the name to load one):\n" +
                    all.joinToString("\n") { "- ${it.name}: ${it.description}" },
            )
        }
        val skill = skills.byName(requested)
            ?: return Outcome.Failure(
                AppError.Unknown(
                    "unknown skill \"$requested\" — available: " + all.joinToString { it.name },
                ),
            )
        return Outcome.Success("# Skill: ${skill.name}\n${skill.body}")
    }

    private fun countOccurrences(haystack: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    private fun parseEdits(args: JsonObject): List<Pair<String, String>> =
        (args["edits"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { element ->
                val object0 = element as? JsonObject ?: return@mapNotNull null
                val old = (object0["old_string"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val new = (object0["new_string"] as? JsonPrimitive)?.contentOrNull ?: ""
                old to new
            }
            .orEmpty()

    private fun argumentInt(args: JsonObject, key: String, fallback: Int): Int =
        (args[key] as? JsonPrimitive)?.intOrNull ?: fallback

    private fun argumentBoolean(args: JsonObject, key: String): Boolean =
        (args[key] as? JsonPrimitive)?.let { it.contentOrNull.equals("true", ignoreCase = true) } ?: false

    private suspend fun listApps(): Outcome<String> {
        val apps = device.launchableApps()
        return if (apps.isEmpty()) {
            Outcome.Success("No launchable apps are visible to the app.")
        } else {
            Outcome.Success(
                "Installed apps (${apps.size}):\n" + apps.joinToString("\n") { "- ${it.label} (${it.packageName})" },
            )
        }
    }

    private suspend fun generateImage(args: JsonObject, context: ToolContext): Outcome<String> {
        val generator = imageGeneration
        val prompt = argumentString(args, "prompt")
        if (prompt.isBlank()) return Outcome.Failure(AppError.InvalidInput("prompt"))
        val provider = context.providerId ?: return Outcome.Failure(AppError.NoProvider)
        val model = context.modelId ?: return Outcome.Failure(AppError.NoModel)
        val size = argumentString(args, "size").ifBlank { "1024x1024" }
        val name = argumentString(args, "file_name").ifBlank { "image-${System.currentTimeMillis()}.png" }

        return when (val result = generator.generate(provider, model, prompt, size)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                val extension = if (result.value.mimeType == "image/jpeg") "jpg" else "png"
                val fileName = if (name.contains('.')) name else "$name.$extension"
                val path = WorkspacePaths.join("generated", fileName)
                    ?: return Outcome.Failure(AppError.InvalidInput("name"))
                when (val saved = workspace.writeBytes(path, result.value.bytes, result.value.mimeType)) {
                    is Outcome.Failure -> saved
                    is Outcome.Success -> Outcome.Success(
                        "Generated an image and saved it to ${saved.value.path} (${saved.value.size} bytes).",
                    )
                }
            }
        }
    }


    /**
     * PDF is binary, so it cannot go through `write_file`: the text is rendered
     * here and only the bytes are written. The approval step still shows the
     * exact text that becomes the document.
     */
    private suspend fun exportPdf(args: JsonObject): Outcome<String> {
        val requested = argumentString(args, "path").ifBlank { "document.pdf" }
        val withExtension = if (requested.endsWith(".pdf", ignoreCase = true)) requested else "$requested.pdf"
        val path = WorkspacePaths.normalize(withExtension)
            ?.takeIf { it.isNotEmpty() && WorkspacePaths.isSafeName(WorkspacePaths.nameOf(it)) }
            ?: return Outcome.Failure(com.personalaiagent.core.AppError.InvalidInput("path"))

        val sourcePath = argumentString(args, "source_path")
        val content = if (sourcePath.isNotBlank()) {
            when (val read = workspace.read(sourcePath, AppConstants.MAX_EDITOR_BYTES)) {
                is Outcome.Failure -> return read
                is Outcome.Success -> read.value.content
            }
        } else {
            argumentString(args, "content")
        }
        if (content.isBlank()) {
            return Outcome.Failure(com.personalaiagent.core.AppError.InvalidInput("content"))
        }

        val title = argumentString(args, "title").ifBlank {
            WorkspacePaths.nameOf(path).removeSuffix(".pdf").replace('-', ' ').replace('_', ' ')
        }
        if (!changes.request(AgentToolCatalog.EXPORT_PDF, path, null, content)) return rejected(path)

        return try {
            val pdf = pdfWriter.render(title, PdfMarkdown.parse(content))
            when (val saved = workspace.writeBytes(path, pdf.bytes, "application/pdf")) {
                is Outcome.Failure -> saved
                is Outcome.Success -> Outcome.Success(
                    "Wrote ${saved.value.path} — a real PDF, ${pdf.pages} page(s), " +
                        "${pdf.bytes.size} bytes. It opens in any PDF viewer.",
                )
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Outcome.Failure(com.personalaiagent.core.AppError.Unknown("pdf_failed: ${error.message}"))
        }
    }

    private fun describe(entry: WorkspaceEntry): String = buildString {
        append(if (entry.isDirectory) "[dir] " else "[file] ")
        append(entry.path)
        if (!entry.isDirectory) append(" (${entry.size} bytes)")
    }

    // ------------------------------------------------------------------ APKs

    /**
     * Reads an APK from the workspace as bytes and reports what it declares.
     *
     * The tools are read-only on purpose: they answer "what is this app", which is
     * the question a person asks before editing anything, and they cannot change a
     * file, install anything or run another app's code. Decompiling, rebuilding and
     * signing need a whole toolchain and a different security model, so the honest
     * answer to "modify this APK" stays: not on the phone, in a build pipeline.
     */
    private suspend fun apkInfo(path: String): Outcome<String> {
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        return when (val snapshot = ApkInspector.inspect(bytes)) {
            is Outcome.Failure -> snapshot
            is Outcome.Success -> Outcome.Success(renderApk(snapshot.value))
        }
    }

    private suspend fun apkFiles(path: String, prefix: String, limit: Int): Outcome<String> {
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        return when (val snapshot = ApkInspector.inspect(bytes)) {
            is Outcome.Failure -> snapshot
            is Outcome.Success -> {
                val matching = snapshot.value.entries.filter { it.name.startsWith(prefix) }
                Outcome.Success(
                    buildString {
                        append(matching.size).append(" entries")
                        if (prefix.isNotBlank()) append(" starting with ").append(prefix)
                        append(" (showing ").append(minOf(limit, matching.size)).append("):\n")
                        matching.take(limit).forEach { entry ->
                            append(entry.name).append("  ").append(entry.bytes).append(" bytes\n")
                        }
                    }.trimEnd(),
                )
            }
        }
    }

    private suspend fun apkSearch(path: String, query: String, limit: Int): Outcome<String> {
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        return when (val hits = ApkInspector.search(bytes, query, limit)) {
            is Outcome.Failure -> hits
            is Outcome.Success -> if (hits.value.isEmpty()) {
                Outcome.Success("No match for \"$query\" inside this APK.")
            } else {
                Outcome.Success(hits.value.joinToString("\n"))
            }
        }
    }

    private suspend fun apkClass(path: String, className: String): Outcome<String> {
        if (className.isBlank()) return Outcome.Failure(AppError.InvalidInput("class"))
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        return when (val found = ApkInspector.findClass(bytes, className)) {
            is Outcome.Failure -> found
            is Outcome.Success -> {
                val type = found.value
                Outcome.Success(
                    buildString {
                        append(type.name)
                        type.superName?.let { append(" extends ").append(it) }
                        if (type.isInterface) append(" (interface)")
                        append('\n')
                        if (type.fields.isEmpty()) {
                            append("fields: none\n")
                        } else {
                            append("fields (").append(type.fields.size).append("): ")
                            append(type.fields.joinToString(", ") { field -> "${field.type} ${field.name}" })
                            append('\n')
                        }
                        if (type.methods.isEmpty()) {
                            append("methods: none")
                        } else {
                            append("methods (").append(type.methods.size).append("):\n")
                            type.methods.forEach { method -> append("  ").append(method.signature).append('\n') }
                        }
                    }.trimEnd(),
                )
            }
        }
    }

    private suspend fun apkResources(path: String, query: String, limit: Int): Outcome<String> {
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        return when (val table = ApkResources.table(bytes)) {
            is Outcome.Failure -> table
            is Outcome.Success -> {
                val matches = table.value.search(query, limit)
                if (matches.isEmpty()) {
                    Outcome.Success(
                        if (query.isBlank()) "This APK has no resources.arsc entries."
                        else "No resource matches \"$query\" (the APK has ${table.value.size}).",
                    )
                } else {
                    Outcome.Success(
                        buildString {
                            append(matches.size).append(" of ").append(table.value.size)
                            append(" resources")
                            if (query.isNotBlank()) append(" matching \"").append(query).append('"')
                            append(":\n")
                            matches.forEach { resource ->
                                append(resource.id).append(' ').append(resource.label)
                                resource.value?.let { append(" = ").append(it) }
                                append('\n')
                            }
                        }.trimEnd(),
                    )
                }
            }
        }
    }

    /** The APK facts as text the model can reason about, not a data dump. */
    /** Disassembles one class to smali text (reading, not assembling). */
    private suspend fun apkSmali(path: String, className: String, limit: Int): Outcome<String> {
        if (className.isBlank()) return Outcome.Failure(AppError.InvalidInput("class"))
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        return SmaliDisassembler.apkClassSmali(bytes, className, limit)
    }

    // ------------------------------------------------------- building a new APK

    /**
     * Produces a new APK: one text value replaced in `resources.arsc`, the zip
     * repacked, the old signature dropped.
     *
     * What it changes is stated in the tool description and in the result: resource
     * text, not code. Saying "patched the app" for a text swap would be the kind of
     * claim this project does not make.
     */
    private suspend fun apkPatch(path: String, out: String, from: String, to: String): Outcome<String> {
        if (from.isBlank()) return Outcome.Failure(AppError.InvalidInput("from"))
        if (out.isBlank()) return Outcome.Failure(AppError.InvalidInput("path"))
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        val archive = when (val opened = ApkArchiveReader.read(bytes)) {
            is Outcome.Failure -> return Outcome.Failure(opened.error)
            is Outcome.Success -> opened.value
        }
        val table = archive.get("resources.arsc")
            ?: return Outcome.Failure(AppError.InvalidInput("no_resources"))
        val patched = when (val result = ResourcePatcher.replaceValue(table, from, to)) {
            is Outcome.Failure -> return Outcome.Failure(result.error)
            is Outcome.Success -> result.value
        }
        val rebuilt = archive
            .replace("resources.arsc", patched)
            .withoutOldSignature()
            .toBytes()
        val written = workspace.writeBytes(out, rebuilt, "application/vnd.android.package-archive")
        if (written is Outcome.Failure) return written
        return Outcome.Success(
            buildString {
                append("Wrote ").append(out).append(" · ").append(humanSize(rebuilt.size.toLong()))
                append(" · ").append(archive.entries.size).append(" entries\n")
                append("Changed: \"").append(from).append("\" → \"").append(to).append("\" ")
                append("in resources.arsc\n")
                append("Unsigned (the old signature was removed). Call apk_sign on ").append(out)
                append(" to make it installable.")
            },
        )
    }

    /** Signs an APK with a fresh key and says so plainly, fingerprint included. */
    private suspend fun apkSign(path: String, out: String): Outcome<String> {
        if (out.isBlank()) return Outcome.Failure(AppError.InvalidInput("path"))
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        val archive = when (val opened = ApkArchiveReader.read(bytes)) {
            is Outcome.Failure -> return Outcome.Failure(opened.error)
            is Outcome.Success -> opened.value
        }
        val key = when (val created = SigningKeys.create()) {
            is Outcome.Failure -> return Outcome.Failure(created.error)
            is Outcome.Success -> created.value
        }
        val unsigned = archive.withoutOldSignature().toBytes()
        val signed = when (val result = ApkSignerTool.sign(unsigned, key)) {
            is Outcome.Failure -> return Outcome.Failure(result.error)
            is Outcome.Success -> result.value
        }
        val written = workspace.writeBytes(out, signed, "application/vnd.android.package-archive")
        if (written is Outcome.Failure) return written
        val verification = ApkSignerTool.verifyReport(signed)
        return Outcome.Success(
            buildString {
                append("Signed ").append(out).append(" · ").append(humanSize(signed.size.toLong()))
                append(" · v1+v2+v3 · ").append(
                    if (verification == "verified") "signature verified" else "signature NOT verified ($verification)",
                )
                append('\n')
                append("certificate: CN=").append(key.alias).append(" · SHA-256 ").append(key.fingerprint)
                append('\n')
                append("This is a fresh key: the result is a *different* app identity, so it installs ")
                append("next to the original, not as an update of it.")
            },
        )
    }

    /** Opens the platform installer; a silent install is deliberately not possible. */
    private suspend fun apkInstall(path: String): Outcome<String> {
        val bytes = when (val read = workspace.readBytes(path, AppConstants.MAX_APK_BYTES)) {
            is Outcome.Failure -> return Outcome.Failure(read.error)
            is Outcome.Success -> read.value
        }
        if (!ApkSignerTool.verify(bytes)) return Outcome.Failure(AppError.InvalidInput("not_signed"))
        return device.installApk(bytes, path.substringAfterLast('/'))
    }

    private fun ApkSnapshot.resolved(reference: String?): String? {
        if (reference.isNullOrBlank()) return null
        val entry = resources?.resolve(reference) ?: return reference
        val value = entry.value ?: return entry.label
        return "$value (${entry.label})"
    }

    private fun renderApk(apk: ApkSnapshot): String = buildString {
        append("APK: ").append(humanSize(apk.totalBytes))
        append(" · ").append(apk.entries.size).append(" entries")
        append(" · ").append(apk.dexCount).append(" dex")
        append(" · ").append(if (apk.signed) "signed" else "no signature found").append('\n')
        val manifest = apk.manifest
        if (manifest == null) {
            append("AndroidManifest.xml could not be read (the file may not be an APK).\n")
        } else {
            append("package: ").append(manifest.packageName).append('\n')
            append("version: ").append(manifest.versionName ?: "?").append(" (")
                .append(manifest.versionCode ?: "?").append(")\n")
            append("sdk: ").append(manifest.minSdk ?: "?").append(" → ")
                .append(manifest.targetSdk ?: "?").append('\n')
            with(apk) { resolved(manifest.label) }?.let { append("label: ").append(it).append('\n') }
            with(apk) { resolved(manifest.theme) }?.let { append("theme: ").append(it).append('\n') }
            with(apk) { resolved(manifest.icon) }?.let { append("icon: ").append(it).append('\n') }
            append("permissions (").append(manifest.permissions.size).append("): ")
            append(manifest.permissions.take(20).joinToString(", ").ifBlank { "none" })
            if (manifest.permissions.size > 20) append(", …")
            append('\n')
            appendList("activities", manifest.activities)
            appendList("services", manifest.services)
            appendList("receivers", manifest.receivers)
            appendList("providers", manifest.providers)
        }
        apk.resources?.let { append("resources: ").append(it.size).append('\n') }
        if (apk.abis.isNotEmpty()) append("native ABIs: ").append(apk.abis.joinToString(", ")).append('\n')
        append("classes: ").append(apk.classes.size)
        append(" (use apk_search to find one by name)")
    }

    private fun StringBuilder.appendList(label: String, values: List<String>) {
        if (values.isEmpty()) return
        append(label).append(" (").append(values.size).append("): ")
        append(values.take(8).joinToString(", "))
        if (values.size > 8) append(", …")
        append('\n')
    }

    private fun humanSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes bytes"
    }

    /**
     * A failed tool call has to tell the model *what to change*, not just that it
     * failed.
     *
     * Every `InvalidInput` used to be printed as "Invalid path (…)", so a shell
     * call with an empty `command` came back as "Invalid path (empty command)" —
     * a lie that sends the model looking for a path problem it does not have. In
     * a real run that is a wasted step per retry, and with a small budget the run
     * ends in "the agent reached the maximum number of steps".
     */
    private fun failureText(error: com.personalaiagent.core.AppError): String = when (error) {
        com.personalaiagent.core.AppError.NoWorkspace ->
            "No workspace folder is connected. Ask the user to pick one in Settings > Workspace."
        is com.personalaiagent.core.AppError.InvalidInput -> when (error.reason) {
            "empty_command" ->
                "The `command` argument was empty. Pass the shell command to run, " +
                    "for example {\"command\":\"ls -la\"}."
            "empty_pattern" ->
                "The search argument was empty. Pass a glob such as `*.kt`, or the text to search for."
            "empty_old_string" -> "`old_string` was empty. Pass the exact text you want to replace."
            "no_edits" -> "No edits were passed. Provide at least one {old_string, new_string} pair."
            "empty_note" -> "The note was empty. Pass the rule text to remember."
            "empty_question" -> "The question was empty. Pass the question to ask the user."
            "unsafe_path" ->
                "That path points outside the workspace. Use a relative path inside it, with no `..`."
            "path" -> "The `path` argument was empty. Pass a relative path inside the workspace."
            "content" -> "The `content` argument was empty. Pass the file contents."
            "prompt" -> "The `prompt` argument was empty. Pass what the image should show."
            "name" -> "The `name` argument was empty. Pass the app name."
            "unknown_tool" -> "There is no such tool. Use one of the tools listed in your instructions."
            "not_an_apk" ->
                "That file is not an APK: it does not start like one. Point the tool at an .apk file."
            "apk_unreadable" ->
                "The APK could not be read — it may be truncated or not a zip at all."
            "query" -> "The search text was empty. Pass the word or URL to look for."
            "class" -> "No class name was given. Pass a name such as com.example.MainActivity."
            "class_not_found" ->
                "No such class in this APK. Use apk_search to find the right name first."
            "no_resources" ->
                "This APK has no resources.arsc (it may be a library or an obfuscated stub)."
            "from" -> "No text was given to replace. Pass the exact text from apk_resources."
            "value_not_found" ->
                "No resource in this APK has that exact text. Use apk_resources to see the real values."
            "styled_pool_unsupported" ->
                "This APK's string pool carries style spans; rewriting it would lose formatting, " +
                    "so the edit was refused."
            "patch_invalid" -> "The edited resource table would not parse, so nothing was written."
            "apk_too_large" -> "That APK is too large to rewrite on the phone (over 128 MB unpacked)."
            "not_signed" -> "That APK is not signed, so the installer would reject it. Run apk_sign first."
            "sign_failed" -> "Signing failed. The APK may be corrupt or use an unsupported compression."
            "key_failed" -> "Could not create the signing key on this device."
            "install_failed" -> "The system installer could not be opened."
            "pdf_encrypted" ->
                "That PDF is encrypted, so its pages cannot be copied. Ask the user for an " +
                    "unlocked copy instead of pretending the cut worked."
            "not_a_pdf" -> "That file is not a readable PDF."
            "pdf_range" -> "That page range is outside the file, or empty. Re-read the page count."
            "pdf_too_large" -> "That PDF is larger than 25 MB, more than one cut can carry."
            "pdf_failed" -> "That PDF could not be read; it may be damaged."
            "content_too_large" ->
                "That content is larger than one write may carry. Split the file: write the first " +
                    "part, then append the rest with append_file."
            "not_a_dex" -> "That file has no readable dex inside it."
            "dex_unreadable" -> "The dex inside this APK could not be decoded."
            // Policy refusals arrive as full sentences ("refusing to delete from the
            // filesystem root"); anything else is an argument we do not recognise.
            else -> if (error.reason.contains(' ')) {
                "Refused: ${error.reason}."
            } else {
                "Invalid argument (`${error.reason}`)."
            }
        }
        is com.personalaiagent.core.AppError.Unknown ->
            if (error.message == "not_found") "Path not found." else (error.message ?: "Unknown error.")
        else -> "Operation failed."
    }

    private fun parseArguments(raw: String): JsonObject = try {
        json.parseToJsonElement(raw.ifBlank { "{}" }) as? JsonObject ?: JsonObject(emptyMap())
    } catch (e: Exception) {
        JsonObject(emptyMap())
    }

    private fun argumentString(args: JsonObject, key: String): String =
        (args[key] as? JsonPrimitive)?.contentOrNull ?: ""

    @Suppress("unused")
    private fun argumentInt(args: JsonObject, key: String): Int? =
        (args[key] as? JsonPrimitive)?.intOrNull

    @Suppress("unused")
    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.jsonPrimitive?.contentOrNull
}
