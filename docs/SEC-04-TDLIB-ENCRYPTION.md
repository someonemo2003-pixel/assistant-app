# SEC-04: encrypting the Telegram (TDLib) database with an Android Keystore key

Status: **implemented behind a build flag, off by default** (`telegram/TdCrypto.kt`, `TdCryptoPlan.kt`, `TdKeyBlob.kt`;
build with `-PnovaTdlibEncrypt=true` to turn migration on). Owner decisions in §8 taken as recommended: stay
unencrypted after 3 failed tries, migrate only in the foreground or while charging, leave the file cache alone, add
`dataExtractionRules`. Emulator verification (§6) is still to do. The original design text follows.

Original status: **design only**. No code or production behaviour changes. Written 2026-12-19 against `main` 7462f04 and TDLib
commit `d18edaa2992e9caf2968d44b5fb8bec52ebd1e66` (`.github/workflows/tdlib.yml`).

## 1. Today

`telegram/TgShield.kt` → `sendParams()` answers `AuthorizationStateWaitTdlibParameters` with `SetTdlibParameters`:

| Parameter | Value today |
|---|---|
| `databaseDirectory` | `filesDir/tdlib` (app-private) |
| `filesDirectory` | `cacheDir/tdlib-files` |
| `databaseEncryptionKey` | **`ByteArray(0)`: no encryption** |
| `useFileDatabase` / `useChatInfoDatabase` / `useMessageDatabase` | `false` / `true` / `false` |

The database holds the Telegram session (authorization keys) and chat info for the shield. App-private storage
protects it from other apps, but not from anyone with root, a full-disk image of an unlocked phone, or a device
backup or transfer that includes app data.

What TDLib offers (from `td_api.tl` at the pinned commit):

- `setTdlibParameters.database_encryption_key`: "Encryption key for the database. If the encryption key is invalid,
  then an error with code 401 will be returned."
- `setDatabaseEncryptionKey new_encryption_key:bytes`: "Changes the database encryption key. Usually, the encryption
  key is never changed and is stored in some OS keychain."

So the migration is: open the existing database with the empty key, then call `setDatabaseEncryptionKey(K)`. After
that, every start passes `K` in `setTdlibParameters`.

## 2. Goals and non-goals

**Goals**
- The TDLib database is encrypted with a random 32-byte key `K`.
- `K` never sits on disk in clear: it is wrapped by a non-exportable AES-256-GCM key in the Android Keystore.
- The owner's existing Telegram session survives. Re-linking is the last resort, never the normal path.
- Any interruption (crash, kill, reboot, full disk) leaves a state that the next start can finish or roll back.

**Non-goals**
- Protecting against an attacker who controls the running app or a rooted, unlocked phone. They can call the
  Keystore through the app.
- Encrypting `filesDirectory` (cache). With `useFileDatabase = false`, it holds only downloaded files, which the
  shield doesn't need. It can be cleared at migration time.
- Changing the shield's behaviour, the Telegram app id, or SEC-02.

## 3. Key design

| Item | Choice |
|---|---|
| Database key `K` | 32 random bytes from `SecureRandom` |
| Wrapping key | Android Keystore, alias `nova_tdlib_wrap_v1`, AES-256, `BLOCK_MODE_GCM`, `PURPOSE_ENCRYPT or DECRYPT`, `setRandomizedEncryptionRequired(true)`, **no** user authentication (the shield runs in the background); StrongBox if available, else TEE |
| Stored blob | `noBackupFilesDir/tdlib_key.v1`: `version(1) ‖ iv(12) ‖ ciphertext+tag`, with AAD `"nova-tdlib-v1" ‖ packageName` |
| State | `SharedPreferences("tdlib_crypto")`: `state` ∈ {`plain`, `migrating`, `encrypted`, `lost`}, `attempts`, `last_error`, `migrated_at` |

Reuse the pattern of `security/SecretStore.kt`, which already uses an AES-GCM Keystore key, but use a **separate
alias**. That way a problem with one key can't take the other secrets with it.

The blob goes in `noBackupFilesDir`, which Android excludes from backups and transfers. As a result, a copied
database without its key is detected as `lost` (section 6), and the key is never copied in clear.

