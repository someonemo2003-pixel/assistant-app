# NOVA-STATUS: the shared task ledger and plan for Claude and Codex

**Read this whole file before doing any work on NOVA.** It is the single shared record between Claude (cloud),
Codex (owner's PC) and Claude Code on the owner's PC, so nothing gets done twice.

## Rules for using this file (all agents)

**Who writes this file:** only Claude (cloud). Codex and Claude Code on the PC **read it only**. Codex's push to
`main` was refused with 403 on 2026-12-19, so the PC agents don't commit or push it at all. They report through the
owner, and Claude updates the ledger from those reports.

1. **Before any work (PC agents):** `git fetch origin`, then read the latest copy: `git show origin/main:NOVA-STATUS.md`.
   Find your next step: the first row with status `todo` whose owner is you and whose "needs" are `done`.
   - If a row you need is `in progress` by someone else, ask the owner.
   - Don't edit the file, not even locally. A local copy only gets out of date.
2. **Claiming and reporting:**
   - Tell the owner which step you're starting, in one line. The owner pastes it to Claude, who marks the step
     `in progress`.
   - When you finish, send a result in the plan's section 3.3 format. Claude sets `done`, `failed` or `blocked`
     and fills in "Result / evidence".
   - Never report `done` for something that wasn't actually run and checked.
3. **Claude's own updates:**
   - Claude changes only `NOVA-STATUS.md`, straight on `main` (approved by the owner for this file only).
   - The commit message starts with `status:` and ends with `[skip ci]`. `[skip ci]` keeps `build.yml` from running;
     its `cancel-in-progress` would otherwise cancel a running release build.
   - The message never contains `[release`, and no other file goes in the same commit.
4. **Everything else still follows the plan's rules** (section 2 below). This file grants no other permission: no
   merges, releases, tags, secrets, keys or app changes without the owner's explicit approval.
5. **New work:** a step that uncovers new work goes to Claude, through the owner, as a section 3.2 request. Claude
   adds the row.
6. **Never write here:** secret values, passwords, keystore contents, private keys, the `TG_API_*` values, or
   personal data. Fingerprints of public certificates are fine.
7. **Every prompt Claude writes for Codex is labelled for the owner** with how heavy it is: سهل (easy), متوسط
   (medium) or تقيل (heavy). The owner picks the Codex model and reasoning level from that label.

Status values: `todo`, `in progress`, `done`, `failed`, `blocked`, `waiting` (on an approval), `skipped`.

## Task ledger

| Id | Task | Owner | Needs | Status | Result / evidence | Updated |
|---|---|---|---|---|---|---|
| C.0 | Cloud phases 2–3, PRs #31–#39, combined check | Claude | – | done | 86 tests (84 pass, 2 skipped), lint 0 errors on #38+A+B+C (local); see plan 4.2 | 2026-12-19 Claude |
| 0.1 | Certificate comparison of public APKs (public facts only) | Codex | – | done | PASS. v7.7.31 and v7.7.24: same cert SHA-256 `6c3dd021a8f1a67c817b93bba7641c7818c92b9429a2698f731f176adf2109ed`, v2 only, both verify | 2026-12-19 Codex (logged by Claude) |
| 0.2C | Rotation keeps Device Owner and data (API 33) | Codex | – | done | PASS with the earlier script `f4ace79`; logs in NOVA-Signing-Lab | 2026-12-19 owner |
| 0.2D | Android 11/12 rotation behavior | – | – | skipped | Phone is Android 16 | 2026-12-19 owner |
| 0.2E | Script-signed APKs install, also after a reboot | Codex | – | done | PASS (earlier script) | 2026-12-19 owner |
| 0.3 | Confirm the hardened `sign_rotated.sh` (`e0bad9d`) on an API 33+ emulator | Codex | 1.4 | done | PASS on API 33: hardened script exit 0; wrong-fingerprint run exit 2, no output; rotated update OK, sentinel data kept; old-only refused (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Codex used Linux build-tools in Git Bash because `apksigner.bat` failed the -x check (fixed in `5212657` on #33); test APK had native libs removed for x86_64; chat/memory not checked in UI | 2026-12-19 Codex (logged by Claude) |
| 0.4 | Phase 0 closing report and ROADMAP/SECURITY docs | Claude | 0.1, 0.3 | done | `PHASE-0-REPORT.md` in Claude project files; ROADMAP on #31 (`d0629aa`). Finding: `app/signing/assistant.keystore` was committed to this public repo (Nov–Dec 2026, later deleted). Recommendation: D-1 = treat as exposed, rotate with the first release | 2026-12-19 Claude |
| 0.5 | D-1: is the current key compromised? | Owner | 0.4 | done | Owner decided D-1 = **exposed**: change the key with the first release (decision card, 2026-12-19). Phase 0 closed. Track K is now a gate before step 7.2 | 2026-12-19 Owner (logged by Claude) |
| 1.1 | `git fetch`, save `git status --short` | Codex | – | done | PASS. Untracked `.kotlin/`, `gradle/`, `gradlew`, `gradlew.bat` preserved; list saved in lab notes | 2026-12-19 Codex (logged by Claude) |
| 1.2 | `setup-dev.ps1` dry run from the `C:\nova\winsetup` worktree | Codex | 1.1 | done | PASS (dry run, exit 0). Problems: invalid `JAVA_HOME` (JDK 21 present); Gradle 9.9.3 missing. TDLib missing in the winsetup worktree (expected). SDK 37.2 and build-tools 37 OK; 8 GB RAM warning | 2026-12-19 Codex (logged by Claude) |
| 1.3 | A-1, then `-Apply -InstallMissing -Persist`; java 21, gradle 9.9.3, adb | Owner → Codex | 1.2 | done | A-1 approved. JDK 21, Gradle 9.9.3, adb OK in a new shell; old env saved to `%USERPROFILE%\nova-env-backup-20261219-224416.txt`. Deviation: `-InstallMissing` stopped at the Gradle checksum on PowerShell 5.1 (`[System.Byte]`…`Trim`); the official SHA-256 matched, the zip was extracted by hand, then `-Apply -Persist` ran. Script fixed in `50f2426` on #36 | 2026-12-19 Codex (logged by Claude) |
| 1.4 | Worktrees `C:\nova\main`, `preview`, `rotation` | Codex | 1.1 | done | PASS. `C:\nova\main`, `preview` (`09359e6`), `rotation` (`e0bad9d`) created | 2026-12-19 Codex (logged by Claude) |
| 1.5 | TDLib and `local.properties` in the build worktrees | Codex | 1.3, 1.4 | done | TDLib and `local.properties` in `C:\nova\main` and `C:\nova\preview` | 2026-12-19 Codex (logged by Claude) |
| 1.6 | Report OneDrive, RAM, Gradle-on-PATH, wrapper files, daemon issues | Codex | 1.2 | done | Repo is inside OneDrive; 8 GB RAM; untracked Gradle 9.6.0 wrapper; Gradle not on PATH; Kotlin daemon not tested yet. Worktrees under `C:\nova\` avoid OneDrive | 2026-12-19 Codex (logged by Claude) |
| 1.7 | Fix `setup-dev.ps1` issues found on Windows (PR #36) | Claude | 1.2 | done | `setup-dev.ps1` needed no change. The Windows issue was in `sign_rotated.sh`/`check_signing_continuity.sh` (`apksigner.bat`), fixed in `5212657` on #33 (22/22 tests pass) and merged into #38 | 2026-12-19 Claude |
| 2.1 | Refresh draft PR #38 with `e1ad850`, `e0bad9d`, `2b85871` | Claude | – | done | #38 at `d604def` (code), then `09359e6` (docs-only merge of #31's new docs). Cloud on `d604def`: 86 tests (84 pass, 2 skipped), assembleRelease and assembleDev pass, lint 0 errors, 204 warnings. For PC step 1.4, either head is fine | 2026-12-19 Claude |
| 2.2 | New Nova Dev APK from refreshed #38 (old `nova-dev-combined-31-37.apk` is obsolete: don't install it) | Claude | 2.1 | in progress | |  2026-12-19 Claude |
| 2.3 | Final review of #31–#39 at current heads | Claude | – | done | Re-read #33, #35, #37 diffs; secret scan of all PR diffs: no key, password or `TG_*` value added; every PR mergeable; #34 reads `TG_*` only from env (unset gives 0 and ""). No new issues | 2026-12-19 Claude |
| 2.4 | `docs/DEVICE-TEST-PLAN.md` with expected results | Claude | – | done | `docs/DEVICE-TEST-PLAN.md` on #31 (`8ac3709`), merged into #32 (`efa46b8`) and #38 (`09359e6`) | 2026-12-19 Claude |
| 2.5 | Release notes draft and exact merge/release instructions | Claude | – | done | `RELEASE-PREP-v7.7.32.md` in Claude project files: merge order, Arabic release notes, tag command, checks. Note: build.yml writes a fixed release body (line 167) | 2026-12-19 Claude |
| 2.6 | Update HANDOVER/ROADMAP on #31 with this plan's status | Claude | – | done | HANDOVER and ROADMAP on #31 now point to NOVA-STATUS.md and the test plan (`8ac3709`) | 2026-12-19 Claude |
| 3.1 | PC baseline on `main`: 77 tests (75/2), 13 old lint errors expected | Codex | 1.5 | done | As expected: 77 tests (75 pass, 2 skipped); debug and release assemble; lintDebug 13 old errors (exit 1) | 2026-12-19 Codex (logged by Claude) |
| 3.2 | PC check of refreshed preview: exit 0, 86 tests, lint 0 errors expected | Codex | 2.1, 1.5 | done | Preview `d2a879e`: exit 0, 86 tests (84 pass, 2 skipped), release + dev + lint OK. Transient Kotlin daemon connection errors, build still succeeded. About 30 min | 2026-12-19 Codex (logged by Claude) |
| 3.3 | Build Nova Dev on the PC; record SHA-256 | Codex | 3.2 | done | `C:\nova\preview\app\build\outputs\apk\dev\app-dev.apk`, package `com.myassistant.app.dev`, SHA-256 `589087e63489366aa7e465e4ddbfad1586f09cbac5ba77b7759cf09129bb62a9`. Use this one on the phone | 2026-12-19 Codex (logged by Claude) |
| 4.0 | A-2: approve installing Nova Dev on the phone | Owner | – | done | A-2 approved by the owner | 2026-12-19 Owner (logged by Claude) |
| 4.1 | Install Nova Dev; real Nova and device owner untouched | Codex | 3.3, 4.0 | done | Owner reports Nova Dev installed (PC build, SHA-256 `589087e6…62a9`). Codex: install `Success` (exit 0); both `com.myassistant.app` and `.dev` listed; device owner still `com.myassistant.app`; no errors | 2026-12-19 Owner (logged by Claude) |
| 4.2 | Device checklist in Nova Dev (plan phase 4); the owner taps through the checklist; Codex only for adb if needed | Owner (+ Codex) | 4.1, 2.4 | done | Owner: "كله تمام" — all checklist items fine on the phone | 2026-12-19 Owner (logged by Claude) |
| 5.0 | A-3: confirm the `TG_API_ID`/`TG_API_HASH` secrets exist (names only) | Owner | – | done | Owner added `TG_API_ID` and `TG_API_HASH` (the same values as the current fallback) on 2026-12-19; screenshot before showed them missing | 2026-12-19 Owner (logged by Claude) |
| 5.1 | Fix failures from phases 3–4 | Claude | 3.x, 4.2 | done | No failures to fix. New owner request: remove the setup wizard → PR #40 (stacked on #31). Preview `8969bb8`: 86 tests (84 pass, 2 skipped), lint 0 errors | 2026-12-19 Claude |
| 5.2 | Re-test failed items | Codex | 5.1 | skipped | Nothing failed in phase 4 | 2026-12-19 Claude |
| 6.x | A-4, then merge #31, #40, #32, #35, #34, #37, #36, #39, #33; close #38 | Owner (Claude executes if asked) | 4.2/5.2, 5.0 | done | A-4 approved (decision card). Merged in order: #31 `d7db068`, #40 `510a8ed`, #32 `3e0677c`, #35 `07c94e3`, #34 `210cf5f`, #37 `7d97c61`, #36 `ec9d67e`, #39 `fe9f114`, #33 `8c218b9`. Code on `main` is identical to the tested preview (only NOVA-STATUS.md differs). #38 closed (its branch is kept until the owner says). `build.yml` on `8c218b9`: success, no release (latest still v7.7.31). Key rotation stays off | 2026-12-19 Claude |
| 7.1 | Version and release notes (draft in `RELEASE-PREP-v7.7.32.md`) | Claude | 6.x, K | done | v7.7.32; notes in `RELEASE-PREP-v7.7.32.md`; the in-app updater has no signature check of its own, so a rotated APK installs like any update | 2026-12-19 Claude |
| 7.2 | A-5: publish the release | Owner | 7.1 | done | Published by `11da56d` `[release v7.7.32]`; build.yml run 50548825257 success; release v7.7.32 is latest with `assistant-v7.7.32.apk` | 2026-12-19 Claude |
| 7.3 | Verify the published APK signature, version, SHA-256 | Claude | 7.2 | done | APK SHA-256 `2eb2e5df1f6f8dd165d37fb4ed967abd4a156718b42a9d216d9a0b47707c9680`, package `com.myassistant.app`, versionName 7.7.32, versionCode 190. Schemes v2, v3, v3.1. Signer for API 26–32: old `6c3dd0…`; API 33+: new `37595f…`. Lineage old→new, old has installed-data true, rollback false | 2026-12-19 Claude |
| 7.4 | A-6: update the real Nova through its updater; full real-device checks | Owner + Codex | 7.3 | done | Owner installed v7.7.32 on the phone and reports it works well; asked to skip the adb check. Individual items (device owner, VPN, lock screens, Telegram, Google) not separately reported | 2026-12-19 Owner (logged by Claude) |
| 7.5 | Final report; docs on `main` | Claude | 7.4 | done | Phases 0–7 closed. HANDOVER/ROADMAP on main still describe the pre-merge state; refresh them in the first development PR | 2026-12-19 Claude |
| G | **Gate G: feature development begins** (plan section 5, "GATE G") | All | 0.5, 3.x, 6.x, 7.5 | done | **Feature development is open as of 2026-12-19.** Loop: branch from main → Claude codes + PR (pr-check, blocking lint) → Nova Dev on the phone for checks → owner approves merge and each release | 2026-12-19 Claude |
| K | Track K: real key rotation (gate only if D-1 = compromised) | Owner | 0.5 | done | Rotation live from v7.7.32. K.5 (A-8 approved): PR #41 adds `.github/signing/rotation-required`; checked: v7.7.32 passes, v7.7.31 refused. #41 merged 2026-12-20 | 2026-12-20 Claude |
| K.1 | Owner (Codex may type, owner present): old keystore found and matches `6c3dd021…`; new key and lineage made; optional emulator dry run; backups (runbook steps 0–6) | Owner | 1.3 | done | PASS. Old key = v7.7.31 cert (yes). New cert SHA-256 `37595f46df4f570f017fc259b6890458f4602416f4323571ffba59bfede13fc1`. Lineage old→new, installed-data true, rollback false. Dry-run signing exit 0 (full APK). API 33 emulator (APK without native libs, same real keys and lineage): old install OK, rotated update OK, data kept, old-key update refused. Owner confirmed 2 backups. Test APKs deleted; no GitHub change | 2026-12-19 Codex (logged by Claude) |
| K.3 | A-7: GitHub secrets and variables per runbook step 7; `NOVA_KEY_ROTATION=on` last, after #33 is merged | Owner | K.1, 6.x | done | A-7 done by the owner (screenshots): secrets NEW_SIGNING_KEYSTORE_BASE64, NEW_SIGNING_STORE_PASSWORD, NEW_SIGNING_KEY_ALIAS, NEW_SIGNING_KEY_PASSWORD, SIGNING_LINEAGE_BASE64 added; old SIGNING_* and TG_* kept; variables NOVA_OLD_CERT_SHA256 `6c3dd0…`, NOVA_NEW_CERT_SHA256 `37595f…`, NOVA_KEY_ROTATION=on | 2026-12-19 Owner (logged by Claude) |
| S | Track S: SEC-04 implementation (needs D-4) | Claude/Codex | D-4 | in progress | D-4 decided as recommended (owner: do it). S.2 done: PR #42 merged 2026-12-20, behind `-PnovaTdlibEncrypt=true` (off by default, so not in releases); 92 tests (6 new), lint 0 errors. Next: S.3 emulator plan (Codex, heavy, needs a test Telegram account), then S.4 Nova Dev | 2026-12-20 Claude |
| C.1 | Full code cleanup (owner: remove all dead code) and release v7.7.33 | Claude | G | done | PR #43 merged (`9cd2cda`): dead functions, classes, write-only state, 22 always-true SDK checks, unused Lunar tokens and parts, unused resources and imports removed (65 files, -288 lines); no feature change. Local clean build: 92 tests (90 pass, 2 skipped), assembleRelease + assembleDev OK, launcher icons resolve, lint 0 errors (202→167 warnings). CI green. Published by `3cc70d2` `[release v7.7.33]`, run 50599771200 success; `assistant-v7.7.33.apk` versionCode 194, SHA-256 `13146dec…8dde`; v3.1 signer = new key (API 33+), v3.0 = old key (API 24–32); signing continuity check OK | 2026-12-20 Claude |
| C.2 | Looks to pick from (owner): Lunar Soul + Codex's Harbor redesign; release v7.7.34 | Claude | C.1 | done | Codex pushed `codex/lunar-observatory` (af6d255); Claude reviewed (UI only, features kept), added the theme system (Settings → المظهر, instant switch, Lunar Soul default and unchanged), PR #44 merged; 92 tests (90 pass, 2 skipped), release + dev builds OK, lint 0 errors. Owner asked to skip Nova Dev and release. Note: `nova_harbor.jpg` supplied by Codex, origin not recorded. Published by `04fc540` `[release v7.7.34]`, run 50610085851 success; `assistant-v7.7.34.apk` versionCode 196, SHA-256 `3c252584…d388`; v3.1 = new key, v3.0 = old key; continuity OK | 2026-12-20 Claude |
| C.3 | Third look "Pocket Universe" (كون صغير), built by Claude Code on owner's PC; release v7.7.35 | Claude | C.2 | done | Branch `claude/theme-universe` (4b9af19), PR #45 merged `816cd52`. UI only + 2 test files; Android 13+ only (hidden and falls back to Lunar Soul below). Cloud check: 102 tests (100 pass, 2 skipped), release + dev builds OK, lint 0 errors; Robolectric screenshots render the AGSL moon and rocket. Not tested on a real phone: performance, gyroscope, pinch. Published by `10739f4` `[release v7.7.35]`, run 50631900816 success; `assistant-v7.7.35.apk` versionCode 198, SHA-256 `e041b29e…80ce`; continuity OK. Owner then asked that the next release wait for the full cleanup (Claude Code on PC, branch `claude/cleanup-full`), one release after it | 2026-12-20 Claude |
| C.4 | Full code cleanup (Claude Code, `claude/cleanup-full`) + Pocket Universe visual fixes (ChatGPT, `fix/universe-visuals` a0b43c1: no banding rings, no reply scrim, moon placed around real content bounds, live motion); one release v7.7.36 | Claude | C.3 | done | Combined in PR #47 (two small conflicts resolved; PR #46 closed as superseded). Cloud check: 107 tests (105 pass, 2 skipped), release + dev builds OK, lint 0 errors; Robolectric screenshots show the fixes. Not tested on a real phone. Published by `f007566` `[release v7.7.36]`, run 50642295771 success; `assistant-v7.7.36.apk` versionCode 200, SHA-256 `2a60e5b0…792a`; continuity OK | 2026-12-20 Claude |
| C.5 | Pocket Universe polish (Claude Code, `claude/universe-polish` adef07f): every screen in the look, 26 space icons replacing emoji at display time, four new celestial bodies (Ice, Copper, Giant, Ocean); release v7.7.37 | Claude | C.4 | done | PR #48. UI only + tests; Lunar Soul and Harbor paths unchanged. Cloud check: 111 tests (109 pass, 2 skipped), release + dev builds OK, lint 0 errors; Robolectric screenshots of the five bodies and polished screens. Open: health-stats `undefined` in the signed health module (both looks), left for a separate step. Published by `d564d84` `[release v7.7.37]`, run 50679003156 success; `assistant-v7.7.37.apk` versionCode 202, SHA-256 `047701b6…b5ff`; continuity OK | 2026-12-20 Claude |
| C.6 | Speed and watch (Codex `claude/speed-and-watch` 617f646): routing fixes, 4 tools for simple requests, cached tool vectors, 8 s first-token failover (last provider exempt, Claude fix d9158bd), request timing trace, watch module 1.8.0 with background pools; release v7.7.38 | Claude | C.5 | done | PR #50, PR check green (unit tests + R8 release). Owner approved merge and release. Watch module 1.8.0 published (run 50769570523). Published by `92b0c64` `[release v7.7.38]`, run 50769601389 success; `assistant-v7.7.38.apk` SHA-256 `7f3f159b…128b`. Next: owner shares the «التقرير» timing section from the phone | 2026-12-21 Claude |
| C.7 | Fast brain (Codex `codex/fast-brain-teach` be6053d): in-memory caches, Egyptian number words, teach in chat («لما أقول X اعمل Y», «احفظها»), corrections relearn the original phrase, teacher cleanup, learned page stats and blocked phrases; release v7.7.39 | Claude | C.6 | done | PR #51 merged `ec166d1`. Claude review fixes `fca3652`, `16d817f`: screen-recipe learning restored, «X يعني Y» narrowed, fall-through when a lesson can't be taught, lone open_app learnable again, regression tests. PR check green on `16d817f` (unit tests, R8 release, lintDebug 0 errors). Owner approved merge and release. Published by `9627a5c` `[release v7.7.39]`, run 50779505230 success; `assistant-v7.7.39.apk` versionCode 207, SHA-256 `b766a500…7930`; v3.0 = old key `6c3dd0…`, continuity OK (API 33+ rotated key). Not tested on a real phone | 2026-12-21 Claude |
| C.8 | Smart provider router (Codex `codex/nova-smart-router` 80eccc7): routing by task, speed, success and Egyptian vote; 429 cooldown skip (last available provider exempt from 8 s cutoff); background jobs spread off the chat brain; «حالة العقول» screen and local brain questions; new presets Groq 20B, Cloudflare, Mistral, Cohere, ModelScope; release v7.7.40 | Claude | C.7 | done | PR #52 merged `ebec9a3`. Claude review fix `5aa3c52`: Cloudflare, Mistral, Cohere and ModelScope start untrusted and off (no chats, memory, background jobs or tools until the owner approves in settings); trust switch shown for them; templates only auto-trust trusted defaults. PR check green (unit tests, R8 release, lintDebug 0 errors). Owner approved merge and release. Published by `3e3ef51` `[release v7.7.40]`, run 50789162688 success; `assistant-v7.7.40.apk` SHA-256 `8be81ff4…5ed0`; continuity OK. Not tested on a real phone with the new keys | 2026-12-21 Claude |
| C.9 | Fix all-brains failure on v7.7.40 (Cohere HTTP 400 orphaned tool calls, Groq HTTP 413 over 8k TPM, raw provider errors in chat): complete tool pairs for every provider, compact retry on too-large and remembered fit size, short Arabic failure reasons; release v7.7.41 | Claude | C.8 | done | PR #53 (`13f7272`), PR check green (unit tests incl. RequestShapeTest, R8 release, lintDebug). Owner approved merge and release. Published by `920a557` `[release v7.7.41]`, run 50798798085 success; `assistant-v7.7.41.apk` SHA-256 `2e0de345…f397`; continuity OK. Not yet retested on the phone | 2026-12-21 Claude |

---

# The plan

# NOVA master plan: from today (2026-12-19) to the start of feature development

**Who this is for:** any agent that starts with no context. That means Codex in a fresh session, or Claude Code
running on the owner's Windows PC after Codex's usage limit runs out, or a new Claude cloud session. Read sections
0 to 4 completely before doing anything. Then go to the first step in section 5 whose status is not "Done" and
whose owner is you.

**Source of truth:** `NOVA-STATUS.md` at the root of the repository's `main` branch. It holds the task ledger, and
this plan below it. Both agents read it before any work. Only Claude writes it, from the results the owner pastes (rules at the
top of that file). A copy of the plan is also kept in the owner's Claude project as `NOVA-MASTER-PLAN.md`, but the repo file wins. Older reports are background only:
- `PHASE-2-3-REPORT.md`: the full cloud report, sections 1 to 15.
- `codex-parallel/CODEX-PARALLEL-REPORT.md`: Tasks A, B and C.

Where an older report disagrees with this plan, this plan wins.

---

## 0. The project in one paragraph

NOVA is the owner's personal Android AI assistant.
- Repo: `someonemo2003-pixel/assistant-app`.
- Package: `com.myassistant.app`.
- Code: Kotlin and Jetpack Compose. TDLib is used for Telegram.
- Nova runs as the **device owner** on the owner's phone, which is on **Android 16**.
- `main` is at `7462f04`, release v7.7.31. It is the version installed on the phone.
- Releases are built and signed only by GitHub Actions (`.github/workflows/build.yml`), and the phone updates itself
  through Nova's in-app updater.

Nine pull requests (#31 to #39) are open and nothing is merged yet:
- a new visual identity ("Lunar Soul");
- lint fixes;
- security fixes;
- a side-by-side test build ("Nova Dev");
- a Windows setup script;
- signing-key rotation support, off by default;
- a TDLib encryption design.

The goal of this plan is to close the stabilisation phases safely, merge those PRs, ship one verified release, and
then start normal feature development.

---

## 1. Roles

| Who | Owns | Never does |
|---|---|---|
| **Owner (محمد)** | Every approval in section 7. Relays messages between the agents (section 3). Taps things on the phone when asked. Clicks merge on GitHub, or tells Claude to | – |
| **Claude (cloud)**: the Claude project "Lunar Soul", with GitHub access and no PC or phone | All code, tests, scripts, docs, reports, PR reviews, CI triage, lint, merge ordering, conflict resolution, writing the exact commands for every PC/phone step, turning Codex's raw results into reports, keeping this plan current | Touching the PC, emulator or phone. Merging, releasing, tagging or pushing to `main` without the owner's explicit approval. Changing secrets or variables |
| **Codex (on the owner's PC)**, or **Claude Code on the PC** when Codex is out of usage (section 3.4) | Only what needs the PC or phone: the Windows environment, local builds that confirm cloud results, the emulator, signing experiments with local tools, installing Nova Dev on the phone, device tests | Writing features, rewriting scripts, re-reviewing PRs that Claude already reviewed, or long reports. If something needs code, write a short task for Claude instead (section 3.2) |

**Saving Codex's usage:**
- Use one fresh session per step group.
- Don't poll downloads or emulator boots. Wait, then check once.
- Keep output short and report results in the format in section 3.3.
- Don't re-download CI logs.

---

## 2. Rules that hold for everyone (verbatim from the owner's handover and the Codex assignment)

Without the owner's explicit approval, never:
- Merge PR #31, or any other PR.
- Push commits.
- Publish releases.
- Create release tags.
- Trigger deployment workflows.
- Change production signing keys.
- Modify GitHub Actions secrets or variables.
- Change repository visibility.
- Rewrite Git history.
- Discard local files or changes.
- Uninstall NOVA.
- Overwrite the installed production application.
- Delete existing application data.
- Perform irreversible migrations.

Also:
- Do not extract historical private keys, recover passwords, guess passwords, or disclose exposed credentials.
  Never paste a key, password, `TG_API_HASH`/`TG_API_ID` value or keystore content into a chat, a file or a commit.
- Production release workflows must not be used for routine development validation.
  - **Never run `build.yml` manually.** Any manual run publishes a release.
  - Never put `[release vX]` in a commit message, and never push a `v*` tag, unless step 8.1 is approved.
- Never claim that a command, test, build or verification succeeded unless it was actually executed and verified.
  If something wasn't run, say "not run".
- Preserve existing untracked files on the PC, including the untracked Gradle wrapper files for 9.6.0.
- Don't modify the Lunar Soul visual identity, and don't change unrelated production behavior.
- Draft PR #38 is a preview and must never be merged.
- Only one agent works on a branch at a time. On the PC, work in a separate `git worktree` or clone, never on the
  owner's working copy with uncommitted changes.

**On the phone specifically:**
- Never `adb uninstall com.myassistant.app`.
- Never `adb install` any debug or release APK over the real Nova.
- Only `com.myassistant.app.dev` (Nova Dev) may be installed, updated or uninstalled freely.
- The phone gets the real Nova only through its own in-app updater, after an approved release.

---

## 3. Handoff protocol

### 3.1 How messages travel

The two agents can't talk to each other directly. **The owner relays by copy and paste:**
- Codex to Claude: the owner pastes Codex's message into the Claude project chat. The coordinator routes it to the
  right thread.
- Claude to Codex: Claude puts a block marked `TO CODEX` in its reply, or in a file in the project files. The owner
  pastes that block into Codex.

Every message between the agents starts with a header line, so the receiver knows where it fits in this plan:

```
TO CLAUDE | from Codex | plan step 1.3 | 2026-12-20
TO CODEX  | from Claude | plan steps 2.1–2.4 | 2026-12-20
```

### 3.2 Asking Claude for work (Codex to Claude)

Use this when a step needs code, a script change, a doc, a review or new commands:

```
TO CLAUDE | from Codex | plan step <id> | <date>
Goal: <one sentence>
Evidence: <exact error text or result, file paths, commit you were on>
Constraints: <anything special>
Done means: <what you need back: a commit on PR #N, a script, commands>
```

Claude answers with a commit or PR link, the cloud checks it ran, and a `TO CODEX` block with the exact commands to
verify it.

### 3.3 Reporting a result (Codex to Claude)

Keep it short. Claude writes the long report.

```
TO CLAUDE | from Codex | plan step <id> | <date>
Result: PASS / FAIL / BLOCKED / NOT RUN
Commit tested: <sha>   Machine: PC / emulator API <n> / phone
Commands run: <list, exactly as typed>
Key output: <the few lines that prove the result: test counts, exit codes, error text, SHA-256>
Deviations: <anything you did differently from the plan, and why>
Next: <the step you'll do next, or what you're waiting for>
```

### 3.4 When Codex's limit runs out: Claude Code on the PC takes over

1. The owner opens **Claude Code on the PC**, in the folder where Codex worked. That is the repository working copy,
   plus the owner's `NOVA-Signing-Lab` folder under the Codex visualizations folder for signing experiments.
2. The owner gives it this file. Download it from the Claude project files and save it outside the repository, for
   example `%USERPROFILE%\NOVA-MASTER-PLAN.md`, so it doesn't become an untracked file in the repo. Then the owner
   says:
   > Read %USERPROFILE%\NOVA-MASTER-PLAN.md completely. You are now the PC agent (the "Codex" role in the plan).
   > Continue from step <id>. Follow sections 2 and 3 exactly. Report with the section 3.3 format.
3. Claude Code on the PC has the same role and the same limits as Codex. Every "Codex" step in this plan applies to it.
   - It does **not** take over cloud work.
   - It does not push, unless the owner approves that specific push.
   - It sends code needs to Claude (cloud) with the section 3.2 format.
4. It must read what Codex already produced before repeating anything: `NOVA-Signing-Lab` notes and logs, and any
   files Codex left beside the repository. If it's unclear whether a step finished, it asks the owner. It does not
   redo the step blindly.
5. When Codex is available again, the owner can switch back the same way. The plan's step statuses say where to
   resume.

### 3.5 Keeping the plan current

The task ledger at the top of `NOVA-STATUS.md` on `main` is the one shared record. The PC agents only read it.
They tell the owner when they start a step and send the result in the 3.3 format. Claude marks the step "in
progress" and then "done", "failed" or "blocked", so no step is done twice.

Every prompt Claude writes for Codex is labelled for the owner as سهل (easy), متوسط (medium) or تقيل (heavy), so the
owner can pick the Codex model and reasoning level.

---

## 4. Current state (verified by Claude in the cloud on 2026-12-19, unless marked)

### 4.1 `main`

`7462f04`, "Merge: answers word by word, no Instagram allowance [release v7.7.31]". The phone runs v7.7.31.

### 4.2 Open pull requests (none merged, all `mergeable=true` on GitHub)

| PR | Branch @ head | Base | What it does | Cloud checks executed | Device/PC status |
|---|---|---|---|---|---|
| **#31** Lunar Soul | `claude/project-thread-wx0oey` @ `366aec7` | main | New visual identity (UI only, no business-logic change). Adds `.github/workflows/pr-check.yml` (PR CI) and docs: HANDOVER, ROADMAP, TESTING, etc. | 77 tests (75 pass, 2 skipped), debug and R8 release build pass, no new lint errors; rendered in RTL, LTR and 150 % font | Not tested on a device |
| **#32** Lint fixes | `claude/fix-old-lint-errors` @ `2705149` | main (**stacked on #31**) | Fixes the 13 old full-lint errors and makes lint blocking in pr-check. `app/lint.xml` ignores `app/tdlib/**` | GitHub CI **green** | – |
| **#33** Key rotation | `claude/signing-key-rotation` @ `e0bad9d` | main | APK v3 key-rotation support, **off** unless the variable `NOVA_KEY_ROTATION=on`. Fail-closed `scripts/sign_rotated.sh`, `scripts/check_signing_continuity.sh`, a test script, and `docs/KEY-ROTATION.md` | Test script: **22 passed, 0 failed** | Codex: 0.2C and 0.2E passed with the *earlier* script (`f4ace79`). The hardened script `e0bad9d` is not yet confirmed on the emulator (step 0.3) |
| **#34** Telegram id from secrets | `claude/telegram-id-from-secrets` @ `f11474d` | main | `TG_API_ID`/`TG_API_HASH` only from env/secrets. The hard-coded fallback is removed (SEC-02, code part) | Builds and tests pass | Needs the secrets to exist before the next release (step 5.0) |
| **#35** Confirmations (SEC-03) | `claude/confirmation-review` @ `4e49770` | main | Every "confirmed" tool action asks first, not only sends (`Tool.isSend` / `askFirst`) | Tests pass | Device check in phase 4 |
| **#36** Windows setup | `claude/windows-dev-setup` @ `8524c24` | main | `tools/windows/setup-dev.ps1` (dry run by default) and its README | Parsed and run with PowerShell 7.7.1 on Linux | **Not run on Windows** (phase 1) |
| **#37** Nova Dev | `claude/nova-dev-build` @ `e1ad850` | main | `gradle :app:assembleDev` gives "Nova Dev" (`com.myassistant.app.dev`), installable next to the real Nova. Self-updater off, device owner off. Phone-wide integrations are off unless `-PnovaDevOptIns=…` (`core/DevIsolation.kt`). Browser bridge port 47614, files in `Download/Nova Dev/` | 82 tests (80 pass, 2 skipped); release manifest identical to `main`'s (aapt2) | Not installed yet |
| **#38** Preview, DO NOT MERGE (draft) | `claude/combined-31-to-37` @ `4767120` | main | #31 to #37 merged together, so CI checks the end result | CI green; 81 tests (79 pass, 2 skipped); full lint 0 errors | **Stale**: doesn't include `e1ad850`, `e0bad9d` or #39. Refreshed in step 2.1 |
| **#39** SEC-04 design | `claude/sec04-tdlib-encryption-design` @ `2b85871` | main | `docs/SEC-04-TDLIB-ENCRYPTION.md` only (encrypting the TDLib database). No code | Doc only | Needs owner decisions (section 7, D-4) |

**A local merge of #38 with `e1ad850`, `e0bad9d` and `2b85871`** (cloud, not pushed):
- no conflicts;
- `testDebugUnitTest assembleRelease assembleDev lintDebug` exit 0;
- **86 tests** (84 pass, 2 skipped);
- full lint **0 errors**, 204 warnings.

PRs #33, #37 and #39 are based on `main`, which has no `pr-check.yml` yet, so GitHub shows no CI on them. They are
covered by #38's CI after step 2.1.

### 4.3 Files ready in the Claude project (`/mnt/project-files/nova-lunar/`)

| File | What |
|---|---|
| `nova-dev-combined-31-37.apk` | Nova Dev from `4767120`. SHA-256 `8f6610bb9c8aa076446119a20c79347f5ef113c922cd2e9f2384d56c9f5a9e97`. **Obsolete after step 2.1**: it predates the Nova Dev isolation hardening, so Telegram, VPN, auto-reply and background jobs are NOT off in it. Do not install it on the owner's phone |
| `nova-lunar-soul-pr31-debug.apk` | Debug build of #31, for the emulator only |
| `PHASE-2-3-REPORT.md` | The full cloud report, sections 0 to 15 |
| `codex-parallel/CODEX-PARALLEL-REPORT.md` | Tasks A, B and C, plus `.patch` files |
| `*.png` | Rendered screens of Lunar Soul |

### 4.4 What Codex already did on the PC (as reported by the owner; Claude did not see the logs)

- **Phase 0.1:** the certificate comparison of public APKs v7.7.31 and v7.7.24 was started in Codex CLI. Its final
  report has not reached Claude.
- **Phase 0.2C: PASSED.** On an Android 13 emulator:
  - Device Owner survived the rotated update;
  - encrypted data survived;
  - an old-key-only APK was rejected after rotation.
- **Phase 0.2E: PASSED.** APKs signed by the PR #33 script installed correctly, also after an emulator restart.
- **Phase 0.2D (Android 11/12): SKIPPED by owner decision.** The phone is Android 16, so only the v3.1 path (API 33+)
  matters.
- The work lives in the owner's Codex visualizations folder, `NOVA-Signing-Lab`.

### 4.5 Toolchain (must match CI)

| Tool | Version |
|---|---|
| JDK | Temurin 21 |
| Gradle | 9.9.3 (no wrapper is committed) |
| AGP | 9.5.3 |
| Kotlin | 2.4.21 |
| compileSdk | android-37.2 |
| build-tools | 37.0.0 |
| min / target SDK | 26 / 35 |
| ABI | arm64-v8a only |
| TDLib | release `tdlib-d18edaa`, unzipped into `app/` |

---

## 5. The plan, step by step

Status values: **Done**, **Next**, **Waiting** (on an approval or another step), **Open**.

Owner column: **Claude**, **Codex** (or Claude Code on the PC), **Owner**.

### Overview

```
Phase 0  close security investigation        (Codex + Owner)      ─┐
Phase 1  Windows environment                  (Codex)              ─┤ can run in parallel
Phase 2  cloud: refresh preview, final review (Claude)             ─┘
Phase 3  PC reproduces the cloud results      (Codex)
Phase 4  Nova Dev on the phone: functional tests        (Codex + Owner)
Phase 5  fixes from phases 3–4                (Claude, Codex verifies)
Phase 6  merge #31 … #39 in order             (Owner approves each)
Phase 7  first release from merged main + phone verification (Owner approves)
GATE G   ── feature development starts here ──
Parallel, not gates: real key rotation (track K), SEC-04 implementation (track S), performance and architecture (track P)
```

### Phase 0: close the security investigation

| Step | Owner | What | Done when | Status |
|---|---|---|---|---|
| 0.1 | Codex | Finish the certificate comparison of public release APKs, v7.7.31 vs v7.7.24 and any others Codex already has. Report **only public facts**: the signer certificate SHA-256 of each APK, whether they match, and the v1/v2/v3 schemes present. No private key material, no passwords | Section 3.3 result with one line per APK: `version, cert SHA-256, schemes` | Open: started, report not received |
| 0.2C | Codex | Rotation keeps Device Owner and data on API 33 | – | **Done** (with the `f4ace79` script) |
| 0.2D | – | Android 11/12 behavior | – | **Skipped** (phone is Android 16) |
| 0.2E | Codex | Script-signed APKs install, also after a reboot | – | **Done** |
| 0.3 | Codex | One quick confirmation with the **hardened** script `e0bad9d` (commands in 0.3 below) | `rotated.apk` produced. On an API 33+ emulator, an update from old-only to rotated keeps data, and old-only after that is refused. Plus one negative run that must fail | Next |
| 0.4 | Claude | Write the Phase 0 closing report from 0.1 and 0.3. Update `docs/ROADMAP.md` and `docs/SECURITY.md` through a commit on PR #31 (docs only) | Report in project files; commit pushed after the owner's OK | Waiting on 0.1, 0.3 |
| 0.5 | Owner | **Decision D-1:** is the current release key treated as compromised (SEC-01)? Yes: track K (the real rotation) must finish before or with the release in phase 7. No: track K stays optional | Decision recorded in this plan | Waiting on 0.4 |

**Commands for 0.3 (Codex, Git Bash or WSL, test keys only, emulator only):**

Work in `NOVA-Signing-Lab`, reusing the throwaway `old.jks`, `new.jks`, `lineage.bin` and `old-only.apk` from 0.2C if
they are still there. Otherwise make new throwaway ones exactly as in `docs/KEY-ROTATION.md` step A.1 and A.2 on
branch `claude/signing-key-rotation`.

```bash
cd <repo worktree of origin/claude/signing-key-rotation>     # see 1.4 for worktrees; must be at e0bad9d
git log -1 --format=%h                                       # expect e0bad9d
export ANDROID_HOME="<your SDK path>"
# On Windows Git Bash the script's default looks for "apksigner" without .bat, so point it at the .bat:
export APKSIGNER="$ANDROID_HOME/build-tools/37.0.0/apksigner.bat"
export OLD_KEYSTORE=<lab>/old.jks OLD_KEY_ALIAS=old NEW_KEYSTORE=<lab>/new.jks NEW_KEY_ALIAS=new SIGNING_LINEAGE=<lab>/lineage.bin
export OLD_STORE_PASSWORD=… OLD_KEY_PASSWORD=… NEW_STORE_PASSWORD=… NEW_KEY_PASSWORD=…     # the throwaway test passwords
keytool -list -v -keystore <lab>/old.jks -alias old -storepass:env OLD_STORE_PASSWORD | grep SHA256:
keytool -list -v -keystore <lab>/new.jks -alias new -storepass:env NEW_STORE_PASSWORD | grep SHA256:
export EXPECTED_OLD_CERT_SHA256=<old SHA256 line> EXPECTED_NEW_CERT_SHA256=<new SHA256 line>   # colons are fine
bash scripts/sign_rotated.sh <lab>/old-only.apk <lab>/rotated-hardened.apk; echo "exit=$?"    # expect exit=0

# Negative check: a wrong expected fingerprint must refuse and leave no output file
EXPECTED_NEW_CERT_SHA256=$EXPECTED_OLD_CERT_SHA256 bash scripts/sign_rotated.sh <lab>/old-only.apk <lab>/should-not-exist.apk; echo "exit=$?"
ls <lab>/should-not-exist.apk*     # expect: No such file
```

Then on the API 33+ emulator only, never the phone:

```bash
adb -e install <lab>/old-only.apk                     # if not already installed; create a chat message and a memory
adb -e install -r <lab>/rotated-hardened.apk          # expect Success; data still there
adb -e install -r <lab>/old-only.apk                  # expect INSTALL_FAILED_UPDATE_INCOMPATIBLE
```

If `apksigner.bat` gives trouble in Git Bash, run the same commands in WSL with a Linux build-tools, or report BLOCKED
with the error text. Don't edit the script: Claude will.

Optional: the full test suite `bash scripts/tests/test_signing_rotation.sh` already passed 22/22 in the cloud. Run it
on the PC only in WSL. It isn't needed for 0.3.

### Phase 1: the Windows development environment

| Step | Owner | What | Done when | Status |
|---|---|---|---|---|
| 1.1 | Codex | `git fetch origin`. Record `git status --short`, and keep that list: untracked files must survive | Status list saved in the lab notes | Open |
| 1.2 | Codex | Dry run of PR #36's script (commands below). Changes nothing | Output pasted in the section 3.3 format; every `[fix]` and `[warn]` listed | Open |
| 1.3 | Owner then Codex | **Approval A-1:** run with `-Apply`, and if needed `-InstallMissing -Persist`. The script asks before each install or permanent change and backs up the old `JAVA_HOME`/`PATH` to `%USERPROFILE%\nova-env-backup-<time>.txt` | A new terminal shows `java -version` 21.x and `gradle --version` 9.9.3; `adb version` works | Waiting A-1 |
| 1.4 | Codex | Make separate worktrees next to the repo (the `winsetup` one is made in 1.2), so the owner's working copy is never touched (commands below) | `git worktree list` shows them | Open |
| 1.5 | Codex | TDLib into each worktree you build (`docs/DEVELOPMENT.md` §2 on branch #31; commands below) | `app\tdlib\java` and `app\tdlib\libs\arm64-v8a` exist | Open |
| 1.6 | Codex | Note the Phase 1 open items: repo inside OneDrive? RAM? Gradle on PATH 9.9.4 vs 9.9.3? Untracked 9.6.0 wrapper files? Kotlin daemon errors? Report them; **don't fix them by deleting anything** | Listed in the report | Open |
| 1.7 | Claude | Fix anything in `setup-dev.ps1` that failed on real Windows (commit on PR #36), and send new commands | PR #36 updated, or "no change needed" | Waiting 1.2 |

**Commands (PowerShell).** The script finds the repository from its own location (two folders up from
`tools\windows\`), so it must run from a checkout of its branch. Use a worktree; never check the branch out over the
owner's working copy:

```powershell
cd <owner's repo folder>
git fetch origin
git status --short                                   # 1.1: save this output
git worktree add C:\nova\winsetup origin/claude/windows-dev-setup
powershell -ExecutionPolicy Bypass -File C:\nova\winsetup\tools\windows\setup-dev.ps1     # 1.2: dry run, changes nothing
```

Because it runs in `C:\nova\winsetup`, its repository checks (local.properties, TDLib, wrapper files, OneDrive) are
about that worktree. For the owner's own folder, report separately whether it is under OneDrive and whether
`gradle\wrapper\` has untracked files (`git status --short gradle`). The JDK, Gradle, SDK and RAM checks are
machine-wide and valid as they are.

After A-1 is approved:
```powershell
powershell -ExecutionPolicy Bypass -File C:\nova\winsetup\tools\windows\setup-dev.ps1 -Apply -InstallMissing -Persist
# open a NEW terminal, then:
java -version ; gradle --version ; adb version
```

**Worktrees (1.4).** Put them outside OneDrive if the repo is inside it, for example `C:\nova\`:

```powershell
git worktree add C:\nova\main        origin/main
git worktree add C:\nova\preview     origin/claude/combined-31-to-37     # refresh after step 2.1 (git -C C:\nova\preview checkout --detach origin/claude/combined-31-to-37)
git worktree add C:\nova\rotation    origin/claude/signing-key-rotation
```

These are detached checkouts. Nobody commits in them.

**TDLib (1.5), once per worktree:**

```powershell
cd C:\nova\main
$c = (Select-String -Path .github\workflows\tdlib.yml -Pattern 'TDLIB_COMMIT: (\w+)').Matches[0].Groups[1].Value
gh release download "tdlib-$($c.Substring(0,7))" -p tdlib.zip -R someonemo2003-pixel/assistant-app -D $env:TEMP --clobber
Expand-Archive "$env:TEMP\tdlib.zip" -DestinationPath app -Force
Copy-Item <owner repo>\local.properties .            # sdk.dir=...; it is git-ignored
```

Repeat for `C:\nova\preview`. Without `gh`, download `tdlib.zip` from the GitHub release page `tdlib-d18edaa` in a
browser.

### Phase 2: cloud work (Claude) that can run now, in parallel with phases 0 and 1

| Step | Owner | What | Done when | Status |
|---|---|---|---|---|
| 2.1 | Claude | **Refresh draft PR #38**: merge `e1ad850` (#37), `e0bad9d` (#33) and `2b85871` (#39) into `claude/combined-31-to-37`. Normal merge, no history rewrite | #38 CI green on the new head; local cloud run 86 tests, lint 0 errors | Next (push covered by the owner's approval of this plan; it's a do-not-merge preview) |
| 2.2 | Claude | Build a **new Nova Dev APK** from the refreshed #38 with default opt-ins (all phone-wide features off), and publish it with its SHA-256 to the project files as `nova-dev-preview-<sha>.apk`. Mark the old `nova-dev-combined-31-37.apk` as obsolete | APK and SHA-256 in project files; aapt2 shows `com.myassistant.app.dev` | After 2.1 |
| 2.3 | Claude | Final review pass on #31 to #39 at their current heads: correctness, security, no secret values, docs match code. Record the results in each PR body | Review notes per PR; any fixes pushed as normal commits | Open |
| 2.4 | Claude | Write `docs/DEVICE-TEST-PLAN.md` (on #31's branch): the exact phase 4 checklist below, with expected results per item | Committed | Open |
| 2.5 | Claude | Prepare the release notes draft for phase 7 (`docs/RELEASES.md` format), and the exact merge and release instructions | Draft in project files | Open |
| 2.6 | Claude | Update `docs/HANDOVER.md` and `docs/ROADMAP.md` on #31's branch with this plan's status | Committed | Open |

### Phase 3: the PC reproduces the cloud results (Codex)

| Step | Owner | What | Done when | Status |
|---|---|---|---|---|
| 3.1 | Codex | Baseline on `main` | Exit code and counts match the expected column | Waiting phase 1 |
| 3.2 | Codex | The refreshed preview (#38 after 2.1) | Matches the expected column | Waiting 2.1 + phase 1 |
| 3.3 | Codex | Build Nova Dev locally from the preview, so the phone gets an APK signed by the PC's debug key, which later updates stay compatible with | `app-dev.apk` exists; SHA-256 recorded | Waiting 3.2 |

```powershell
cd C:\nova\main
gradle :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug --continue *> ..\main-check.log
# expected: tests 77 (75 passed, 2 skipped GemmaModelTest); assembleDebug and assembleRelease pass;
# lintDebug FAILS with the 13 known old errors (that is the baseline; #32 fixes them)

cd C:\nova\preview
gradle :app:testDebugUnitTest :app:assembleRelease :app:assembleDev :app:lintDebug --continue *> ..\preview-check.log
# expected after 2.1: exit 0, 86 tests (84 passed, 2 skipped), lint 0 errors

Get-FileHash app\build\outputs\apk\dev\app-dev.apk -Algorithm SHA256
Select-String -Path ..\preview-check.log -Pattern 'BUILD (SUCCESSFUL|FAILED)|tests completed|FAILED'
```

Report only the summary lines and any failure text. If a number differs, report it. Don't try to fix it, Claude will
(section 3.2). If Gradle runs out of memory on 8 GB RAM, close other apps and retry once. If it still fails, report it
with the error. Don't edit `gradle.properties`.

### Phase 4: Nova Dev on the owner's phone, functional and device tests

Why Nova Dev: it installs **next to** the real Nova (own package, own data). It can't update or replace the real Nova,
isn't device owner, and by default doesn't touch the browser bridge, VPN, auto-reply, Telegram or background jobs.
The real Nova keeps working throughout.

| Step | Owner | What | Done when | Status |
|---|---|---|---|---|
| 4.0 | Owner | **Approval A-2:** install Nova Dev on the phone | Approved | Waiting |
| 4.1 | Codex | `adb devices`, then `adb install app\build\outputs\apk\dev\app-dev.apk` (the 3.3 APK). Check that the real Nova is untouched: `adb shell pm list packages com.myassistant.app` shows both, and `adb shell dpm list-owners` still shows `com.myassistant.app` | Both packages listed; device owner unchanged | Waiting 3.3, A-2 |
| 4.2 | Codex + Owner | Run the checklist below in Nova Dev. The owner taps; Codex records. Screenshots for anything odd: `adb exec-out screencap -p > shot.png` | Each item PASS, FAIL (with steps) or N/A | Waiting 4.1 |
| 4.3 | Codex | After testing, leave Nova Dev installed, or uninstall it (`adb uninstall com.myassistant.app.dev`, Nova Dev only), as the owner prefers | – | – |

**Checklist** (Claude will expand it with expected results in `docs/DEVICE-TEST-PLAN.md`, step 2.4):

1. **Lunar Soul look (#31):**
   - Main chat screen, empty state, typing and streaming, message cards, the composer.
   - RTL Arabic layout, and large font (Android font size at maximum).
   - Light and dark (if the phone switches).
   - Dialogs, menus and sheets.
   - Blur smoothness while scrolling: subjective, note any stutter.
2. **Voice:**
   - Microphone input works.
   - The orb shows the listening glow.
   - The TTS answer pulses per word (only if the phone's TTS engine reports word ranges; otherwise a steady pulse is
     expected).
3. **Chat with a real AI provider:** the answer streams word by word; stop and cancel work.
4. **Confirmations (#35, SEC-03):** every tool that changes something asks first. Try sending a message, creating
   a reminder, and a file action. Saying no must do nothing.
5. **Memory and reminders:** add a memory and a reminder in Nova Dev. The reminder fires once, from Nova Dev only.
6. **Files:** pick a file and attach it. Saved files go to `Download/Nova Dev/`, not `Download/Nova/`.
7. **Modules:** a module loads in Nova Dev.
8. **Isolation (#37), the important part:**
   - The real Nova still works while Nova Dev is installed: open it and chat.
   - There is no second adhan or prayer notification.
   - The VPN stays the real Nova's: the key icon is still there, and Nova Dev doesn't start one.
   - Edge browser control still reaches the real Nova (port 47613).
   - Nova Dev's update button says it doesn't update itself.
   - Nova Dev's Telegram shield refuses with a clear message.
9. **Google sign-in in Nova Dev:** expected to **fail** (different package and key). Record the behavior; it's not a
   bug.
10. **Performance notes:** Nova Dev's battery use after a few hours (Settings, Battery), and anything that feels
    slow.

**Not testable in Nova Dev** (it isn't device owner and its integrations are off). These are covered in phase 7 on
the real Nova:
- device-owner features;
- the strict and prayer lock screens;
- the DNS VPN;
- auto-reply;
- the Telegram shield;
- upgrade with data from v7.7.31.

Optionally, the lock screens and device-owner features can be checked earlier on an **emulator** with a debug build
(`adb -e shell dpm set-device-owner com.myassistant.app/.admin.AdminReceiver` on a fresh emulator with no accounts),
never on the phone.

### Phase 5: fixes

| Step | Owner | What | Done when | Status |
|---|---|---|---|---|
| 5.0 | Owner | **Check A-3:** on GitHub, Settings, Secrets and variables, Actions: confirm that secrets named `TG_API_ID` and `TG_API_HASH` **exist**. Look at the names only; never paste values. Without them, the first release after #34 fails on purpose. Claude can't see secrets (the API is blocked) | Owner says "they exist" or adds them | Open |
| 5.1 | Claude | Fix every FAIL from phases 3 and 4 on the PR that owns the code, as normal commits. Refresh #38 and the Nova Dev APK | CI green, and a new `TO CODEX` block with re-test steps | Waiting 3–4 |
| 5.2 | Codex | Re-test only the failed items, with Nova Dev updated by `adb install -r` (Nova Dev only) | All PASS, or the owner accepts a known issue | Waiting 5.1 |

### Phase 6: merge (nothing here publishes a release)

`build.yml` runs on every push to `main`, but it **publishes only** with a `v*` tag, `[release vX]` in the commit
message, or a manual run. A normal merge-button merge with no `[release …]` text publishes nothing.

Each merge needs **approval A-4** (one approval can cover the whole list). The owner clicks merge, or tells Claude to
merge.

| Order | PR | Precondition |
|---|---|---|
| 1 | #31 Lunar Soul | Phase 4 items 1–3 pass |
| 2 | #32 lint fixes | After #31 (stacked). Turns on blocking lint for every later PR |
| 3 | #35 SEC-03 confirmations | Phase 4 item 4 passes |
| 4 | #34 Telegram id from secrets | A-3 done |
| 5 | #37 Nova Dev | Phase 4 item 8 passes |
| 6 | #36 Windows setup | Step 1.2/1.3 worked on Windows (or 1.7 fixed it) |
| 7 | #39 SEC-04 design | Doc only; any time |
| 8 | #33 key rotation | Step 0.3 passed. Merging is safe because it stays **off** until the variable `NOVA_KEY_ROTATION=on` |
| – | #38 | **Never merged.** Close it and delete its branch after 1–8 (owner's call) |

After each merge, Claude checks for conflicts in the remaining PRs. GitHub may ask to update a branch: Claude merges
`main` into it, with no rebase. Claude also checks that `build.yml` on `main` ran without publishing (no new release
on the Releases page). After all merges, Claude runs the full cloud check on the new `main`, and Codex repeats 3.1
on it (expected: the preview's numbers).

### Phase 7: the first release from the merged `main`, and real-device verification

| Step | Owner | What | Done when | Status |
|---|---|---|---|---|
| 7.0 | Owner | If D-1 = compromised: run track K **before** this release (the rotation ships in it) | – | Depends on D-1 |
| 7.1 | Claude | Pick the version (next after v7.7.31, e.g. v7.7.32) and the release notes (from 2.5), and give the owner the exact merge commit or commit message | Text ready | Waiting phase 6 |
| 7.2 | Owner | **Approval A-5: publish.** Either the owner pushes the tag, or tells Claude to make a commit on `main` whose message contains `[release v7.7.32]` | GitHub Actions `build.yml` run green; the release appears with the APK | Waiting |
| 7.3 | Claude | Download the published APK and verify it: `apksigner verify --print-certs` shows the same certificate SHA-256 as v7.7.31 (from 0.1), or the rotated one if track K ran. Plus version, package and SHA-256 | Report | Waiting 7.2 |
| 7.4 | Owner + Codex | **Approval A-6: update the real Nova on the phone through its own updater** (never `adb install`). Before that, export whatever backup Nova offers, if the owner wants one. Then check: data kept (chats, memory, reminders, settings), `adb shell dpm list-owners` still shows Nova, lock screens, VPN, auto-reply, Telegram shield, Google sign-in, Gmail, prayer adhan, and the checklist items from phase 4 on the real app | All PASS, or the owner accepts | Waiting 7.3 |
| 7.5 | Claude | Final report: phases 0–7 closed; ROADMAP and HANDOVER updated on `main` (normal PR, with approval) | Report in project files | Waiting 7.4 |

If 7.4 shows a serious problem, the owner decides between a fix release (Claude fixes, back to 7.1) and other
options. **There is no downgrade path** to v7.7.31 without uninstalling, which deletes data and the device-owner
role, so never downgrade without the owner's explicit decision.

### GATE G: feature development begins

Feature development starts **when all of these are true:**

1. Phase 0 is closed (0.4 report delivered, D-1 decided).
2. The PC builds `main` and reproduces the cloud numbers (phase 3 on the merged `main`).
3. PRs #31 to #37 and #39 are merged; #33 is merged but off; #38 is closed.
4. One release from the merged `main` is installed on the phone through the updater and passed 7.4.
5. `docs/HANDOVER.md` and `docs/ROADMAP.md` on `main` show phases 0–5 closed, and `pr-check.yml` with blocking lint
   runs on every PR.

From that point on, the working loop is:
- Every feature is a branch from `main`.
- Claude writes the code and tests, and opens the PR. `pr-check` must be green.
- Codex (or Claude Code on the PC) only installs Nova Dev from that branch on the phone and runs the feature's test
  list.
- The owner approves the merge and each release.

The first item on the feature backlog is whatever the owner chooses. Claude proposes ordering track S (SEC-04)
first, as it is the only open security finding with code left to write.

### Parallel tracks (not gates, unless the owner makes them one)

**Track K: real signing-key rotation.** Needed before release only if D-1 = compromised.
1. K.1 Owner, offline on the PC: create the new keystore (RSA 4096 or EC P-256) and make the lineage with the
   **real** current key as the old signer.
   - Commands are in `docs/KEY-ROTATION.md` part B, which Claude can rewrite into PowerShell on request.
   - Claude never sees the keys.
   - Codex may run the commands only with the owner present, and must never print or copy key material.
2. K.2 Owner: back up the new keystore, its passwords and `lineage.bin` in at least two safe places. Losing them means
   no more updates for rotated phones.
3. K.3 Owner, on GitHub (**approval A-7**):
   - add the secrets `NEW_SIGNING_KEYSTORE_BASE64`, `NEW_SIGNING_STORE_PASSWORD`, `NEW_SIGNING_KEY_ALIAS`,
     `NEW_SIGNING_KEY_PASSWORD` and `SIGNING_LINEAGE_BASE64`;
   - add the variables `NOVA_OLD_CERT_SHA256` and `NOVA_NEW_CERT_SHA256` (public fingerprints);
   - optionally set `NOVA_ROTATION_MIN_SDK` to 33 (the default; enough for an Android 16 phone);
   - then set `NOVA_KEY_ROTATION=on`.
4. K.4 The next approved release (phase 7) is rotated. Claude verifies the published APK (v3.1 signer = new key,
   lineage present).
5. K.5 After the phone runs the rotated release: Claude commits `.github/signing/rotation-required` (approval A-8).
   From then on, CI refuses any release not signed with the rotated key.
6. Rule: once any phone has a rotated release, `NOVA_KEY_ROTATION` stays `on` forever.

**Track S: SEC-04, encrypt the TDLib database.** The design is `docs/SEC-04-TDLIB-ENCRYPTION.md` (PR #39).
1. S.1 Owner: decision D-4, the four questions in the design's §8:
   - the relink-risk policy;
   - whether to migrate only while charging and in the foreground;
   - whether to clear the cache;
   - whether to add `dataExtractionRules`.
2. S.2 Claude: implement it behind a flag, with unit tests for the state machine.
3. S.3 Codex: test the interruption table on the emulator.
4. S.4 Codex and Owner: test on the phone, in Nova Dev with `-PnovaDevOptIns=telegram`, using a **test** Telegram
   account if possible.
5. S.5 Release it like any feature.

**Track P: performance and architecture** (old phases 6 and 7): splitting `AppViewModel`, `Agent` and `DeviceOwner`;
the lint warnings (204); battery and RAM measurements. These become normal feature-development items after gate G.

---

## 6. Dependency summary

- 0.3 needs: the lab files from 0.2C (or new throwaway keys) and the `claude/signing-key-rotation` worktree (1.4).
- 0.4 needs 0.1 and 0.3. D-1 needs 0.4.
- Phase 3.2 needs 2.1 and phase 1. 3.3 needs 3.2.
- Phase 4 needs 3.3 and A-2.
- Phase 6 needs phase 4 (5.2 if anything failed), A-3 and A-4.
- Phase 7 needs phase 6, A-5 and A-6, plus track K if D-1 = compromised.
- Gate G needs phase 7.

Claude's phase 2 has no dependencies and starts now.

---

## 7. Approvals and decisions that only the owner can give

| Id | What | When |
|---|---|---|
| A-1 | Run `setup-dev.ps1 -Apply -InstallMissing -Persist` on the PC (installs JDK and Gradle, sets User env vars with a backup) | Step 1.3 |
| A-2 | Install Nova Dev (`com.myassistant.app.dev`) on the phone | Step 4.0 |
| A-3 | Confirm the `TG_API_ID` / `TG_API_HASH` secrets exist (names only) | Before merging #34 |
| A-4 | Merge PRs in the phase 6 order (one approval may cover all) | Phase 6 |
| A-5 | Publish the release (tag or `[release vX]` commit) | Step 7.2 |
| A-6 | Update the real Nova on the phone through its updater | Step 7.4 |
| A-7 | Add the rotation secrets and variables and turn rotation on | Track K |
| A-8 | Commit the rotation-required marker | Track K |
| D-1 | Is the current signing key compromised? (decides whether track K is a gate) | After 0.4 |
| D-4 | SEC-04 policy questions | Track S |
| – | Every push by Claude to an existing PR branch: covered for routine fixes on Claude's own PRs once the owner approves this plan. Anything touching `main`, tags, secrets or releases always needs its own approval | – |

---

## 8. Known issues and risks to keep in mind

- **No downgrade:** a bad release can only be fixed forward. Test in Nova Dev first, which is why phase 4 comes
  before phase 6.
- **Debug-key mismatch:** a Nova Dev APK built on the PC and one built in the cloud have different debug keys.
  Updating Nova Dev from one source to the other needs `adb uninstall com.myassistant.app.dev` first (Nova Dev only;
  it erases Nova Dev's test data). Prefer PC-built Nova Dev on the phone (3.3).
- **The Edge extension** is hard-coded to port 47613. Testing the browser bridge in Nova Dev needs
  `-PnovaDevOptIns=browser` and a test copy of the extension pointed at 47614. It isn't in the phase 4 checklist.
- `MAX_API = 37` in `sign_rotated.sh` must be raised when Android 38 ships.
- The 0.2C and 0.2E passes used the earlier script; 0.3 closes that gap.
- **The PC (from the handover):**
  - The repo may be inside OneDrive. Worktrees under `C:\nova\` avoid sync locks.
  - It has 8 GB RAM against `-Xmx4g`.
  - Gradle 9.9.4 may be on PATH, while CI uses 9.9.3. Use 9.9.3 to match CI.
- `GemmaModelTest`'s 2 tests are skipped without `GEMMA_TEST_DIR`. That's expected everywhere.
- The `TG_*` values are still in `main`'s `app/build.gradle.kts` and in git history. Removing them from history is a
  history rewrite: not planned, owner's call only. Any app id shipped in an APK is public anyway (SEC-02).

---

## 9. File and command index

| Need | Where |
|---|---|
| Build, toolchain and TDLib setup | `docs/DEVELOPMENT.md` (branch #31) |
| Test results history | `docs/TESTING.md` (branch #31) |
| Phase status | `docs/ROADMAP.md` (branch #31) |
| Key rotation runbook | `docs/KEY-ROTATION.md` (branch #33) |
| Nova Dev runbook and opt-ins | `docs/NOVA-DEV.md` (branch #37) |
| Windows setup | `tools/windows/README.md` (branch #36) |
| SEC-04 design | `docs/SEC-04-TDLIB-ENCRYPTION.md` (branch #39) |
| Release process | `docs/RELEASES.md` |
| Full cloud history | project files `PHASE-2-3-REPORT.md`, `codex-parallel/CODEX-PARALLEL-REPORT.md` |

---

## 10. Status ledger

Moved to the task ledger at the top of `NOVA-STATUS.md`.

---

## 11. First messages to send now

**Owner to Codex (new session), paste this:**

```
TO CODEX | from Claude | plan steps 0.1, 0.3, 1.1–1.6 | 2026-12-19
You are the PC agent for NOVA. Your earlier conversation was deleted. First run `git fetch origin` and read
NOVA-STATUS.md on origin/main completely (git show origin/main:NOVA-STATUS.md). Follow its rules at the top and
sections 2 and 3 of the plan inside it. Don't edit NOVA-STATUS.md; report each step to the owner, and Claude updates the ledger. Do, in this order, and report each with the section 3.3 format:
 1. Step 0.1: finish the certificate comparison from your NOVA-Signing-Lab notes (public facts only).
 2. Steps 1.1, 1.2: git fetch, save git status, dry run of setup-dev.ps1 from the C:\nova\winsetup worktree. Stop and wait for my approval (A-1) before -Apply.
 3. Step 1.4: worktrees (main, combined preview, rotation) outside OneDrive.
 4. Step 0.3: hardened-script confirmation on the API 33+ emulator.
Do not write code; send code needs to Claude with the section 3.2 format. Keep replies short.
```

**Owner to Claude:** approve this plan, or say what to change. Claude then starts phase 2 (refresh #38, the new Nova
Dev APK, the reviews, the device test plan) right away.
