# AURA — أورا

**AURA** is a native Android app (Kotlin + Jetpack Compose + Material 3) with the calm of an
old museum: sand, parchment, ink and one gold. It talks to the AI
providers **you** configure. Conversations, providers and logs stay in a local
database; API keys are encrypted with the Android Keystore and never leave the
device. There is no first-party server, no account, no analytics.

<p align="center">
  <em>Nine screens, a pyramid mark, a live “what is the agent doing” panel, and a real test suite.</em><br/>
  <a href="https://github.com/123amramr123amr-svg/Kilo/actions/workflows/android.yml"><img alt="Android CI" src="https://github.com/123amramr123amr-svg/Kilo/actions/workflows/android.yml/badge.svg?branch=arena%2F89eb7ff1-kilo"/></a>
</p>

## Try it on your phone (no build needed)

1. Open this link **on the Android device**:
   <https://github.com/123amramr123amr-svg/Kilo/releases/download/phase1-debug/personal-ai-agent-debug.apk>
2. Allow your browser to install unknown apps when prompted
   (Settings → Apps → Special access → Install unknown apps).
3. Install and open **AURA** (debug build, `com.personalaiagent.debug`,
   Android 8.0 / API 26 or newer).
4. Pick العربية or English → **المحادثة → تهيئة المزوّد** → choose a preset (OpenAI,
   Anthropic, Gemini, Groq, DeepSeek) → paste your own API key → **اختبار الاتصال** → save.
5. The model list is fetched from your provider; choose a model in the composer and chat.

The APK is rebuilt and re-published by CI on every push to this branch. It is a
**debug-signed** build and it contains **no API keys** — you add your own provider key
inside the app, where it is encrypted with the Android Keystore.