## 4. Migration state machine

```
            start, db exists, state=plain
plain ──────────────────────────────────────────► migrating ──(verify ok)──► encrypted
  ▲                                                  │
  └──────────(rollback: restore backup copy)─────────┘ (any failure before verify)
```

Run at shield start, before `Client.create`, and only when **all** of these hold:
- the shield is linked;
- `state = plain`;
- there is enough free space (section 5.3);
- the app is in the foreground or charging, to avoid a kill during a background start.

Otherwise start as today and try again next time.

1. **Prepare.**
   - Create the Keystore key if missing, generate `K` and write the wrapped blob with `fsync`.
   - Read the blob back and unwrap it. Compare it with `K` in memory. If they differ, abort and stay `plain`.
2. **Snapshot.**
   - Copy `filesDir/tdlib` to `filesDir/tdlib.plain-backup` (file copy and `fsync`) while TDLib is **not** running.
   - Write `state = migrating`, using `commit()`, not `apply()`.
3. **Re-key.**
   - Start TDLib with the empty key and wait for `AuthorizationStateReady`, or for any post-parameters state for an
     unlinked session.
   - Send `SetDatabaseEncryptionKey(K)` and wait for `Ok`.
4. **Close.** Send `Close`, wait for `AuthorizationStateClosed`, then drop the client.
5. **Verify.**
   - Start TDLib with `databaseEncryptionKey = K` and expect `AuthorizationStateReady`.
   - Run one cheap authorized call (`getMe`) and expect success.
   - Close again.
6. **Commit.** Write `state = encrypted` and `migrated_at` (`commit()`). Then delete `tdlib.plain-backup` securely
   (overwrite is best effort on flash; deleting is what matters).
7. Start normally with `K`.

**Rollback**, when any step from 3 to 5 fails or times out (for example after 60 s):
1. Close TDLib.
2. Delete `filesDir/tdlib` and rename `tdlib.plain-backup` back to `tdlib`.
3. Write `state = plain` and `attempts++`.
4. Delete the blob and report through `Reporter.report(…, "TDLib encryption migration rolled back")`.

After 3 rolled-back attempts, stop trying until the next app update, and show this in diagnostics (`nova_diagnosis`).

## 5. Failure cases

### 5.1 Interruption (process killed, reboot, power loss)

| Found at start | Meaning | Action |
|---|---|---|
| `state = migrating`, backup present | Died during steps 3–5 | **Roll back**: restore the backup, `state = plain`, try again next start |
| `state = migrating`, backup missing | Should not happen (step 6 writes `encrypted` before deleting the backup); only if the backup was removed from outside | Try `K` from the blob. If that works, `state = encrypted`. If not, try the empty key. If neither works, go to 5.3 |
| `state = encrypted`, blob present | Normal | Unwrap `K`, start with it |
| `state = plain`, `tdlib.plain-backup` present | Died after a rollback | Delete the stale backup and keep the plain database |

The order of writes guarantees that a backup of the plain database exists whenever the database might be
half-migrated. TDLib's own re-key should be atomic, but the design doesn't rely on that.

### 5.2 Low disk space
- Required free space is `2 × size(filesDir/tdlib) + 20 MB`, for the backup plus TDLib's re-key work.
  - Check it with `StatFs(filesDir)`.
  - If it isn't available, skip the migration, record `last_error = "low_space"` and try again later.
- If writing fails mid-way (`IOException`, `ENOSPC`), it is treated as a rollback.

### 5.3 Key invalidation or loss

The Keystore key can disappear:
- after a factory reset;
- after a device-to-device transfer that copied app data but not the Keystore;
- on some devices after a lock-screen change. That case does not apply here, because the key does not require user
  authentication. Still treat it as possible.

Detected as: `KeyPermanentlyInvalidatedException`, `UnrecoverableKeyException`, a missing alias, an AEAD failure on
unwrap, or TDLib returning **401** for `K`.

Action:
1. Set `state = lost`.
2. Close TDLib and move `filesDir/tdlib` aside to `tdlib.lost-<time>`. Delete it after 7 days or on the next
   successful link.
