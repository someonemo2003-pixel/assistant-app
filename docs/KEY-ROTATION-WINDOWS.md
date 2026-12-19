# Key rotation on Windows: making the new key and lineage (track K, steps K.1–K.3)

This is the owner's runbook for `docs/KEY-ROTATION.md` part B, steps 2–4, written for PowerShell on the owner's
Windows PC.
- Only the owner runs it, or an agent with the owner watching. **No key, password or base64 text is ever pasted
  into a chat, a file in the repo, or a commit.**
- Claude never sees the keys. Codex may type the commands, but must not print, copy or log passwords or key files.

**What you'll end up with:**
- A new keystore.
- A lineage file that says "the new key follows the old key".
- Two public fingerprints.
- Then the GitHub secrets and variables for `build.yml`.

Nothing reaches users until a release is published (plan step 7.2), and PR #33 must be merged before that.

## 0. Before you start

- **The old (current) keystore file is required.** The lineage must be signed by the old key, and GitHub secrets
  can't be read back.
  - The file is still in this repo's history: commit `0cace91` has `app/signing/assistant.keystore`.
  - Its alias and passwords are written in `app/build.gradle.kts` at the same commit (`keyAlias`, `storePassword`,
    `keyPassword`). Read them on your screen only, from any clone of the repo:
    ```powershell
    New-Item -ItemType Directory -Force C:\nova-keys | Out-Null
    cd <your repo folder>
    git fetch origin
    cmd /c "git show 0cace91:app/signing/assistant.keystore > C:\nova-keys\old.keystore"   # cmd keeps the bytes intact; PowerShell's > would corrupt the file
    git show 0cace91:app/build.gradle.kts | Select-String 'keyAlias|storePassword|keyPassword'
    ```
  - This is also why the key counts as exposed: the file and its passwords are public in the history.
  - Step 2 below checks the file against the v7.7.31 certificate.
- **Work folder:** `C:\nova-keys`. It's outside the repo and outside OneDrive, so nothing syncs or gets committed.
- **Tools:**
  - `keytool`, from JDK 21 (after step 1.3, `java -version` shows 21).
  - `apksigner.bat`, from `%ANDROID_HOME%\build-tools\37.0.0\`.

```powershell
New-Item -ItemType Directory -Force C:\nova-keys | Out-Null
cd C:\nova-keys
$bt = "$env:LOCALAPPDATA\Android\Sdk\build-tools\37.0.0"   # change if your SDK is elsewhere
& "$bt\apksigner.bat" version                              # prints 0.9 or similar
keytool -help 2>&1 | Select-Object -First 1
```

## 1. Passwords into this window only

These are held in this PowerShell window's memory and are gone when it closes. Nothing is written to disk. Choose a
**new, long, unique** password for the new key and save it in a password manager first.

```powershell
function Set-SecretEnv($name, $prompt) {
  $s = Read-Host $prompt -AsSecureString
  [Environment]::SetEnvironmentVariable($name, [Runtime.InteropServices.Marshal]::PtrToStringBSTR(
    [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)), 'Process')
}
Set-SecretEnv OLD_STORE_PASSWORD 'Old keystore password'
Set-SecretEnv OLD_KEY_PASSWORD   'Old key password (often the same)'
Set-SecretEnv NEW_STORE_PASSWORD 'NEW keystore password'
Set-SecretEnv NEW_KEY_PASSWORD   'NEW key password (use the same as the store password)'
$OLD_ALIAS = '<old key alias>'      # the alias of the current key (same as the SIGNING_KEY_ALIAS secret)
$NEW_ALIAS = 'nova2026'
```

## 2. Check that the old keystore is really the release key

```powershell
keytool -list -v -keystore old.keystore -alias $OLD_ALIAS -storepass:env OLD_STORE_PASSWORD | Select-String 'SHA256:'
```

It **must** show `6C:3D:D0:21:A8:F1:A6:7C:81:7B:93:BB:A7:64:1C:78:18:C9:2B:94:29:A2:69:8F:73:1F:17:6A:DF:21:09:ED`.
That is the certificate of v7.7.31 (Phase 0, step 0.1). If it doesn't match, stop: this is not the release key.

## 3. Create the new key (K.1)

```powershell
keytool -genkeypair -keystore new.keystore -storetype PKCS12 -alias $NEW_ALIAS `
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Nova, O=Nova" `
  -storepass:env NEW_STORE_PASSWORD -keypass:env NEW_KEY_PASSWORD
keytool -list -v -keystore new.keystore -alias $NEW_ALIAS -storepass:env NEW_STORE_PASSWORD | Select-String 'SHA256:'
```

Write down the new `SHA256:` line. It's public, so it's fine to share with Claude.

## 4. Make the lineage (K.1)

```powershell
& "$bt\apksigner.bat" rotate --out lineage.bin `
  --old-signer --ks old.keystore --ks-key-alias $OLD_ALIAS --ks-pass env:OLD_STORE_PASSWORD --key-pass env:OLD_KEY_PASSWORD `
  --new-signer --ks new.keystore --ks-key-alias $NEW_ALIAS --ks-pass env:NEW_STORE_PASSWORD --key-pass env:NEW_KEY_PASSWORD
