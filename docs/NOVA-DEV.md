# Nova Dev: a test build that installs next to the real Nova

`gradle :app:assembleDev` builds **Nova Dev**: the same code, as a separate app. Install it on the owner's phone to
try a change without touching the installed Nova, its data or its device-owner role.

| | Real Nova (`release`, `debug`) | Nova Dev (`dev`) |
|---|---|---|
| Package | `com.myassistant.app` | `com.myassistant.app.dev` (own data, own permissions) |
| Name on the phone | Nova | **Nova Dev** (also in the notification-access and accessibility lists) |
| Icon | moon | same moon on an **amber** background |
| Version name | `x.y.z` | `x.y.z-dev` |
| Signed with | the project key (CI) or the stable local key | the **debug** key of the machine that builds it |
| Self-updater | on | **off**: never downloads or installs a release (that would update the real Nova) |
| Device owner | the real Nova is the phone's device owner | `DeviceOwner.isOwner()` is always `false`: every device-owner path is skipped |
| Home-screen shortcut "talk" | opens Nova | opens Nova Dev (`src/dev/res/xml/shortcuts.xml`) |

Nothing changes for `release` or `debug`: the manifest label and the two lock-screen task affinities now come from
placeholders (`${appLabel}`, `${applicationId}`) that resolve to exactly the old values there, and `BuildConfig.DEV`
is `false`.

## Build and install

```powershell
gradle :app:assembleDev
adb install -r app\build\outputs\apk\dev\app-dev.apk
```

`adb install -r` of `app-dev.apk` only ever replaces Nova Dev. Never `adb uninstall com.myassistant.app` and never
install a `debug` or `release` APK over the real Nova without the owner's approval.

## What was checked so the two don't collide

- **Broadcasts.** Every `com.myassistant.app.*` action string (`LISTEN`, `ADHAN`, `PRAYER_HALF`, `PRAYER_RECHECK`,
  `UPDATE_STATUS`, `UPDATE_NOW`, `AUTO_REPLY_CANCEL`, `APP_REMOVED`, `PLACE_FIX`, `PLACE_RATE`) is sent with an
  explicit component or `setPackage(ctx.packageName)`, so each app only receives its own. `IN_CHAT` is a notification
  extra, not an action. Nothing needed changing.
- **Content providers.** The `FileProvider` authority is `${applicationId}.files`. The MediaFlow authority in
  `<queries>` is a query of another app, not a provider Nova declares.
- **Task affinities** of the strict and prayer lock screens: now `${applicationId}.strict` / `.prayer`, so the two
  apps' lock screens can't share a task.
- **Self-updater** (`Updater.schedule`, `backgroundCheck`, `checkAndInstall`): no-op in dev; the button says
  "Nova Dev doesn't update itself".

## Safe by default: dev-only opt-ins (`core/DevIsolation.kt`)

Integrations that share something phone-wide with the real Nova are **off in Nova Dev** unless named when building:

```powershell
gradle :app:assembleDev                                    # everything below off
gradle :app:assembleDev -PnovaDevOptIns=browser,background # only these on
gradle :app:assembleDev -PnovaDevOptIns=all                # all on (not recommended on the owner's phone)
```

| Opt-in | Off in Nova Dev by default | Shared resource / why |
|---|---|---|
| `browser` | Edge bridge server (`BrowserBridge.start`, from `AssistantApp` and `NotificationReader`) | Nova listens on `127.0.0.1:47613`, the port hard-coded in the Edge extension (`extensions/edge/background.js`). If Nova Dev took it first, the real Nova would lose browser control and its Edge site blocking. Opted in, Nova Dev listens on **47614**; point a test copy of the extension there |
| `vpn` | DNS filter VPN service (`DnsFilterVpn.onStartCommand` stops itself) | Android runs one VPN at a time: Nova Dev's would replace Nova's family filter. (It is also already unreachable while Nova Dev isn't device owner) |
| `autoreply` | `AutoReply.enabled()` is false and `AutoReply.send()` refuses (also covers modules' `reply.send`) | Both apps would answer the same WhatsApp message |
| `telegram` | `TgShield.start()` refuses with a clear error | A second Telegram session on the owner's account |
| `background` | Jobs at app start and after boot (`AppGraph.startBackground`, `ReminderReceiver`): prayer alarms and lock, strict-mode schedule, focus rules, place tracking, weekly / Nova / health reports, proactive notes, teacher, accessibility keep-on (`BankPause`), browser policy and the start-up device rules | Double adhan notifications and locks, double location tracking, double reports, fights over accessibility and policies |

Always on in Nova Dev (own data only): chat, AI providers, memory, the user's own reminders, modules (downloaded
into Nova Dev's own storage), files, voice.

In `release` and `debug` every check returns "allowed", the bridge port is 47613 and files go to `Download/Nova/`, so
the real Nova is unchanged (unit test `DevIsolationTest`, and the release manifest is identical to `main`'s).

## Other shared things, checked

| Resource | Result |
|---|---|
| Broadcast actions `com.myassistant.app.*` | All sent with an explicit component or `setPackage`: no cross-delivery |
| FileProvider | `${applicationId}.files`; `androidx-startup` provider is also per package |
| Shared Downloads folder | Nova Dev writes to `Download/Nova Dev/` instead of `Download/Nova/` (`NovaFiles`, `EdgeExtension`) |
| Self-updater | Off in Nova Dev (would install the real release) |
| Device admin | `DeviceOwner.isOwner()` false in Nova Dev; the phone already has Nova as device owner |
| Module updates | Downloaded into each app's own storage: no clash |
| Accessibility service, notification listener, default assistant, share targets | Separate entries named "Nova Dev"; nothing happens until the user grants them in Android settings. Grant them to Nova Dev only to test those features |
| WorkManager jobs, alarms | Per package. The phone-acting ones are behind `background` (above); reminder re-arming stays on because it only touches Nova Dev's own reminders |
| Google sign-in | Tied to package and key in the Google Cloud project: not expected to work in Nova Dev |
