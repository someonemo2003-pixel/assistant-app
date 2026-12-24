# Permissions, security and sensitive data

## Where sensitive data lives

| Data | Storage | Protection |
|---|---|---|
| AI provider API keys (`api_key_<providerId>`) | `SecretStore` → `secrets` SharedPreferences | AES-256-GCM with a key from the Android Keystore (`AndroidKeyStore`, alias in `security/SecretStore.kt`). The key never leaves the phone |
| Gmail App Password (`gmail_app_password`) | `SecretStore` | Same as above |
| Google sign-in (Gmail API, Tasks) | Google Play services | Nova keeps no token; `google/GoogleAuth` asks Google for a fresh access token on each call |
| Telegram session (Telegram shield) | TDLib database in `filesDir/tdlib` | App-private storage; TDLib's own database encryption key is empty (`databaseEncryptionKey = ByteArray(0)`) |
| Chat, memory, notifications, reminders, places, habits, learned phrases | SQLite databases in app-private storage | App sandbox only. `android:allowBackup="false"`, so Android cloud backup does not copy them |
| Fault reports | `filesDir/reports` | Never uploaded. Only the error, kind, version and phone model; no chats, keys or memories (`update/Reporter`) |
| User backup zip | A file the user picks | Contains memory, chats, learned phrases, reminders, places and settings. **Excludes** API keys and the Gmail password (`data/Backup`) |

Rules for contributors:
- Secrets only through `SecretStore`, never plain SharedPreferences, logs, the chat or reports.
- Never commit keystores, `local.properties`, `app/signing/`, TDLib binaries or API keys (`.gitignore` covers the
  first four).
- Tools that send, delete, pay or post must set `requiresConfirmation = true` (or override `needsConfirmation`).
  Modules cannot call those tools.
- Tool results with other people's words (mail, pages, notifications, files, the screen, the terminal, modules) reach the model
  marked as untrusted (`agent/OutsideContent`). After such reading, in the same request or the next one, a message is always
  asked about, even with "ask before sending" off. The terminal and OpenCode still run without a question.
- The agent runs only the tools offered for that request, so "just talk" can't reach the terminal.

## Secrets in CI

Repository Actions secrets: `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`,
`SIGNING_KEY_PASSWORD` (APK signing; the key must never change or users can't update), `TG_API_ID`, `TG_API_HASH`
(Telegram app id), `NOVA_MODULES_KEY` (private key that signs modules; the public half is
`ModuleSignature.PUBLIC_KEY` in `app/src/main/java/com/myassistant/app/modules/ModuleSignature.kt`). Their values are not in the repo and must not be added to it.

## Files other apps share to Nova

`MainActivity` takes files from any app. `core/SharedFiles` refuses addresses inside Nova's own storage or providers, so
another app can't make Nova attach its own keys or chats.

## Network endpoints the app calls

- AI providers chosen by the user (NVIDIA, Groq, Google Gemini, OpenRouter, or custom OpenAI-compatible URLs).
- `api.github.com` (latest release) and GitHub release downloads, for self-update.
- `raw.githubusercontent.com/.../modules-dist`, for signed module updates.
- `huggingface.co/onnx-community/embeddinggemma-300m-ONNX`, once, for the meaning model.
- Gmail (IMAP/SMTP or Gmail API), Google Tasks, Telegram (TDLib), Cloudflare family DNS (DNS filter VPN), and the
  sites modules declare (`https` only).

## Android permissions (from `AndroidManifest.xml`)

| Group | Permissions | Used for |
|---|---|---|
| Network | `INTERNET` | AI, updates, modules, mail |
| Notifications | `POST_NOTIFICATIONS`, notification listener service | Nova's notifications; reading and replying to notifications |
| Accessibility | `BIND_ACCESSIBILITY_SERVICE` (`ScreenService`) | Reading the screen and tapping/typing for screen tools |
| Device owner / admin | `BIND_DEVICE_ADMIN` (`AdminReceiver`), `WRITE_SECURE_SETTINGS`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `REQUEST_INSTALL_PACKAGES`, `REQUEST_DELETE_PACKAGES` | Blocking apps, protecting Nova, silent updates |
| VPN | `BIND_VPN_SERVICE` (`DnsFilterVpn`) | DNS-only family filter |
| Audio | `RECORD_AUDIO`, `READ_MEDIA_AUDIO` | Voice input, Quran player |
| Location | `ACCESS_FINE/COARSE/BACKGROUND_LOCATION` | Places, prayer lock places, reminders by place |
| Phone and messages | `CALL_PHONE`, `READ_CALL_LOG`, `READ_SMS`, `SEND_SMS`, `READ_CONTACTS` | Calls, missed calls, SMS, finding contacts |
| Calendar | `READ_CALENDAR`, `WRITE_CALENDAR` | Calendar tools |
| Storage | `MANAGE_EXTERNAL_STORAGE` | File tools |
| Usage | `PACKAGE_USAGE_STATS`, `ACTIVITY_RECOGNITION` | Screen time, reports, sleep detection |
| Background | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK`, `SCHEDULE_EXACT_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Reminders, prayers, services that must keep running |
| Device | `WRITE_SETTINGS`, `BLUETOOTH_CONNECT`, `com.android.alarm.permission.SET_ALARM` | Device toggles, alarms |
| Termux | `com.termux.permission.RUN_COMMAND` | Terminal and OpenCode tools |

The Permissions screen (`ui/PermissionsScreen.kt`) walks the user through granting them. (The first-run setup
wizard for other phones was removed: Nova is the owner's own phone only.)

## Protection features are deliberately hard to undo

As device owner, blocking is permanent by design (`admin/DeviceOwner.kt`): there is no unblock, no temporary allow
and no way to give up control from the app. Treat changes here as product decisions for the
owner, not refactors.