3. Delete the blob and the alias.
4. Start fresh (empty database, which generates a new `K` at its first migration).
5. Tell the user once: "Telegram protection needs to be linked again", using the existing relink flow
   (`TgShield.relink`).

Losing the database only loses the local session. Telegram itself is unaffected, and the owner can terminate the
old session from Telegram's settings.

### 5.4 App updates
- Updates keep `filesDir`, `noBackupFilesDir` and the Keystore key, as long as the signing identity continues. With
  key rotation (#33), the lineage keeps the installed-data capability, so data and Keystore entries are preserved.
  **Verify this on the emulator together with the rotation test.**
- A new TDLib version opens the encrypted database with the same key. TDLib upgrades its schema itself.
- A downgrade to a build without this feature would start with the empty key and get 401. That build has no
  recovery path, so the shield would show an error until a relink. Don't ship downgrades, or keep the "state lost"
  handling in every build after the first encrypted one.

### 5.5 Backup and transfer limitations
- `android:allowBackup="false"` (manifest) disables cloud and `adb` backup. For apps that target API 31+, Android
  documents that `allowBackup="false"` **does not** disable device-to-device transfer. Nova targets 35, so add
  `android:dataExtractionRules` that exclude `tdlib` and `tdlib_crypto.xml`.
  - Even without that rule, the blob is in `noBackupFilesDir` and the Keystore key never leaves the device. A
    transferred database can't be opened, and it lands in 5.3.
- No user-visible backup of the Telegram session exists or is planned. Re-linking is the recovery path.

## 6. Verification plan (Codex, emulator first, never the owner's phone first)

1. **Unit-level.** Pure state-machine function `next(state, files, keyStatus) → action`, with JVM tests for every row
   in sections 4 and 5.1.
2. **Emulator, test Telegram account.**
   1. Link on a build without encryption.
   2. Update to the build with encryption.
   3. Expect `state = encrypted`, the shield `ready`, and `getMe` OK.
   4. Check that the files are no longer SQLite in clear: `adb shell run-as … head -c 16 files/tdlib/db.sqlite` should
      not be `SQLite format 3`.
3. **Kill tests.** `adb shell am kill` at each step (inject delays in a test build). The next start must reach
   `plain`+working or `encrypted`+working, never broken.
4. **Low space.** Fill the emulator's `/data` and expect "skipped, low_space" with no change.
5. **Key loss.** Delete the Keystore alias (test-only hook) and expect `lost`, a relink prompt and a clean
   start.
6. **Update with rotation.** Encrypted database plus a rotated-key update (#33) should stay `encrypted` and `ready`.
7. Only then: Nova Dev on the owner's phone (with `-PnovaDevOptIns=telegram`) with a spare account, then
   production.

## 7. Rollout

- Behind a flag that is off by default (`tdlib_encrypt_enabled`), shipped dark first. Turn it on for Nova Dev, then
  for production after the emulator plan passes.
- Diagnostics (`nova_diagnosis`) show `state`, `attempts`, `last_error`, `migrated_at` and whether the key is
  StrongBox-backed.
- Rollback lever: switching the flag off stops new migrations. It **does not** decrypt existing databases. If that is
  ever needed, `setDatabaseEncryptionKey(ByteArray(0))` with the old key loaded is the reverse operation, with the
  same backup, verify and commit steps.

## 8. Decisions for the owner

1. Is a one-time **relink risk** acceptable if the migration fails 3 times, or should it then stay unencrypted?
   Recommended: stay unencrypted, report, and don't force a relink.
2. Should the migration run only while charging and in the foreground (safer), or at any start?
3. Should the cache (`tdlib-files`) be cleared during migration?
4. Should `dataExtractionRules` be added in the same change? Recommended: yes.

## 9. Assumptions to verify on the pinned TDLib

- `setDatabaseEncryptionKey` re-encrypts both the binlog (which holds the session) and the SQLite chat-info database,
  and returns `Ok` only after it has persisted the change.
- A wrong key returns 401 and never deletes or overwrites the database.
- `Close` followed by a new `Client.create` in the same process works, as the relink flow already does.
