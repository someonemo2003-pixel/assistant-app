# Signing-key rotation

**Status: done.** Rotation has been on since v7.7.32, and `.github/signing/rotation-required` makes CI refuse a release
without the new key. The text below is the original runbook, written before it was turned on.

This branch adds everything needed to move Nova's release signing to a new key **without** forcing a reinstall,
using Android's APK Signature Scheme v3 key rotation (a "signing lineage" that says "the new key is the old key's
successor"). Phones that already have Nova accept the rotated APK as a normal update and keep all their data.

**Nothing changes until the owner turns it on.** With the repository variable `NOVA_KEY_ROTATION` unset (today),
the new step in `.github/workflows/build.yml` is skipped and releases are signed exactly as before.

## What was added

| File | What it does |
|---|---|
| `scripts/sign_rotated.sh` | Re-signs a release APK with the old key **and** the new key plus the lineage (`apksigner sign … --next-signer … --lineage …`). **Fail-closed** (see "Safeguards"). Reads passwords from environment variables only (`--ks-pass env:…`, `-storepass:env`), never prints them, never creates keys |
| `scripts/check_signing_continuity.sh` | Before publishing: once `.github/signing/rotation-required` is committed, refuses any release APK that isn't signed with the rotated key from the rotation API level on |
| `scripts/tests/test_signing_rotation.sh` | 22 positive and negative tests with disposable keys and a generated APK |
| `.github/workflows/build.yml` | New step **"Rotate signing key (only when NOVA_KEY_ROTATION is on)"** after "Build release APK" and before publishing. Skipped unless `vars.NOVA_KEY_ROTATION == 'on'`. When on and a secret is missing, it fails the job, so nothing is published |
| `docs/KEY-ROTATION.md` | This runbook |

`app/build.gradle.kts` is unchanged: Gradle still signs with the current key (`SIGNING_*`), and the script re-signs
that APK afterwards.

## Names used (secrets hold values; this file never does)

| Kind | Name | Holds |
|---|---|---|
| Variable | `NOVA_KEY_ROTATION` | `on` to rotate. Unset or anything else: off |
| Variable (optional) | `NOVA_ROTATION_MIN_SDK` | Lowest Android API that switches to the new key: `28` or `33`. Unset: 33 (Android 13). Any other value is refused |
| Secret (existing) | `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` | The current (old) key, as today |
| Secret (new) | `NEW_SIGNING_KEYSTORE_BASE64` | The new keystore, base64 |
| Secret (new) | `NEW_SIGNING_STORE_PASSWORD`, `NEW_SIGNING_KEY_ALIAS`, `NEW_SIGNING_KEY_PASSWORD` | Its passwords and alias (`KEY_PASSWORD` falls back to `STORE_PASSWORD`) |
| Secret (new) | `SIGNING_LINEAGE_BASE64` | The lineage file from `apksigner rotate`, base64 |
| Variable (new) | `NOVA_OLD_CERT_SHA256`, `NOVA_NEW_CERT_SHA256` | Certificate SHA-256 fingerprints of the current and the new key (public values, so variables, not secrets). Get them with `keytool -list -v -keystore <ks> -alias <alias>` (line `SHA256:`) |
| File (committed after migration) | `.github/signing/rotation-required` | `new_cert_sha256=<hex>` and `rotation_min_sdk=<28 or 33>`. Arms the continuity check |

## Safeguards (fail-closed)

`sign_rotated.sh` exits non-zero and leaves **no** output APK (temporary files are removed by an `EXIT` trap) unless:

1. **Identity:** the old and new keystores hold exactly the certificates `EXPECTED_OLD_CERT_SHA256` /
   `EXPECTED_NEW_CERT_SHA256` (CI: `NOVA_OLD_CERT_SHA256` / `NOVA_NEW_CERT_SHA256`).
2. **Lineage:** the lineage ends with OLD → NEW in that order; OLD keeps the installed-data capability (data survives
   the update) and does **not** have the rollback capability (old-key-only updates are refused after rotation).
