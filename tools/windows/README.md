# Windows 11 setup check (Phase 1)

`setup-dev.ps1` checks a Windows PC for building Nova and, only when asked, fixes it. It matches CI: Temurin JDK 21,
Gradle 9.9.3, Android SDK platform 37.2 with build-tools 37, `local.properties`, TDLib in `app\tdlib`.

```powershell
# 1. Report only (default, changes nothing)
powershell -ExecutionPolicy Bypass -File tools\windows\setup-dev.ps1

# 2. Set JAVA_HOME/PATH for this window and create local.properties if missing
powershell -ExecutionPolicy Bypass -File tools\windows\setup-dev.ps1 -Apply

# 3. Also install what's missing (asks), and make JAVA_HOME/PATH permanent for your user (asks, backs up old values)
powershell -ExecutionPolicy Bypass -File tools\windows\setup-dev.ps1 -Apply -InstallMissing -Persist
```

| Switch | Effect |
|---|---|
| none | Dry run: prints `[ok]`, `[warn]`, `[fix]` (a problem) and `[plan]` (what `-Apply` would do) |
| `-Apply` | This PowerShell window only: `JAVA_HOME`, `PATH` (JDK, Gradle, platform-tools first). Creates `local.properties` if missing; never overwrites it |
| `-InstallMissing` | With `-Apply`: JDK 21 through `winget` (Eclipse Temurin); Gradle from `services.gradle.org`, SHA-256 checked against gradle.org before unzipping to `-GradleRoot` (default `C:\gradle`) |
| `-Persist` | With `-Apply`: `JAVA_HOME` and the front of `PATH` for your Windows **user** (never machine-wide). Old values go to `%USERPROFILE%\nova-env-backup-<time>.txt` first |
| `-Yes` | Skip the questions |
| `-JdkPath`, `-SdkPath`, `-GradleRoot`, `-GradleVersion` | Override what it looks for |

It never runs Git commands that change anything, never deletes files, never touches signing keys, secrets, phones or
the untracked Gradle wrapper files (it only reports them). It also warns when the repo is inside OneDrive and when
the PC has 8 GB RAM or less.

Checked in the cloud with PowerShell 7.7.1 on Linux: it parses with no errors and the dry run and `-Apply` paths run
(with stand-in JDK and Gradle folders). It has **not** been run on Windows yet; Windows-only parts (`winget`, RAM
via CIM, User-scope environment variables) are untested.
