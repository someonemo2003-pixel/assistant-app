# Known issues, technical debt and performance notes

Found while preparing the handover (December 2026). Each item names where it lives.

## Security
1. **Old Telegram app id in git history.** The hard-coded `TG_API_ID` / `TG_API_HASH` fallback is gone from
   `app/build.gradle.kts`, but the old values are still in the history of this public repo. Changing the app id at
   my.telegram.org is the owner's decision.
2. **TDLib database is not encrypted by default.** The encryption code is in `telegram/TdCrypto.kt`, off unless built
   with `-PnovaTdlibEncrypt=true`; its emulator tests are still to do (`SEC-04-TDLIB-ENCRYPTION.md`).

## Build and CI
3. **No Gradle wrapper** in the repo. Developers must install Gradle 9.9.3 by hand (`DEVELOPMENT.md`). Adding
   `gradlew` pinned to 9.9.3 would remove a setup step.
4. **CI on branches.** `build.yml` runs only on `main`, `v*` tags and manual runs, and a manual run publishes a
   release (`v0.<run>`). Since Phase 3, `pr-check.yml` checks pull requests without publishing; pushes to branches
   without a PR are still unchecked.
5. **Unreachable "build branch" logic** in `build.yml` (`claude/build-*`): the trigger never fires for those
   branches. Either add them to `on.push.branches` or delete the steps.
6. **TDLib is required to compile** but is not in the repo; local builds must download `tdlib.zip` first.
7. `targetSdk = 35` while `compileSdk` is 37.2. Raising the target needs a behaviour review (foreground services,
   exact alarms, background location).
8. Only `arm64-v8a` is packaged: Nova won't install on 32-bit-only or x86 emulators.

## Testing
9. No instrumented tests and no UI tests in the repo. The Lunar Soul screens were checked with Robolectric
    screenshots in a scratch copy that is not committed (RTL, LTR, 150 % font; `TESTING.md`). Dialogs, popups and
    the lock-screen activities were not captured that way.
10. No recorded phone check of the individual items (v7.7.32 was reported as working in general): voice and the orb's per-word pulse (depends on the TTS engine calling
    `onRangeStart`), file picking, Google sign-in, Strict and Prayer lock screens, blur smoothness, the + menu and the
    model sheet.

## Code
11. Large files: `ui/AppViewModel.kt` (~750 lines), `agent/Agent.kt` (~620), `admin/DeviceOwner.kt` (~540). Splitting
    by concern would ease changes.
12. The thinking line (`WorkingLine` in `ui/chat/lunar/ChatBubbles.kt`, which Harbor uses too, and in `ui/chat/universe/ChatBubbles.kt`) computes seconds from `AgentStatus.startedAt`; if it shows
    before `AgentStatus.start()` runs, the count is measured from 0 and is huge. Seen in test renders only.
13. Navigation is a single `vm.screen` value with no back stack (`ui/AppRoot.kt`).

## Performance
14. Many always-on pieces: accessibility service, notification listener, DNS VPN, location foreground service,
    several WorkManager jobs (one every ~15 minutes). Watch battery reports when adding more.
15. Haze blur costs GPU time. It is used only on floating surfaces over a still sky; don't animate anything under
    glass. Dialogs and sheets use a tinted veil, not real blur.
16. The meaning model is about 200 MB (downloaded once) and runs on the CPU with ONNX Runtime; `Recall` indexes
    new items in the background.
17. The Nova Orb animates every frame while visible (top bar, voice panel, empty chat). Each is a small layer and it
    stops when animations are disabled, but keep the number of live orbs low (answers use a still mini-moon).
