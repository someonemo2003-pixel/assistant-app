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

## Things that still act on the phone in Nova Dev (turn them off there)

Nova Dev starts with empty settings, but these features can still do real things if they are switched on in it:

- **Prayer reminders** are scheduled on start (`Prayers.scheduleNext`): expect a second adhan notification. The
  prayer lock needs saved lock places, which a fresh Nova Dev doesn't have.
- **Accessibility / screen control** and **notification access**: grant them to Nova Dev only to test those features.
  With notification access, auto-reply in Nova Dev would answer messages too.
- **DNS filter VPN**: Android allows one VPN at a time; starting it in Nova Dev would stop the real Nova's.
- **Telegram shield**: separate TDLib data. Linking it in Nova Dev starts a second Telegram session.
- **Google sign-in** (Gmail, Tasks) is tied to the package name and signing key in the Google Cloud project, so it is
  not expected to work in Nova Dev unless a client for `com.myassistant.app.dev` is added there.
- Device-owner features (app blocking, protection lock, removing users) do nothing in Nova Dev.