3. **Rotation SDK:** `ROTATION_MIN_SDK` is unset (33) or exactly 28 or 33, the two tested configurations.
4. **Result:** the APK verifies; the lineage inside it equals the lineage file; and for **every API level from the APK's minSdk to 37** the
   signer Android would pick (a v3.1 block covering that level, else v3.0, else v2, as `apksigner verify
   --min-sdk-version N --max-sdk-version N` reports) is OLD below the rotation level and NEW from it on.

After the migration, `check_signing_continuity.sh` (a build.yml step before "Publish release") refuses a release whose
APK doesn't use the rotated key from the rotation level on. It is armed by committing
`.github/signing/rotation-required`; a repository variable alone can't disarm it. Before that file exists the step
only prints that there is nothing to check.

Tests (disposable keys, nothing real): `ANDROID_HOME=<sdk> bash scripts/tests/test_signing_rotation.sh`. They cover
both rotation levels, malformed and wrong fingerprints, a different new key, a reversed lineage, a lineage with
rollback, a lineage without installed data, bad rotation levels, leftover files after failure, and the continuity
check with and without the marker. In the cloud on 2026-12-19: 22 passed, 0 failed (apksigner 37.0.0).

## How Android treats a rotated APK (check these on the emulator, step A)

- **Android 13+ (API 33+)** with the default min SDK: verifies the v3.1 block, signed by the **new** key, and
  records the lineage. After that, an update signed **only** by the old key should be refused
  (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`), because the lineage gives the old key no rollback capability
  (`apksigner lineage --print-certs` shows `Has rollback capability: false`). That is what contains a leaked old key.
- **Android 9 to 12 (API 28–32)** with the default: verify the v3.0 block, which is still signed by the **old** key, so
  they keep accepting old-key APKs. To rotate them too, set `NOVA_ROTATION_MIN_SDK` to `28` (then the v3.0 block
  carries the new key and the lineage; there is no v3.1 block).
- **Android 8 (API 26–27)**: no v3 support. They verify the v2 block, signed by the old key, forever.

Verified in the cloud on 2026-12-19 with throwaway test keys and a Nova release APK built from `main` (apksigner
37.0.0): the default run gives `v2: true, v3: true, v3.1: true`, a v3.1 signer with the new key (`minSdkVersion=33`),
a v3.0 signer with the old key (`minSdkVersion=24, maxSdkVersion=32`), and a 2-signer lineage. With
`ROTATION_MIN_SDK=28` it gives `v3: true, v3.1: false`. A missing variable makes the script exit 2 without output. (These runs predate the safeguards below, which are covered by the test script.)
Install behaviour was **not** tested in the cloud (no emulator); that is step A.

## A. Emulator test (Codex, test keys only, before anything real)

Use throwaway keys made for the test. Never the real keystore, never the phone.

```bash
# 1. Throwaway keys and lineage (any passwords; these keys are thrown away after the test)
export OLD_STORE_PASSWORD=… OLD_KEY_PASSWORD=… NEW_STORE_PASSWORD=… NEW_KEY_PASSWORD=…
keytool -genkeypair -keystore old.jks -alias old -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$OLD_STORE_PASSWORD" -keypass "$OLD_KEY_PASSWORD" -dname CN=OldTest
keytool -genkeypair -keystore new.jks -alias new -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$NEW_STORE_PASSWORD" -keypass "$NEW_KEY_PASSWORD" -dname CN=NewTest
apksigner rotate --out lineage.bin \
  --old-signer --ks old.jks --ks-key-alias old --ks-pass env:OLD_STORE_PASSWORD --key-pass env:OLD_KEY_PASSWORD \
  --new-signer --ks new.jks --ks-key-alias new --ks-pass env:NEW_STORE_PASSWORD --key-pass env:NEW_KEY_PASSWORD

# 2. A release APK signed with the old test key only (what phones have today)
#    Build with no SIGNING_* set and no app/signing/ keystore -> app-release-unsigned.apk
gradle assembleRelease
apksigner sign --ks old.jks --ks-key-alias old --ks-pass env:OLD_STORE_PASSWORD --key-pass env:OLD_KEY_PASSWORD \
  --out old-only.apk app/build/outputs/apk/release/app-release-unsigned.apk

# 3. The rotated APK, made by the same script CI uses
export OLD_KEYSTORE=old.jks OLD_KEY_ALIAS=old NEW_KEYSTORE=new.jks NEW_KEY_ALIAS=new SIGNING_LINEAGE=lineage.bin
# the "SHA256:" line of: keytool -list -v -keystore old.jks -alias old   (and the same for new.jks)
export EXPECTED_OLD_CERT_SHA256=… EXPECTED_NEW_CERT_SHA256=…
bash scripts/sign_rotated.sh old-only.apk rotated.apk
```

On Windows, `apksigner` is `apksigner.bat` in `%ANDROID_HOME%\build-tools\<version>\`, and the script needs Git Bash.

Then, on an **emulator** (not the phone):

1. API 33+ image: `adb install old-only.apk`, open Nova, create data (a chat message, a memory, a setting).
2. `adb install -r rotated.apk`. Expect success; open Nova and check the data is still there.
3. `adb shell dumpsys package com.myassistant.app | grep -A3 -i signatures` should now show the new certificate.
4. `adb install -r old-only.apk` (an old-key-only "update"). Expect `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. If it
   installs, rotation does **not** contain a leaked old key on that Android version: record it and stop.
5. Repeat 1–4 on an API 30 or 31 image twice: with the default (step 4 is expected to install there) and with
   `ROTATION_MIN_SDK=28` (step 4 is expected to fail).
6. Device-owner check: Nova runs as device owner on the owner's phone. If the emulator test can set it
   (`adb shell dpm set-device-owner com.myassistant.app/.admin.AdminReceiver` on a fresh emulator with no accounts;
   check the receiver name in `AndroidManifest.xml`), repeat steps 1–2 and confirm Nova is still device owner after the
   rotated update (`adb shell dpm list-owners`).
7. The in-app updater installs through `PackageInstaller`; if possible, serve `rotated.apk` the same way and confirm
   it installs.

## B. Production rollout (owner only, each step needs the owner's go-ahead)

On Windows, steps 2–4 are written out as PowerShell in [KEY-ROTATION-WINDOWS.md](KEY-ROTATION-WINDOWS.md).

1. Finish Phase 0 first: decide whether the current key is compromised and which Android versions the phones run.
2. On the owner's PC, offline: create the new keystore (RSA 4096 or EC P-256, long validity) and make the lineage
   with the **real current key** as old signer (`apksigner rotate`, as in A.1).
3. Back up the new keystore, its passwords **and** `lineage.bin` in at least two safe places. Losing the new key
   after rotation means no more updates for rotated phones.
4. Add the new secrets (`base64 -w0 new.jks`, `base64 -w0 lineage.bin` for the two `_BASE64` ones) and the variables
   `NOVA_OLD_CERT_SHA256` / `NOVA_NEW_CERT_SHA256`. Optionally set `NOVA_ROTATION_MIN_SDK` (28 or 33). Then set the
   variable `NOVA_KEY_ROTATION` to `on`.
5. Publish the next release the normal way (`docs/RELEASES.md`). Download the published APK and check it:
   `apksigner verify --verbose --print-certs` and `apksigner lineage --in <apk> --print-certs`.
6. Let one phone update through the app, check data and device owner, then the rest.
7. Once phones run the rotated release, commit `.github/signing/rotation-required` (`new_cert_sha256=…`,
   `rotation_min_sdk=…`). From then on CI refuses to publish an APK without the rotated key.

## Rules after rotation

- **Keep `NOVA_KEY_ROTATION` on for every later release**, with the same new key and lineage. Turning it off makes
  old-key-only APKs again, which rotated phones should refuse (step A.4). Before any phone has installed a rotated
  release, turning it off is harmless.
- Local debug builds are signed with the old key (`app/build.gradle.kts` signs debug with the same `stable` config),
  so they won't install over a rotated release. Use an emulator, or uninstall on a test device only.
- The modules signing key (`NOVA_MODULES_KEY`, `modules.yml`) is separate and not affected.
- Rotating a third time: `apksigner rotate --in lineage.bin --out lineage2.bin --old-signer <new> --new-signer <newer>`,
  then sign with `--lineage lineage2.bin` and the newest key as `--next-signer`. The script supports two signers per
  call (current and next); a longer chain is still one `--lineage` file.
