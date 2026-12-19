# Roadmap and status

The phases come from the owner's master handover. The live plan and task ledger are in `NOVA-STATUS.md` (root of
`main`), which replaces this table's ordering from phase 4 on: Nova Dev device tests, fixes, merges, one release, then
feature development. Update the status column when a phase moves, with the date and
where the evidence is.

| Phase | Goal | Status (2026-12-19) | Evidence / what's left |
|---|---|---|---|
| 0 | Security investigation and containment planning | **Closed technically 2026-12-19; owner decision D-1 pending** | v7.7.31 and v7.7.24 share one certificate (SHA-256 `6c3dd021…2109ed`, v2 only). Rotation tested on an API 33 emulator: old-key APKs refused after rotation, data and Device Owner kept. Recommendation: rotate with the first release (`NOVA-STATUS.md`, track K) |
| 1 | Development environment stabilisation (owner's Windows PC) | **Not done**. Needs the owner's machine | `DEVELOPMENT.md` has the exact versions. Open items below |
| 2 | Reproducible stable baseline and full test verification | **Done in the cloud** for `main` 7462f04 | `TESTING.md`: 77 tests (75 pass, 2 skipped), debug and R8 release build pass, full lint has 13 pre-existing errors. Repeat on the PC once Phase 1 is done |
| 3 | Isolated Lunar Soul takeover and validation | **Done in the cloud** for PR #31 | `TESTING.md`: same tests and builds pass, no new lint errors, diff review shows no business-logic change, 3 fixes made (prayer button accessibility, large-font clipping, unused colour). Rendered in RTL, LTR and 150 % font |
| 4 | Functional regression testing | Not started. Checklist ready | `DEVICE-TEST-PLAN.md`, run in Nova Dev (PR #37) on the owner's phone |
| 5 | Physical-device testing | Not started | Voice and orb pulse, files, sign-in, lock screens, blur smoothness, battery, upgrade with data |
| 6 | Performance, battery, memory, API efficiency | Not started | Ideas in `KNOWN-ISSUES.md` (performance section) |
| 7 | Incremental architecture and maintainability | Not started | Split `AppViewModel`, `Agent`, `DeviceOwner`. The 13 lint errors are fixed on `claude/fix-old-lint-errors` (separate PR, not merged) |
| 8 | Controlled release preparation, owner approval | Not started | Merge PR #31 only with owner approval; publish with a `v*` tag or `[release vX]` (`RELEASES.md`) |

## Security findings (from the owner's handover; status here is what the repo shows)

| Id | Finding | Repo evidence checked in the cloud | Next step |
|---|---|---|---|
| SEC-01 | Signing material committed in the past | Confirmed by file names in history: `app/signing/assistant.keystore` was committed (Nov–Dec 2026) and later deleted; the repo is public, so it stays downloadable from history. Whether it is the release key was not checked (rules forbid opening it). Today `.gitignore` excludes `*.keystore`/`*.jks` | Treat as exposed: rotate with APK v3.1 key rotation (PR #33, `docs/KEY-ROTATION.md`), which keeps data and refuses old-key APKs on Android 13+. Owner decision D-1 |
| SEC-02 | Telegram API id/hash fallback in the build file | Confirmed: `app/build.gradle.kts` falls back to hard-coded values when `TG_API_ID`/`TG_API_HASH` are unset | Any app id shipped in an APK can be extracted from it, so treat it as public. Removing the fallback only stops it appearing in the repo; whether to change the app id is the owner's call |
| SEC-03 | Possible gaps between documented confirmations and agent/module behaviour | Not reviewed here. `Tool.needsConfirmation(args, ctx)` lets a tool decide per call; modules can't call tools that need approval (`modules/README.md`) | Dedicated authorization review; keep behaviour until then |
| SEC-04 | TDLib database not encrypted | Confirmed: `telegram/TgShield.kt` passes `databaseEncryptionKey = ByteArray(0)` | Needs a migration that keeps existing Telegram sessions; design and test before changing |

## Phase 1 open items (owner's PC)

- The owner's PC has Gradle 9.9.4; CI uses 9.9.3. Either is fine for this project, but pin one.
- Untracked Gradle wrapper files on the PC reference Gradle 9.6.0. Don't commit them as is: generate a wrapper for
  the pinned version instead (`gradle wrapper --gradle-version 9.9.3`), with the owner's approval, and note that it
  will collide with the untracked files on the PC.
- The project sits inside OneDrive. Gradle's `build/` and `.gradle/` folders under sync can slow builds and lock
  files; moving the working copy outside OneDrive (or excluding those folders) is worth testing.
- With 8 GB RAM, `org.gradle.jvmargs=-Xmx4g` (`gradle.properties`) plus the Kotlin daemon is tight. Measure before
  changing.
- Make `JAVA_HOME` and `PATH` permanent for JDK 21 and Gradle.

## CI

- `.github/workflows/pr-check.yml` (added in Phase 3): on pull requests to `main`, runs unit tests and an unsigned R8
  release build, then full lint (report-only on PR #31; blocking on `claude/fix-old-lint-errors`, where the 13 errors
  are fixed). It has read-only permissions, uses no secrets, and cannot publish.
  It first runs when a pull request is opened or updated after this file is on the PR's branch.
- `build.yml` is unchanged: it still publishes on `v*` tags, `[release vX]` in a `main` commit, or a manual run.
