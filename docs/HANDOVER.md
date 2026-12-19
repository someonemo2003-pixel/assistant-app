# Nova engineering handover

**Live status and plan:** `NOVA-STATUS.md` at the root of `main`. It holds the task ledger and the master plan to
the start of feature development. Read it first; it wins over the status notes below.

Start here. Each topic has its own file in `docs/`; all of them describe the code as it is on the PR #31 branch
(`claude/project-thread-wx0oey`, December 2026).

| Topic | File |
|---|---|
| Architecture, stack, AI providers and routing, agent, tools, memory, background services, modules, updates | [ARCHITECTURE.md](ARCHITECTURE.md) |
| Exact SDK, Kotlin, Gradle and JDK versions; Windows 11 setup; build, test, debug, install | [DEVELOPMENT.md](DEVELOPMENT.md) |
| Permissions, secrets, sensitive data storage | [SECURITY.md](SECURITY.md) |
| Lunar Soul design system and animation architecture | [DESIGN-SYSTEM.md](DESIGN-SYSTEM.md) |
| Release workflow and GitHub Actions | [RELEASES.md](RELEASES.md) |
| Known bugs, technical debt, performance concerns | [KNOWN-ISSUES.md](KNOWN-ISSUES.md) |
| Test results actually run (baseline and PR #31) | [TESTING.md](TESTING.md) |
| Phases, security findings, status | [ROADMAP.md](ROADMAP.md) |
| Phone test checklist for Nova Dev (plan phase 4) | [DEVICE-TEST-PLAN.md](DEVICE-TEST-PLAN.md) |
| Installing Nova on a friend's phone (Arabic, end users) | [SETUP-friends.md](SETUP-friends.md) |
| Writing modules | [../modules/README.md](../modules/README.md) |
| Short rules for coding agents | [../AGENTS.md](../AGENTS.md) |

## Current status

- **Released**: v7.7.31 (`main`, merge `7462f04`), published through `build.yml` and installed phones self-update
  from it.
- **Open**: PR #31, the Lunar Soul visual redesign. It changes the presentation layer only: Material3, Material
  icons and Lottie are removed and replaced by `ui/lunar`; IBM Plex Sans Arabic replaces Google Sans; new moon
  launcher icon and splash; Nova Orb. The single non-UI change is `Speaker.beat` in `voice/Voice.kt` (a counter
  bumped in TTS `onRangeStart`) that drives the orb's speaking pulse.
  - Checkpoint before the refined pass: commit `c5b3684`. Stage commits after it: `9786aa2` (orb), `859ac91` (sky,
    glass, composer), `4eb10ce` (controls), `6edc19a` (handover docs), then the Phase 3 validation commit.
  - Phases 2 and 3 were run in the cloud on 2026-12-19: see `TESTING.md` and `ROADMAP.md`.
  - Verified in this environment: `compileDebugKotlin`, `testDebugUnitTest`, `assembleDebug`, `assembleRelease`
    (R8) all pass; screens rendered with Robolectric in Arabic and English.
  - Not yet verified on a phone: see `KNOWN-ISSUES.md` item 11.
- **Test APK for PR #31**: a debug build of the branch. It is signed with a debug key, not Nova's release key, so it
  installs on a phone without Nova, or after uninstalling Nova (back up first; keys must be re-entered). See
  `DEVELOPMENT.md` §5.

## Recommended next steps

1. Test PR #31 on a real phone (voice, orb pulse, files, sign-in, lock screens, blur, menus and sheets), then merge
   and publish with a tag or `[release vX]` (see `RELEASES.md`).
2. Rotate the Telegram API hash and remove the hard-coded fallback (`KNOWN-ISSUES.md` item 1).
3. Add a pull-request CI workflow that runs `testDebugUnitTest assembleRelease` without publishing, and either fix or
   remove the `claude/build-*` path.
4. Commit a Gradle wrapper pinned to 9.9.3.
5. Add a small UI test suite (Robolectric screenshots or Compose UI tests) for the chat, settings and setup screens.
6. Encrypt the TDLib database with a Keystore-derived key.
7. Split `AppViewModel`, `Agent` and `DeviceOwner` by concern.