Verified in CI: build **success**, unit tests **383/383 passing**
(run [`48957213923`](https://github.com/123amramr123amr-svg/Kilo/actions/runs/48957213923)).
[`docs/VERIFICATION.md`](docs/VERIFICATION.md) keeps the phase-1 log.

## Feature highlights

- **The AURA look** — sand page, parchment cards, ink text and old gold accents, with a serif
  display face for headings; the pyramid mark (Canvas) is the launcher icon, the splash and the
  in-app emblem. Dark (burnt umber) and AMOLED themes remain one tap away in Settings.
  Responsive for phones and tablets.
- **Every conversation is saved with a name** — a history list with the last message, when
  it happened, how many messages it holds, search across names *and* messages, pin, rename
  and delete. Opening one resumes exactly where it stopped.
- **Fewer false errors** — the provider's own sentence, its HTTP status and its `Retry-After`
  header are kept and shown; 429/5xx/timeouts/dropped streams retry up to 4 times with
  backoff (and the provider's own wait); an empty quota or a bad key is never retried; a
  conversation that is too long is shortened once and sent again.
- **Show me what the model is doing** — the panel above the composer streams the model's own
  reasoning (`reasoning_content`), the plan, and every tool step with what went in (`→`) and
  what came back (`←`). Hide it from the panel or from Settings; the choice is remembered.
- **Fewer wasted round trips** — the “review before answering” step is now opt-in, so replies
  start immediately; a stream cut off without its terminator is retried instead of saved, and a
  truncated answer can be continued with «أكمل الإجابة».
- **Arabic (RTL) and English (LTR)** — full string parity, mirrored layouts/icons,
  per-app language switching without restarting into a wrong direction.
- **Streaming chat** with a composer, model picker, microphone and stop button.
- **Providers**: OpenAI-compatible (OpenAI, Groq, DeepSeek, Gemini compat, local
  gateways) and Anthropic Messages API; model catalog fetched from the provider.
- **Per-model settings**: temperature, max tokens, top-P, system prompt, streaming.
- **Execution log**: every send becomes a task with five timed steps, tokens and
  the partial answer when generation is cancelled or fails.
- **Voice assistant** screen using the system speech recogniser; optional spoken
  replies through the system TTS engine.
- **Backup/restore** to a JSON file via the Storage Access Framework — keys excluded.
- **Plan before work**: the agent shows a task list and asks up to three clarifying
  questions (with tap-to-answer chips) before starting, then keeps the checklist visible.
- **Background execution**: tasks continue when you leave the app (foreground service +
  app-scoped run controller) and a stop button is always on screen.
- **Opens apps & searches**: `list_apps`, `open_app`, `web_search`, `open_url`.
- **Reads documents, not just pictures**: a typed PDF's text layer is extracted on the phone
  and sent as *text* — any page count, no image tokens, and it works even with a model that
  has no vision; a scanned PDF falls back to a rasteriser (10 pages, and the label says so);
  plain text/code/CSV/JSON files are read whole. Nothing is cut silently: the model is told
  exactly how much was omitted.
- **Ten shell-style tools**: `read` (line numbers), `edit` (refuses an ambiguous match),
  `patch` (all-or-nothing), `grep`, `glob` (`**` crosses folders), `shell` (the real Android
  shell in a real working directory, deny-list, timeouts, no root/PTY/python — said plainly),
  `diagnostics` (JSON/XML/brackets/quotes — shape, not a compiler), `question` (blocks the run
  until you answer), `skill` (loads instructions on demand) and the file tools below.
- **Skills** — bundled markdown instructions (`code-review`, `port-from-project`,
  `skill-creator`, `spike`, `systematic-debugging`, `pdf-and-docs`) that the agent loads only
  when a task needs them. Settings lists them with their triggers, deletes them, and
  «إضافة مهارة +» writes a new one into the app.
- **Token usage you can see**: a count under every answer, a running total for the
  conversation in the composer, and a total on each card in the history list.
- **Creates images**: `generate_image` calls `/images/generations` and saves the picture
  into your workspace.
- **Model switcher above the input**: every connected model, one tap, across providers.
- **«جلب النماذج» / Fetch models**: paste a base URL and API key, press one button and the
  provider's model names appear as a checklist. Tick the ones you want; they are saved with
  the provider and show up in the app immediately.
- **The phone is the agent's workspace**: pick a folder with the system folder picker, then
  the agent can *create, read, edit, patch, search and delete* real files in it through the
  file tools (`list_files`, `read_file`, `write_file`, `append_file`, `create_folder`,
  `delete_path`, plus `read`, `edit`, `patch`, `grep`, `glob`, `diagnostics`).
  Every tool call is shown in the chat and recorded as an `EXECUTE_TOOL` step in the
  execution log.
- **«مشاركة إلى Kilo» / Share to Kilo**: the app is a share target for plain text, so a link,
  a message or an email opens the composer with the text already in it — never sent on its
  own, and no new permission. One tap from Chrome, WhatsApp or Gmail into a question.
- **The answer finds you**: when a run finishes while the app is in the background, a
  notification says so and opens the conversation — silent while you are looking at the
  screen, and never carrying the prompt or the answer (hidden even on the lock screen).
- **Prompt library**: save the instruction you keep retyping (the bookmark in the composer),
  then insert it with one tap from the book icon — stored in Room, never uploaded, three
  ready-made prompts seeded once.
- **Search inside a conversation**: Arabic-aware folding (أ/إ/آ→ا, ى/ي, ة/ه, diacritics,
  tatweel) so «احمد» finds «أحمد»; results are snippets and tapping one scrolls to the
  message and highlights it.
- **Scheduled tasks**: «every morning at 8, summarise the news» — a daily prompt that runs
  through the same chat pipeline (same model, memory and error handling), lands in your
  history, and notifies you. WorkManager, with the honest limits written down: the system
  may delay background work on a sleeping phone, and steps that need your approval wait.
- **Faster replies, measured**: the prompt is ordered so the provider can cache it
  (stable rules and tool catalog first, the memory of other chats — sent on the first turn
  only — last), and old tool output is shortened instead of being re-uploaded on every round.
  The execution log now shows **first-token latency and characters/second** per round, and says
  `sent as one block` when a provider ignores `stream=true` — which is the real reason a
  "streaming" chat can look like it waits for the end.

## Requirements

| Tool | Version |
|------|---------|
| JDK | 17 |
| Gradle | 8.9+ (AGP 8.7.3) |
| Android SDK | compileSdk 35, minSdk 26, targetSdk 35 |
| Kotlin | 2.0.21 |

## Build & test

```bash
# from the repository root, with an Android SDK available
gradle :app:testDebugUnitTest      # JVM unit tests
gradle :app:assembleDebug          # debug APK -> app/build/outputs/apk/debug/
```

No Gradle wrapper JAR is committed (binaries are not added to this repo). Use your
installed `gradle` 8.9+, or generate a wrapper once with `gradle wrapper --gradle-version 8.9`.
Android Studio can also import the project directly.

CI (`.github/workflows/android.yml`) installs Gradle 8.9, runs the unit tests and
builds the debug APK.

## First run

1. Pick Arabic or English.
2. Open **المحادثة → تهيئة المزوّد** (or Settings → AI providers → Add).
3. Choose a preset (e.g. OpenAI), paste your API key, press **اختبار الاتصال**, save.
4. The model catalog is downloaded; pick a model in the composer and start chatting.

## Project layout

```
app/src/main/java/com/personalaiagent/
├── core/                  AppError, Outcome, constants, injectable clock/ids
├── domain/
│   ├── model/             Immutable models (Provider, AiModel, ChatMessage, TaskRun…)
│   ├── repository/        Repository + CredentialStore interfaces
│   └── usecase/           SendMessageUseCase, AddProviderUseCase, ClearLocalData,
│                          ProviderValidator
├── data/
│   ├── local/             Room entities, DAOs, database, mappers
│   ├── secure/            Keystore AES-GCM cipher, encrypted credential store
│   ├── prefs/             DataStore settings repository
│   ├── remote/            OkHttp engine, SSE parser, OpenAI/Anthropic clients
│   ├── repository/        Repository implementations
│   └── backup/            Backup DTOs + export/import manager
├── di/                    Hilt modules
├── platform/              Locale wrapper, TTS speaker
└── ui/                    theme, components, navigation, screens/, util
app/src/test/java/com/personalaiagent/   unit tests
docs/PHASE1.md                           implementation report & limitations
docs/PHASE13.md                          the team of agents (roles pipeline)
docs/PHASE14.md                          code review, 6 fixes, prompt caching, chat polish
docs/PHASE15.md                          credit + contact, transport and screen security
docs/PHASE16.md                          share target, run notifications, prompt library, in-chat search, schedules
docs/PHASE17.md                          cache-friendly prompt, trimmed tool output, measured speed, answer rules
docs/PHASE18.md                          a 40-step budget, a closing report instead of a step-limit error, honest tool errors
docs/PHASE19.md                          no step ceiling, a resumed stream after a cut, plain chat with no tools
docs/PHASE20.md                          reading an APK on the phone: binary manifest, entries, classes, strings
docs/APK-AGENT-STUDY.md                  reading the user's APK Agent app and what was (and was not) merged
docs/PHASE21.md                          resources.arsc and dex class summaries: what a resource or a class really is
docs/PHASE22.md                          a new APK on the phone: resource patch, zip repack, v2/v3 signing, installer
docs/PHASE23.md                          the whole Dalvik opcode table, and a class disassembled to smali
docs/PHASE24.md                          complete answers after a length cut, one model per team, whole-file writes, flashcards & sandbox
docs/PHASE25.md                          cutting PDF pages as pages (text stays text), Generated tags, Ask AI from the browser
docs/PHASE26.md                          flashcards that remember: a spaced-repetition schedule saved beside each deck
```

## Security model (summary)

- No API keys in source, Gradle files, resources or Git (`.gitignore` also blocks
  `secrets.properties`, `local_api_keys.json` and keystores).
- Keys are encrypted with AES-256-GCM using a **non-exportable** Android Keystore key;
  only ciphertext is written to private storage under obfuscated keys.
- Keys and message bodies are never logged. HTTP logging is `BASIC` and debug-only,
  with `Authorization` / `x-api-key` redacted.
- Cloud backup and device transfer exclude the credential file, database and preferences.
- Manual backups contain no key material (`keysIncluded: false`).
- Plain `http://` provider URLs are rejected except for loopback/private-network
  hosts (local model servers), so secrets are not sent unencrypted over the internet.
- The account is explicitly **local**; "sign out" deletes local data. No cloud
  login or sync is implied anywhere in the UI.

## Workspace & file permissions

The agent never asks for broad storage access. You choose a folder with the system folder
picker (`OpenDocumentTree`); the app keeps a *persistable* read/write grant for exactly that
tree, and every path is normalised and checked so `..` or absolute paths cannot escape it.

| Android version | What is requested |
|---|---|
| 13+ (API 33+) | Nothing for files — the Storage Access Framework grant is enough |
| 8.0 – 12L (API 26–32) | `READ_EXTERNAL_STORAGE` is declared (maxSdkVersion 32) so the folder picker can hand out the tree; it is also listed on the Permissions screen |
| Any | Microphone (voice), notifications (task results) — requested when you use them |

Background runs use a `dataSync` foreground service with a visible notification; the agent
never reads other apps' screens (no accessibility service).

`MANAGE_EXTERNAL_STORAGE` is deliberately **not** used: the app stays installable from Play
and can only touch the folder you picked. Tools are on by default once a folder is
connected; a switch in Settings → Workspace turns them off, and no tools are sent to the
model at all while no folder is connected.

## Phase 1 scope

See [`docs/PHASE1.md`](docs/PHASE1.md) for the screen map, architecture notes,
compatibility constraints and the list of known limitations,
[`docs/PHASE2.md`](docs/PHASE2.md) for the fetch-models flow and the workspace agent
(tool schemas, agent loop, safety rules), and
[`docs/PHASE3.md`](docs/PHASE3.md) for the light theme, planning/questions flow,
background runs, app/URL tools, image & PDF support and image generation, and
[`docs/PHASE4.md`](docs/PHASE4.md) for the provider/model-saving fixes (real HTTP
status codes instead of a generic error, applying model ticks without a second
network call), and [`docs/PHASE5.md`](docs/PHASE5.md) for the model picker before a
new chat, conversation memory, run recovery and the agent-activity panel, and
[`docs/PHASE6.md`](docs/PHASE6.md) for the AURA identity (sand/ink/gold, serif type, pyramid
icon), the rewritten activity panel with the model's reasoning, the request to hide it, and the
speed/connection fixes, and [`docs/PHASE7.md`](docs/PHASE7.md) for the real error causes
(backoff, `Retry-After`, context trimming), the conversation history with names and search,
the rebuilt composer, and the comparison with claude-code / OpenMinis / ai-manus.
[`docs/PHASE8.md`](docs/PHASE8.md) covers the ten tools, the skills (and why custom commands
are *not* built), the token counters and the document pipeline — with the limits stated.
[`docs/CLAUDE-CODE-STUDY.md`](docs/CLAUDE-CODE-STUDY.md) is the deep study of Claude Code
(official docs, the CHANGELOG, the skills/plugins repos, popular issues and community
reviews) with the comparison table and the priority list it produced.
[`docs/PHASE11.md`](docs/PHASE11.md) implements the three items at the top of that list:
the agent now **proposes a diff and waits for you** before touching a file, every write
is **undoable from the chat**, and `AURA.md` gives it a **memory that survives a new
conversation**. [`docs/PHASE12.md`](docs/PHASE12.md) is the full code review that
followed: twelve real defects fixed (a watchdog that killed runs while a diff was on
screen, main-thread document IO, a stopped answer losing its text, silently lost undo
history, …) plus the diff fold and restore confirmation.
[`docs/PHASE13.md`](docs/PHASE13.md) adds the **team of agents**: researcher → analyst →
builder → reviewer, each one on its **own model, key and base URL**, run in order from a
switch in the chat (off by default), with live per-role stages, a “test this role” call,
and a real `v1 → v2` database migration so existing installs keep their data.

The design page from phase 6 lives at
[`docs/PHASE14.md`](docs/PHASE14.md) is the phase-14 review of the whole app: six real
defects fixed (the team surviving “delete all data”, backups silently dropping the team,
orphan models after deleting a provider, “Retry” offered for errors a retry cannot fix, the
list yanking the user down while they read, and a backup schema that could not carry the
team), **Anthropic prompt caching** for the system prompt and tool schemas with an automatic
fallback for gateways that reject it, and a more practical chat: regenerate the last answer,
copy any answer, day dividers with per-message times, model-aware starters in the empty chat,
a jump-to-newest pill, a header that says what will answer, and a real PDF writer (`export_pdf`) — A4, page numbers,
headings, bullets, code blocks and correct Arabic shaping — so “make me a PDF” produces an
actual PDF instead of an `.html` file. `write_file` now refuses a binary path with the reason
and the right tool, and the agent says plainly that an APK cannot be built on a phone.

[`docs/PHASE15.md`](docs/PHASE15.md) signs the app with its author — **تم بناؤه من قبل عمرو أحمد · Amr Ahmed**
in Settings and on the very first screen — and adds **Contact us**
(a pre-filled mail to `amrahmedssupprt@gmail.com` with version/device lines and an explicit
"do not send API keys" warning, plus a copy fallback when no mail app exists), and hardens the
transport: an explicit `network_security_config` (TLS everywhere, plain http only for a server
on the same phone), one shared URL rule for providers and team roles, no redirects on the HTTP
client, no plaintext image fetches, `FLAG_SECURE` on the three screens where a key can appear,
and a lock-screen-hidden run notification.

[`docs/PHASE16.md`](docs/PHASE16.md) turns every other app's share button into an entry point
(«مشاركة إلى Kilo» — text only, never auto-sent, no new permission), adds a run-finished
notification that is silent while the app is on screen and content-free on the lock screen,
a **prompt library** in the composer, **search inside a conversation** with Arabic-aware
folding (so «احمد» finds «أحمد»), and **daily scheduled tasks** on WorkManager that run through
the same chat pipeline and report their outcome — with the battery and honour-system limits
stated instead of hidden. Room moved to v3 with an additive migration.

The design page from phase 6 lives at
[`design/aura-preview.html`](design/aura-preview.html).

[`docs/PHASE17.md`](docs/PHASE17.md) is about how a reply *feels*: the system prompt is now
ordered as a cacheable prefix (rules → user prompt → AURA.md → tool catalog → memory of other
chats, which is only attached to the first turn), older tool results are shortened instead of
being re-sent verbatim on every round, five answer rules shape every reply (language, no
preamble, length, honesty about uncertainty, phone-friendly formatting), and the execution log
reports **first-token latency, characters/second and `sent as one block`**. No new switches:
everything is on, and measured instead of guessed.

[`docs/PHASE18.md`](docs/PHASE18.md) fixes the run that died with «وصل الوكيل إلى الحد الأقصى للخطوات»:
the step budget is 40 instead of 6, and when it is spent the last request goes out **without tools**
asking for a short report — so a long task always ends with «هنا وصلت وكمل كذا» instead of a red
banner. A tool error now names the argument that is actually wrong (`empty_command`, `unsafe_path`, a
policy refusal) instead of calling everything `Invalid path`, reading an APK/ZIP/image answers in one
honest line, and the third identical tool call is told to change the approach. Still no new modes or
switches.

[`docs/PHASE19.md`](docs/PHASE19.md) removes the ceiling altogether: a run goes on for as long as it is
making progress, with a loop guard (the same call eight times in a row) that ends in a **report**, never
in a step error. A stream that is cut after text is on screen is **continued** from the last character
(the repeated tail is trimmed, up to four reconnects), and the composer has a **Chat / Agent** chip that
turns the conversation into a plain chat with zero tools — one setting in one place
(`AppSettings.toolsAllowed`), no new screen, no database change.

[`docs/PHASE20.md`](docs/PHASE20.md) is the merge of what the user's own **APK Agent** app does better:
Kilo can now *read* an APK that sits in the workspace. A hand-written **binary AXML parser** (no
`apktool`, no `jadx`) turns `AndroidManifest.xml` into package, version, SDK, permissions and
components; `apk_info`, `apk_files` and `apk_search` report entries, native ABIs, dex classes and
strings. Reading only — decompiling, rebuilding, signing and installing an APK stay out, and the
system prompt says so instead of promising it. [`docs/APK-AGENT-STUDY.md`](docs/APK-AGENT-STUDY.md)
records how the 63 MB APK was read and what exactly was and was not merged.

[`docs/PHASE21.md`](docs/PHASE21.md) goes one level deeper: an `ArscParser` turns `resources.arsc`
into resolved values (`@string/app_name` → `Mini App`, a theme → `Theme.Mini`) and a `DexFile` reader
builds class summaries — superclass, fields, method signatures — from the dex class table. `apk_class`
and `apk_resources` expose them (27 tools). Bytecode is still not disassembled, and the report says so.

[`docs/PHASE22.md`](docs/PHASE22.md) turns reading into producing: `apk_patch` edits a text resource and
repacks the zip, `apk_sign` signs with JAR v1 plus APK Signature Scheme v2/v3 through `apksig` (with an X.509
certificate written as DER in the app itself), and `apk_install` hands the result to the system
installer — a visible install, never a silent one. 30 tools. Editing code (smali → dex) is not claimed
and is written down as the next step.

[`docs/PHASE23.md`](docs/PHASE23.md) adds the read half of code work: the full Dalvik opcode table and a
disassembler that prints a class the way baksmali does (`apk_smali`, 31 tools). Assembling smali back
into dex is the one piece still missing, and every description says so instead of implying otherwise.

[`docs/PHASE24.md`](docs/PHASE24.md) is about the two things you reported. A provider that stops with
`finish_reason = "length"` is now *known* to be a cut answer, so the reply continues up to 12 rounds —
even when the visible text ends on a full stop — and every continuation reads its own stop reason, so a
clean round ends the answer instead of looping. A write that cannot arrive whole is refused with a way
forward (`append_file`), and a source file left with unclosed brackets is reported to the model in the
tool result instead of failing to compile an hour later. Team mode runs every role on the first role's
endpoint, key and model: one environment, one understanding, one key. The provider test now reports the
measured round trip, the workspace browser groups a folder by kind with live counts, and a flashcard
studio studies `flashcards/*.json` decks (again / good / easy, CSV export) next to an HTML sandbox whose
web view has the network switched off.

[`docs/PHASE25.md`](docs/PHASE25.md) cuts PDF pages **as pages**. Instead of rendering each page to a
bitmap and pasting the bitmaps into a new file, the PDF is parsed into objects, the page tree is walked,
and each chosen page is carried over with everything it references — content streams, fonts, images — into
a new document with a real cross-reference table. Text stays selectable and searchable, compressed streams
are copied byte for byte, inherited `MediaBox`/`Resources` are written onto each page, and encrypted files
are refused with a reason instead of being half-cut. PDF Studio (Settings) picks a file, ticks pages,
offers `1-3` / even / odd, merges a second file, saves to `pdf/`, and extracts the text layer next to it.
The workspace browser now labels files this app wrote with a **Generated** tag (read from the checkpoint
store, not guessed from timestamps) and hands any file to the chat with one tap — filling the composer,
never sending on its own. The same cutter is a tool (`pdf_pages`, 32 tools), so "cut pages 2-4 of
report.pdf" is a sentence you can send, not a menu you have to find.

[`docs/PHASE26.md`](docs/PHASE26.md) makes the flashcards remember. Each deck keeps a schedule in
`flashcards/<name>.progress.json`: **again** brings the card back today and lowers the ease, **good**
grows 1 → 3 → interval × ease, **easy** grows faster and raises it, with an ease floor of 1.3, a
ceiling of 3.0 and a 365-day cap. The deck row says how many cards are due, a quiet day says when the
deck comes back instead of showing an empty session, and **review anyway** practises without touching
the schedule. Everything is written per answer, so closing the app mid-session cannot lose what you
recalled.
