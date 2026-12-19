# Releases and GitHub Actions

Three workflows live in `.github/workflows/`.

## `build.yml`: build, test and publish the APK

**Triggers**: push to `main` (ignoring `modules/**`, `scripts/sign_modules.py`, `modules.yml` and `tdlib.yml`
changes), push of a tag matching `v*`, or a manual run (`workflow_dispatch`). Pushes to other branches do **not**
run it, and it has no pull-request trigger; pull requests are checked by `pr-check.yml` instead.

**Every run**: JDK Temurin 21, Gradle 9.9.3, Python 3.11 → prepares EmbeddingGemma reference data
(`tools/ci/gemma_ref.py`, cached) → downloads `tdlib.zip` from the `tdlib-<commit>` release → decodes the signing key
from secrets (fails if `SIGNING_KEYSTORE_BASE64` is missing) → `gradle testDebugUnitTest assembleRelease` →
writes a trimmed log and force-pushes it to the `ci-logs` branch as `last-build.log`.

**Publishing**: a GitHub Release (marked latest, with the signed APK) is created when a version is detected:
1. the run is for a pushed tag `vX.Y.Z`; or
2. the head commit message on `main` contains `[release vX.Y.Z]`; or
3. the run was started by hand: version `v0.<run number>`. **A manual run publishes a release.**

Every installed Nova checks `releases/latest` and updates itself (`update/Updater`), so publishing reaches users.
`versionCode` is the Actions run number; `versionName` is the detected version (or `0.1.<run>`).

The workflow also contains a "build branch" path (`claude/build-X.Y.Z` builds an artifact without publishing), but
because the trigger only lists `main`, pushes to such branches never start the workflow. See `KNOWN-ISSUES.md`.

**How to release**: merge to `main`, then either push a tag (`git tag v7.8.0 && git push origin v7.8.0`) or merge with
`[release v7.8.0]` in the merge commit message. Without either, the merge is built and tested but not published.

## `pr-check.yml`: pull-request check (never publishes)

On pull requests to `main` (ignoring docs, markdown and `modules/**`): JDK 21, Gradle 9.9.3, TDLib download, then
`gradle testDebugUnitTest assembleRelease` (unsigned, R8, vital lint) and full `lintDebug`, which is blocking: any
lint error fails the check (the 13 old ones are fixed on this branch; warnings don't fail it). Read-only token, no secrets, uploads test and lint reports for 7 days.
Use it instead of a manual `build.yml` run to check work.

## `modules.yml`: signed modules

On push to `main` touching `modules/**` or `extensions/**` (or by hand): signs each module with
`NOVA_MODULES_KEY` (`scripts/sign_modules.py`) and force-pushes the result to the `modules-dist` branch. Phones pick
it up within 6 hours or immediately from `/modules`.

## `tdlib.yml`: Telegram library

Builds TDLib for arm64 from Telegram's source at `TDLIB_COMMIT` and publishes `tdlib.zip` as release
`tdlib-<first 7 chars>`. Runs by hand or when `tdlib.yml` changes on `main`. Changing `TDLIB_COMMIT` requires this
workflow to finish before `build.yml` can build.

## Signing key

All APKs must be signed with the same key (repo secrets `SIGNING_*`) or existing users can't update without losing
data. Never rotate it casually; never commit it.
