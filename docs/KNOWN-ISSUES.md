# Known issues, technical debt and performance notes

Found while preparing the handover (December 2026). Each item names where it lives.

## Security
1. **Telegram app id fallback in the build file.** `app/build.gradle.kts` falls back to a hard-coded `TG_API_ID` and
   `TG_API_HASH` when the environment variables are not set. They are in git history. Recommended: rotate the hash at
   my.telegram.org, keep it only in Actions secrets, and make local builds use `0` (the app then asks the user for
   their own).
2. **TDLib database is not encrypted.** `telegram/TgShield.kt` sets `databaseEncryptionKey = ByteArray(0)`. It sits
   in app-private storage, and app backup is off, but a Keystore-derived key would be safer.

## Build and CI
3. **No Gradle wrapper** in the repo. Developers must install Gradle 9.9.3 by hand (`DEVELOPMENT.md`). Adding
   `gradlew` pinned to 9.9.3 would remove a setup step.
4. **CI on branches.** `build.yml` runs only on `main`, `v*` tags and manual runs, and a manual run publishes a
   release (`v0.<run>`). Since Phase 3, `pr-check.yml` checks pull requests without publishing; pushes to branches
   without a PR are still unchecked.
4b. **Full lint fails on `main`** with 13 errors (`MissingPermission`, `NewApi`, `RememberReturnType`); list in
   `TESTING.md`. Release builds pass because `lintVitalRelease` doesn't flag them. **Fixed on branch
   `claude/fix-old-lint-errors`** (0 errors there, `TESTING.md`), which also makes full lint blocking in `pr-check.yml`.
5. **Unreachable "build branch" logic** in `build.yml` (`claude/build-*`): the trigger never fires for those
   branches. Either add them to `on.push.branches` or delete the steps.
6. **TDLib is required to compile** but is not in the repo; local builds must download `tdlib.zip` first.
7. `settings.gradle.kts` still declares Mozilla's Maven repository for GeckoView, but no GeckoView dependency is
   used (Nova's own browser was removed; pages open in Edge Canary).
8. `targetSdk = 35` while `compileSdk` is 37.2. Raising the target needs a behaviour review (foreground services,
   exact alarms, background location).
9. Only `arm64-v8a` is packaged: Nova won't install on 32-bit-only or x86 emulators.

## Testing
10. No instrumented tests and no UI tests in the repo. The Lunar Soul screens were checked with Robolectric
    screenshots in a scratch copy that is not committed (RTL, LTR, 150 % font; `TESTING.md`). Dialogs, popups and
    the lock-screen activities were not captured that way.
11. Not verified on a real phone for PR #31: voice and the orb's per-word pulse (depends on the TTS engine calling
    `onRangeStart`), file picking, Google sign-in, Strict and Prayer lock screens, blur smoothness, the + menu and the
    model sheet.

## Code
12. Large files: `ui/AppViewModel.kt` (~700 lines), `agent/Agent.kt` (~540), `admin/DeviceOwner.kt` (~540). Splitting
    by concern would ease changes.
13. `ui/BrowserScreen.kt` and `Screen.Browser` remain while `Screen.Web` now redirects to Edge Canary; check whether
    the browser screen is still reachable and needed.
14. The thinking line (`WorkingLine` in `ui/chat/lunar/ChatBubbles.kt`, which Harbor uses too, and in `ui/chat/universe/ChatBubbles.kt`) computes seconds from `AgentStatus.startedAt`; if it shows
    before `AgentStatus.start()` runs, the count is measured from 0 and is huge. Seen in test renders only.
15. Navigation is a single `vm.screen` value with no back stack (`ui/AppRoot.kt`).

## Performance
16. Many always-on pieces: accessibility service, notification listener, DNS VPN, location foreground service,
    several WorkManager jobs (one every ~15 minutes). Watch battery reports when adding more.
17. Haze blur costs GPU time. It is used only on floating surfaces over a still sky; don't animate anything under
    glass. Dialogs and sheets use a tinted veil, not real blur.
18. The meaning model is about 200 MB (downloaded once) and runs on the CPU with ONNX Runtime; `Recall` indexes
    new items in the background.
19. The Nova Orb animates every frame while visible (top bar, voice panel, empty chat). Each is a small layer and it
    stops when animations are disabled, but keep the number of live orbs low (answers use a still mini-moon).
