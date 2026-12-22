# Roadmap and status

The live plan, phases and task ledger are in `NOVA-STATUS.md` (root of `main`). This page keeps the security findings
and the open items that outlive a single task. Phases 0 to 7 of the original handover plan closed with v7.7.32.

## Security findings (from the owner's handover; status here is what the repo shows)

| Id | Finding | Repo evidence checked in the cloud | Next step |
|---|---|---|---|
| SEC-01 | Signing material committed in the past | Confirmed by file names in history: `app/signing/assistant.keystore` was committed (Nov–Dec 2026) and later deleted; the repo is public, so it stays downloadable from history. Whether it is the release key was not checked (rules forbid opening it). Today `.gitignore` excludes `*.keystore`/`*.jks` | **Done.** Treated as exposed and rotated: releases since v7.7.32 are signed with the new key on Android 13+ (`docs/KEY-ROTATION.md`). What remains: Android 8–12 still trusts the old key; the owner's phone runs Android 16 |
| SEC-02 | Telegram API id/hash fallback in the build file | **Code part done:** the fallback was removed, and the values come only from the environment. The old values stay in git history | Any app id shipped in an APK can be extracted from it, so treat it as public. Whether to change the app id is the owner's call |
| SEC-03 | Possible gaps between documented confirmations and agent/module behaviour | **Reviewed** in PR #35 (merged). `Tool.needsConfirmation(args, ctx)` lets a tool decide per call; modules can't call tools that need approval (`modules/README.md`) | Keep the rule for new tools (`AGENTS.md`) |
| SEC-04 | TDLib database not encrypted | Encryption and migration are written (`telegram/TdCrypto.kt`) but off unless built with `-PnovaTdlibEncrypt=true` | Run the emulator plan in `SEC-04-TDLIB-ENCRYPTION.md` §6 before turning it on |

## Open items on the owner's PC

- There is no Gradle wrapper in the repo. If one is added, generate it for the pinned version
  (`gradle wrapper --gradle-version 9.9.3`), with the owner's approval.
- With 8 GB RAM, `org.gradle.jvmargs=-Xmx4g` (`gradle.properties`) plus the Kotlin daemon is tight. Run one Gradle
  build at a time.
