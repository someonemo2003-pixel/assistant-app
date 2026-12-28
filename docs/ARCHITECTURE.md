# Nova architecture

Nova (package `com.myassistant.app`) is an Android AI assistant for Egyptian Arabic speakers. It answers in one
permanent chat, acts on the phone (screen control, notifications, WhatsApp, mail, calendar, files, Termux), and doubles
as a self-discipline and protection tool (app blocking, strict mode, family DNS filter, Telegram shield, prayer and
habit tracking). Everything lives in one Gradle module, `app`, about 26k lines of Kotlin.

## Technology stack

| Area | What the code uses |
|---|---|
| Language | Kotlin 2.4.21 (compiled by AGP 9's built-in Kotlin support), Java 17 bytecode |
| UI | Jetpack Compose (BOM 2026.11.01): `ui`, `ui-graphics`, `animation`, `foundation`. **No Material library.** The design system is Pocket Universe in `ui/lunar` (see `DESIGN-SYSTEM.md`) |
| Glass blur | `dev.chrisbanes.haze:haze:1.3.1` |
| Lifecycle | `activity-compose` 1.9.3, `lifecycle-viewmodel-compose` / `lifecycle-runtime-compose` 2.8.7 |
| Async | kotlinx-coroutines-android 1.9.0 |
| Networking | OkHttp 4.12.0 (`ai/Http.kt`), Server-Sent Events parsed by hand (`ai/Streaming.kt`) |
| Background work | WorkManager 2.10.0, `AlarmManager` exact alarms, foreground services |
| Storage | SQLite through `SQLiteOpenHelper` (FTS4 for search), `SharedPreferences`, Android Keystore |
| On-device ML | ONNX Runtime Android 1.22.0 running EmbeddingGemma 300M (q4), downloaded on demand |
| Google sign-in | `play-services-auth` 21.5.1 (Gmail API, Google Tasks) |
| Mail | `com.sun.mail:android-mail` 1.6.7 (IMAP/SMTP with a Gmail App Password) |
| Modules | Mozilla Rhino 1.7.15 (sandboxed JavaScript) |
| Telegram | TDLib built from Telegram's source by `.github/workflows/tdlib.yml`, unpacked into `app/tdlib/` (git-ignored) |
| Tests | JUnit 4.13.2, `org.json`, desktop ONNX Runtime for the embedding test |

SDK levels (`app/build.gradle.kts`): `compileSdk = release(37) { minorApiLevel = 2 }`, `targetSdk = 35`,
`minSdk = 33`. Only `arm64-v8a` native code is packaged.

## Start-up and wiring

- `AssistantApp` (the `Application`) installs the crash logger (`CrashLog`), runs `/fresh` if it was requested
  (`data/FreshStart`), builds the `AppGraph` and starts background jobs (`AppGraph.startBackground()`).
- `AppGraph` (`AssistantApp.kt`) is the hand-written dependency graph: settings, `SecretStore`, `ProviderStore`,
  memory, chat store, experience store, mail config, meaning model, recall, the tool list, the module host, the
  dispatcher, the `Agent` and the `MemoryExtractor`. **New tools are registered here.**
- `MainActivity` hosts Compose, forces RTL, sets transparent system bars and shows `AppRoot`.
- `ui/AppViewModel` (+ `AppViewModelData.kt`, `AppViewModelApps.kt`) owns UI state. Navigation is a single
  `vm.screen` value of `enum class Screen { Chat, Settings, Memory, Learned, Permissions, BlockApps, Browser, Web,
  Modules, ModuleSettings, TelegramShield, ModulePage }`; `AppRoot` switches on it. There is no Navigation library.

## Package map

| Package | Responsibility |
|---|---|
| `ai` | `LlmProvider` interface, `GeminiProvider`, `OpenAiCompatibleProvider`, `ProviderStore`, `ProviderPresets`, `ProviderRouter`, streaming, image parts |
| `agent` | `Agent` loop, `Dispatcher` (request kind → model → tools), `Interpreter` (rule-based reading of short follow-ups), `Smarts`, `ChatMode`, `MemoryExtractor`, `AgentStatus` |
| `fast` | `FastBrain` (offline instant commands), `FastParser`, `Templates`, `MessageIntent` (WhatsApp fast path), `ExperienceStore`, `BrainLog` |
| `tools` | `Tool` interface, `ToolRegistry`, generic phone/device/file/memory/usage/comms tools |
| `control` | Accessibility service (`ScreenService`), screen reading and steps, notification listener and store, WhatsApp sender/watcher, auto-reply, Edge extension bridge, Telegram guard |
| `admin` | Device owner (`DeviceOwner`, `AdminReceiver`), app lists and categories, browser policy, bank pause service, DNS filter VPN, protection lock |
| `focus` | Focus rules, strict mode (`StrictMode`, `StrictLockActivity`), weekly report, Quran player, adult-content trigger |
| `prayer` | Prayer times, `PrayerLockActivity`, habits. What to do at each adhan is asked of `modules/prayer`; `PrayerPolicy` holds the same rules built in, and the limits on its answer. `MosqueWatch` reads the location around each adhan, `MosqueStay` works out arrival and minutes stayed, `MosqueStore` (`mosques.db`) keeps answers and visits |
| `streaks` | Daily goals over the habit log: days in a row, chat tools (`habit_goal_set`…), the evening reminder |
| `cycles` | Streaks: things repeated on any rhythm. `CycleMath` works out dates and counts from the record in `CycleStore` (`cycles.db`), `CycleReminders` notifies, `CycleTools` are the chat tools (`streak_save`…). The page is `ui/cycles` |
| `tasks` | Nova's own to-do list (`TaskStore`, on the phone) and its chat tools (`task_save`…); Google Tasks stays read-only in `gtasks` |
| `ui/daily` | "العادات والمهام": `DailyModel` runs it over the same stores as the chat, `DailyContent` only draws `DailyUiState`. Sample states: `app/src/debug/…/DailySamples.kt` |
| `memory` / `semantic` | SQLite FTS memory, Arabic normalisation; EmbeddingGemma model, tokenizer, vectors, `Recall` |
| `data` | `ChatStore` (one permanent chat), paging, `ChatLog.post`, `AppSettings`, backup/restore, fresh start |
| `mail` | IMAP/SMTP client, Gmail API, the 3-day Nova report and daily report scheduling |
| `modules` | Module host, signed updates from `modules-dist`, Rhino scripting, events, signature check |
| `telegram` | TDLib-based Telegram shield and its worker |
| `terminal` | Termux bridge, OpenCode tools, `CommandGuard` |
| `update` | Self-update from GitHub Releases, on-device fault reports, fault limits, APK download |
| `voice` | Speech recognition (`Listener`, exposes the mic level), text-to-speech (`Speaker`, exposes `speaking` and a per-word `beat`), quick settings mic tile |
| `places`, `reminders`, `health`, `reading`, `teacher`, `proactive`, `gtasks`, `google`, `web`, `bridge`, `settings`, `setup` | Feature areas named after what they do |
| `ui` | Screens and the Pocket Universe design system (`ui/lunar`) |

## AI providers and model routing

- **Contract**: `ai/LlmProvider` has `complete(system, history, tools): ChatMessage` and `listModels()`.
  Two implementations: `GeminiProvider` (Gemini REST API) and `OpenAiCompatibleProvider` (any `/chat/completions`
  service). `core/ChatMessage` is the provider-neutral message format.
- **Built-in presets** (`ProviderPresets.defaults`, in default fallback order):
  1. NVIDIA Kimi: `moonshotai/kimi-k3.1-pro` at `integrate.api.nvidia.com/v1`
  2. Nemotron 3 Ultra: `nvidia/nemotron-3-ultra-550b-a55b` (same NVIDIA key)
  3. Groq: `openai/gpt-oss-120b`
  4. Gemini: `gemini-flash-latest`
  5. OpenRouter: `openrouter/free`

  Users can add any OpenAI-compatible provider from Settings. Providers with the same base URL share a key.
- **Storage**: provider configs are JSON in the `providers` preferences; API keys are in `SecretStore`
  (`api_key_<id>`), encrypted.
- **Routing**: `ProviderRouter.complete(..., preferred, then)` tries the preferred provider, then the `then` list,
  then every other enabled provider with a key. It moves on after any error, and also when a reply "looks broken"
  (two or more fake `[[tool` tags, or three or more CJK characters with no tool call). If all fail it throws
  `AllProvidersFailedException`; with none configured, `NoProvidersException`.
- **Two roles**: `AppSettings.chatBrain` (conversation) and `actionBrain` (phone actions). The defaults are applied
  once by `ProviderStore.applyDefaultsOnce()` (Kimi for chat, Groq for actions). A per-chat override comes from the
  model picker (`ui/ChatModelPicker.kt`).
- **Streaming**: the main agent call runs with a `StreamSink` and `StreamNow` in its coroutine context, so providers
  that stream deliver text as it is written (`TextPump` throttles UI updates). Tool calls are not streamed.

## Request flow (`agent/Agent.run`)

1. **Chat mode** (`ChatMode`, picked from the composer's + menu): `AUTO`, `TALK` (answer only, no tools), `PHONE`,
   `CODE` (sends the message straight to OpenCode in Termux).
2. **Interpreter** (`agent/Interpreter`): plain rules that resolve short references ("التاني", "قوله", "زي امبارح")
   into a direct action or notes and tools for the model.
3. **Fast paths**, skipped when files are attached or the message quotes an earlier one:
   - `FastBrain` runs simple commands (alarm, timer, open app, prayer, habits…) offline, and learns new phrasings
     from the big model (`ExperienceStore`, `learnFromAi` setting).
   - A module's ready-made command (`ModuleHost.matchCommand`).
   - `MessageIntent`: "send X on WhatsApp" is done by `WhatsAppSender`; the model only writes the words.
4. **Dispatcher**: classifies the request (`PHONE`, `WEB`, `HARD`, `CHAT`) with the on-device meaning model when
   downloaded (word rules otherwise), learns which models worked before, and narrows the tool list to the 22 most
   related (`MAX_TOOLS`). Without the model, `ToolTopics` picks the tools of plain topics (mail, messages, calendar…) by
   words; an unknown topic still sends them all. `find_tools` names the ones left out.
5. **Agent loop**: ask the model, run the tools it calls, feed results back, repeat, for at most `MAX_STEPS = 25`
   steps. Context is trimmed to `MAX_CONTEXT_CHARS = 40_000` (last `KEEP_TURNS = 12` turns kept whole, older tool
   results cut to 300 chars, a recap of older chat). Tools with `requiresConfirmation` (or `needsConfirmation(args)`)
   wait for the user through a confirm card in the chat. When a step only looks things up (`Tool.readOnly`), its calls run
   at the same time.
6. **After the chat**: `MemoryExtractor` asks the model once which lasting facts to store in memory.

## Tools

`tools/Tool` defines `name`, `title`, `description`, JSON-schema `parameters`, `requiresConfirmation`, `learnable`
(the fast brain may learn it), `background`, `group` (one approval per group per request), `permissions` and
`execute(args, ctx)`. `ToolContext` gives tools the app context, memory, chats, experience, recall and settings.
The full list is in `AppGraph.actionTools` (about 100 tools): alarms and timers, screen reading and tapping, routines,
notifications and replies, WhatsApp, contacts, calendar, location, files, mail, web search, Google Tasks, reminders,
places, screen time, settings, blocking and protection, Telegram shield, Termux and OpenCode, prayer and habits,
reports. Memory tools (`RememberTool`, `ForgetMemoryTool`, `SearchMemoryTool`, `SearchChatsTool`, `TeachShortcutTool`) are added
after them. Users can hide tools (`ToolUsage.hidden`).

## Memory and recall

- **Chat**: one permanent conversation in `chats.db` (`ChatStore.mainConversation()`), loaded 100 messages at a
  time (`ChatStore.PAGE`). Messages from outside the chat screen go through `data/ChatLog.post`.
- **Long-term memory**: `memory.db`, `SqliteMemoryStore` with categories (`MemoryCategories`). Every request carries the
  user's name and the newest facts of the personal folders (`CoreFacts`), with the day each was saved; the rest is found by
  meaning, and by words (`FactWords`).
  Shown and edited in the Memory screen ("بياناتي").
- **Meaning model**: `semantic/MeaningModel` downloads EmbeddingGemma 300M q4 (about 200 MB) from Hugging Face
  and runs it with ONNX Runtime. `Recall` searches memory, chats and fast-brain experience by meaning when the model
  is ready, and by keywords always. Vectors live in the same databases (`memory_vec`, `chat_vec`).
- Other databases: `experience.db`, `notifications.db`, `reply_memory.db`, `brainlog.db`, `habits.db`, `tasks.db`,
  `reminders.db`, `visits.db`.

## Background services

| Component | Kind | What it does |
|---|---|---|
| `control/ScreenService` | Accessibility service | Reads the screen and taps, types and scrolls for screen tools |
| `control/NotificationReader` | Notification listener | Stores notifications, missed messages, auto-reply, WhatsApp watching |
| `admin/DnsFilterVpn` | `VpnService` (always-on as device owner) | DNS-only VPN to a family filter; pauses itself if DNS stops answering |
| `admin/BankPauseService` | Foreground service (`specialUse`) | Pauses protection temporarily for banking apps, then restores it |
| `places/PlaceFixReceiver` | `BroadcastReceiver` (no service) | Location updates from Android for place tracking, prayer places and reports |
| `voice/MicTileService` | Quick settings tile | Starts listening |
| `UpdateWorker`, `ModulesWorker` | WorkManager | APK updates from GitHub Releases; module updates every 6 hours |
| `NovaReportWorker`, `WeeklyReportWorker`, `TeacherWorker`, `ProactiveWorker`, `SampleWorker`, `TgShieldWorker` | WorkManager | 3-day report; weekly report; nightly teacher that reviews the day's log and teaches the fast brain; proactive check every couple of waking hours that sends at most one useful notification; a ~15-minute watchdog that keeps blocking, focus, place tracking and prayer times running; Telegram shield hourly check |
| Receivers | `BroadcastReceiver` | Reminders (also re-armed on boot by `ReminderReceiver`), prayers, focus, strict mode, module actions, Termux results, updates |

`AppGraph.startBackground()` also re-applies device-owner policies, browser policy, focus rules, strict-mode and
prayer schedules on every start.

## Modules ("قطع")

Small signed add-ons in `modules/<id>/` (`manifest.json` + `main.js`) that update without a new APK. `modules.yml`
signs them with the `NOVA_MODULES_KEY` secret (`scripts/sign_modules.py`) and force-pushes them to the
`modules-dist` branch; `ModuleUpdater` fetches from `raw.githubusercontent.com/.../modules-dist` and checks the
signature against the public key in `ModuleSignature.kt`. Scripts run in Rhino with a `nova.*` API gated by
declared permissions; tools that need user approval are not available to modules. Details: `modules/README.md`.

## Self-update and fault reports

- `update/Updater` reads `api.github.com/repos/someonemo2003-pixel/assistant-app/releases/latest`, downloads the
  APK (large updates on Wi-Fi) and installs it: silently as device owner, else through Android's installer.
- `update/Reporter` keeps fault reports **on the phone only** (`filesDir/reports`), adds them to the 3-day report
  file in the chat and prunes them after 30 days. Nothing is uploaded.