& "$bt\apksigner.bat" lineage --in lineage.bin --print-certs
```

**Expected:** two signers, the old one first and then the new one. The old one shows
`Has installed data capability: true` and `Has rollback capability: false`.

## 5. Optional but recommended: dry run with the real keys (emulator only)

This uses PR #33's own script, in the `C:\nova\rotation` worktree, from Git Bash. The script now finds
`apksigner.bat` by itself.

```bash
cd /c/nova/rotation && git fetch origin && git checkout --detach origin/claude/signing-key-rotation
gradle :app:assembleRelease          # unsigned: app/build/outputs/apk/release/app-release-unsigned.apk
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"
export OLD_KEYSTORE=/c/nova-keys/old.keystore OLD_KEY_ALIAS='<old alias>' NEW_KEYSTORE=/c/nova-keys/new.keystore NEW_KEY_ALIAS=nova2026
export SIGNING_LINEAGE=/c/nova-keys/lineage.bin
export EXPECTED_OLD_CERT_SHA256=6c3dd021a8f1a67c817b93bba7641c7818c92b9429a2698f731f176adf2109ed EXPECTED_NEW_CERT_SHA256='<new SHA256>'
# the four *_PASSWORD variables: set them again in Git Bash with: read -rs OLD_STORE_PASSWORD; export OLD_STORE_PASSWORD  (and so on)
bash scripts/sign_rotated.sh app/build/outputs/apk/release/app-release-unsigned.apk /c/nova-keys/rotated-dryrun.apk; echo "exit=$?"
```

**Expected:** `exit=0`. The output APK is for an **emulator only**. Delete it after the check. It's signed with the
real keys, so never share it or install it on a phone.

## 6. Back up (K.2), before anything goes to GitHub

Copy **`new.keystore`, `lineage.bin` and the new passwords** to at least two safe places. For example:
- an encrypted USB stick kept at home;
- a password manager that supports file attachments.

Losing the new key after phones have rotated means those phones can never be updated again without losing data.
Don't put the backups in OneDrive, in the repo, or in a chat.

## 7. GitHub secrets and variables (K.3, approval A-7)

On GitHub, go to the repo's Settings, then Secrets and variables, then Actions.

Copy each base64 value straight to the clipboard, never to the screen:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes('C:\nova-keys\new.keystore')) | Set-Clipboard   # paste into NEW_SIGNING_KEYSTORE_BASE64
[Convert]::ToBase64String([IO.File]::ReadAllBytes('C:\nova-keys\lineage.bin'))  | Set-Clipboard   # paste into SIGNING_LINEAGE_BASE64
Set-Clipboard -Value ' '                                                                          # clear the clipboard afterwards
```

| Kind | Name | Value |
|---|---|---|
| Secret | `NEW_SIGNING_KEYSTORE_BASE64` | clipboard from the first line above |
| Secret | `NEW_SIGNING_STORE_PASSWORD` | the new store password |
| Secret | `NEW_SIGNING_KEY_ALIAS` | `nova2026` |
| Secret | `NEW_SIGNING_KEY_PASSWORD` | the new key password |
| Secret | `SIGNING_LINEAGE_BASE64` | clipboard from the second line above |
| Variable | `NOVA_OLD_CERT_SHA256` | `6c3dd021a8f1a67c817b93bba7641c7818c92b9429a2698f731f176adf2109ed` |
| Variable | `NOVA_NEW_CERT_SHA256` | the new SHA-256 (colons are fine) |
| Variable | `NOVA_ROTATION_MIN_SDK` | leave unset (33), or `28` only after an Android 11/12 emulator check |
| Variable | `NOVA_KEY_ROTATION` | `on`. **Set this last**, after PR #33 is merged and everything above is in |

Leave the existing `SIGNING_*` secrets as they are: they are the old key, and the rotation step needs them.

## 8. Clean up this window and the work folder

```powershell
'OLD_STORE_PASSWORD','OLD_KEY_PASSWORD','NEW_STORE_PASSWORD','NEW_KEY_PASSWORD' | ForEach-Object { Remove-Item "Env:$_" -ErrorAction SilentlyContinue }
Remove-Item C:\nova-keys\rotated-dryrun.apk -ErrorAction SilentlyContinue
```

After the backups in step 6 are confirmed, keep `C:\nova-keys` only if the PC is trusted and encrypted
(BitLocker). Otherwise remove it. The owner decides.

## 9. Then

- Tell Claude the result in the plan's 3.3 format: fingerprints only, never passwords.
- Claude checks the next release (plan step 7.3). In the APK, the v3.1 signer must be the new key, the lineage must
  be present, and the v2/v3.0 signer must stay the old key.
- After the phone has updated, Claude commits `.github/signing/rotation-required` (approval A-8).
