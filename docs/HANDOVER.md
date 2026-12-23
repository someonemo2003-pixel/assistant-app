# Nova engineering handover

**Live status and plan:** `NOVA-STATUS.md` at the root of `main`. It holds the task ledger and the master plan to
the start of feature development. Read it first; it wins over the status notes below.

Start here. Each topic has its own file in `docs/`.

| Topic | File |
|---|---|
| Architecture, stack, AI providers and routing, agent, tools, memory, background services, modules, updates | [ARCHITECTURE.md](ARCHITECTURE.md) |
| Exact SDK, Kotlin, Gradle and JDK versions; Windows 11 setup; build, test, debug, install | [DEVELOPMENT.md](DEVELOPMENT.md) |
| Permissions, secrets, sensitive data storage | [SECURITY.md](SECURITY.md) |
| Pocket Universe design system and animation architecture | [DESIGN-SYSTEM.md](DESIGN-SYSTEM.md) |
| Release workflow and GitHub Actions | [RELEASES.md](RELEASES.md) |
| Known bugs, technical debt, performance concerns | [KNOWN-ISSUES.md](KNOWN-ISSUES.md) |
| Test results actually run (baseline and PR #31) | [TESTING.md](TESTING.md) |
| Security findings and open work | [ROADMAP.md](ROADMAP.md) |
| Writing modules | [../modules/README.md](../modules/README.md) |
| Short rules for coding agents | [../AGENTS.md](../AGENTS.md) |

## Current status

- One Android app, package `com.myassistant.app`, with the standard `debug` and `release` build types. The separate
  Nova Dev build and the unmerged Windows app are not part of it.
- The Lunar Soul redesign, signing-key rotation, the Telegram app id from secrets and the pull-request check are all on
  `main` and released. The newest version is on the GitHub Releases page; what each one contains is in `NOVA-STATUS.md`.
- A local `debug` APK has the same package as the real Nova but a different signing key, so it can't be installed on a
  phone that has the real one. See `DEVELOPMENT.md` §5.

## Recommended next steps

See the open items in `KNOWN-ISSUES.md` and `ROADMAP.md`.
