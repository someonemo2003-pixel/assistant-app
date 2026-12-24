# Developing Nova (Windows 11)

These are the exact versions the project builds with today. They come from `build.gradle.kts`,
`app/build.gradle.kts` and `.github/workflows/build.yml`.

| Tool | Version | Where it is set |
|---|---|---|
| JDK | 17 or newer; CI uses **Temurin 21** | `build.yml` (`java-version: '21'`); bytecode target 17 in `app/build.gradle.kts` |
| Gradle | **9.9.3** | `build.yml` (`gradle-version: '9.9.3'`). The repo has **no Gradle wrapper**, so install this version yourself |
| Android Gradle Plugin | 9.5.3 | `build.gradle.kts` |
| Kotlin | 2.4.21 | `build.gradle.kts` |
| Android SDK platform | **android-37.2** (`compileSdk = release(37) { minorApiLevel = 2 }`) | `app/build.gradle.kts` |
| Build tools | 37.0.0 (AGP picks it) | |
| targetSdk / minSdk | 35 / 33 | `app/build.gradle.kts` |
| ABI | `arm64-v8a` only | `app/build.gradle.kts` |

## 1. Install the tools

1. **JDK 21**: install Eclipse Temurin 21 (MSI). Tick "Set JAVA_HOME". Check in a new terminal: `java -version`.
2. **Android Studio** (latest stable). In *Settings → Languages & Frameworks → Android SDK* install:
   - *SDK Platforms*: Android API 37.2 (show package details if it is not listed at the top level).
   - *SDK Tools*: Android SDK Build-Tools 37, Android SDK Platform-Tools, Android SDK Command-line Tools.
   Note the SDK path (usually `C:\Users\<you>\AppData\Local\Android\Sdk`).
3. **Gradle 9.9.3**: download the binary zip from gradle.org, unzip to `C:\gradle\gradle-9.9.3`, add
   `C:\gradle\gradle-9.9.3\bin` to `PATH`. Check: `gradle --version`.
   (Or generate a wrapper once with `gradle wrapper --gradle-version 9.9.3` and use `gradlew.bat`; the wrapper is
   not committed today.)
4. **Git** for Windows, and optionally the **GitHub CLI** (`gh`) for downloading release assets.
5. Add `platform-tools` (for `adb`) to `PATH`.

## 2. Get the code and the native Telegram library

```powershell
git clone https://github.com/someonemo2003-pixel/assistant-app.git
cd assistant-app
```

Create `local.properties` in the repo root (it is git-ignored):

```properties
sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
```

The build compiles against TDLib (`app/tdlib/java` and `app/tdlib/libs`, git-ignored). Without it the Kotlin compile
fails. Download `tdlib.zip` from the release named `tdlib-<first 7 characters of TDLIB_COMMIT>` (the commit is in
`.github/workflows/tdlib.yml`; today `tdlib-d18edaa`) and unzip it into `app/`:

```powershell
$c = (Select-String -Path .github\workflows\tdlib.yml -Pattern 'TDLIB_COMMIT: (\w+)').Matches[0].Groups[1].Value
gh release download "tdlib-$($c.Substring(0,7))" -p tdlib.zip -R someonemo2003-pixel/assistant-app -D $env:TEMP
Expand-Archive "$env:TEMP\tdlib.zip" -DestinationPath app
```

You should now have `app\tdlib\java` and `app\tdlib\libs\arm64-v8a`.

## 3. Build

```powershell
gradle :app:compileDebugKotlin     # fast compile check
gradle :app:assembleDebug          # app\build\outputs\apk\debug\app-debug.apk
gradle :app:assembleRelease        # R8-minified; unsigned unless a signing key is configured
```

**Signing.** CI signs with the project's fixed key from repo secrets (`SIGNING_KEYSTORE_BASE64`,
`SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Locally, `app/build.gradle.kts` uses
`app/signing/assistant.keystore` (git-ignored) plus the `SIGNING_*` environment variables if both exist. Without
them, debug builds use Android's debug key and release builds are unsigned. Never commit a keystore or password.

**Telegram app id.** `TG_API_ID` / `TG_API_HASH` come from environment variables (CI secrets). If unset, the build
has no app id (`0` and an empty hash), and the Telegram shield asks for the user's own.

## 4. Test

```powershell
gradle :app:testDebugUnitTest
```

JUnit tests live in `app/src/test` (fast parser, templates, slash commands, chat paging, module manifests and
signatures, command guard, report schedule, update download, typewriter and more). `GemmaModelTest` compares the
on-device embedding code with reference data; it needs `GEMMA_TEST_DIR` (CI prepares it with
`tools/ci/gemma_ref.py`) and is skipped without it.

`BenchTest` (`app/src/test/.../bench`) is Nova's benchmark: Egyptian Arabic requests through the real agent, tool choice,
router and memory, with a made-up model and tools, so it needs no internet, key or phone. Every case is a test, so a change
that breaks one fails the pull request. The test output ends with the score. Add a case to `Fixes.kt` with each fix. It
doesn't measure how good a real model's answers are. Android's SQLite is replaced there by stand-ins in
`app/src/test/java/android` on top of `sqlite-jdbc`.

```powershell
gradle :app:testDebugUnitTest --tests "*Bench*"
```

There are no instrumented (on-device) tests and no UI screenshot tests in the repo.

## 5. Install and debug on a phone

1. On the phone: *Developer options → USB debugging* on. Connect, accept the prompt. `adb devices` should list it.
2. Install: `adb install -r app\build\outputs\apk\debug\app-debug.apk`.
   - An APK signed with a different key than the installed Nova **will not install over it**
     (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Debug builds made without the project key are like that. Use a second
     phone, or back up first (Settings → backup; API keys and the Gmail password are not in the backup and must be
     typed again), uninstall, install, restore.
   - If Nova is the device owner, it protects itself from being uninstalled. Test on a phone where it is not.
3. Logs: `adb logcat --pid=$(adb shell pidof com.myassistant.app)` (PowerShell: run `adb shell pidof
   com.myassistant.app` first and paste the number).
4. Debug from Android Studio: *File → Open* the repo, let it sync, pick the `app` configuration, Run or Debug.
5. Device owner (optional, for blocking features), on a phone with **no accounts** added:
   `adb shell dpm set-device-owner com.myassistant.app/.admin.AdminReceiver`. It cannot be undone from the
   app, and Nova is meant for the owner's own phone only.

## 6. Everyday rules

- Keep the UI on Lunar components (`ui/lunar`); do not add Material (`AGENTS.md`).
- Keep strings short, Egyptian Arabic; the UI is forced RTL, English text lays itself out LTR.
- Run `testDebugUnitTest` and `assembleRelease` before pushing: R8 runs only in release builds.
- Do not push to `main` with `[release vX]` in the message unless you mean to publish (see `RELEASES.md`).
