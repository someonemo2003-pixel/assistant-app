# Testing record

Results of checks actually run. Each entry says where, on which commit, and the exact commands. Add new entries at
the top; keep old ones as history.

## 2026-12-24: cleanup branch `claude/nova-cleanup` against v7.7.48 (`3fc4e41`)

**Environment**: the owner's PC, Windows 11, JDK 21.0.13, Gradle 9.9.4 (CI uses 9.9.3), TDLib unpacked into `app/tdlib`, no
signing key. No emulator or phone.

**Command**: `gradle clean :app:testDebugUnitTest :app:assembleRelease :app:lintDebug --no-build-cache --rerun-tasks`

| Check | v7.7.48 | Cleanup branch |
|---|---|---|
| Unit tests | 240 run, 0 failed, 2 skipped | 255 run, 0 failed, 2 skipped |
| Lint (debug) | 0 errors, 100 warnings, 4 hints | 0 errors, 35 warnings |
| Release APK, unsigned | 22,819,872 bytes | 22,819,728 bytes |

The two skipped tests are `GemmaModelTest`: they need `GEMMA_TEST_DIR`, which only CI prepares.

## 2026-12-19: Phase 2 baseline (main) and Phase 3 validation (PR #31)

**Environment**: Claude cloud container, Linux x86_64, OpenJDK 21.0.13.1, Gradle 9.9.3 (same as CI), AGP 9.5.3,
Kotlin 2.4.21, Android SDK platform `android-37.2`, build-tools 36.0.0 and 37.0.0, TDLib from release
`tdlib-d18edaa` unpacked into `app/tdlib`. No signing key and no `TG_*` variables (debug builds use the debug key;
release builds are unsigned). No emulator or phone.

**Command** (both commits):

```
gradle :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug --continue
```

| Check | main `7462f04` (v7.7.31) | PR #31 branch (`6edc19a` + Phase 3 fixes) |
|---|---|---|
| `compileDebugKotlin` | Pass | Pass |
| `testDebugUnitTest` | 18 suites, 77 tests: 75 passed, 0 failed, 2 skipped (`GemmaModelTest`, needs `GEMMA_TEST_DIR`) | Same: 77 tests, 75 passed, 0 failed, 2 skipped |
| `assembleDebug` | Pass, 42,371,084 bytes | Pass, 33,001,725 bytes (Material icon libraries removed) |
| `assembleRelease` (R8, shrink resources, `lintVitalRelease`) | Pass, unsigned 18,956,043 bytes | Pass, unsigned 18,939,188 bytes |
| `lintDebug` (full lint) | **Fails**: 13 errors, 206 warnings, 5 hints | **Fails with the same 13 errors**, 204 warnings, 5 hints. No new errors |

APK sizes depend on the build number and TDLib, so compare them only within one environment.

### Full-lint errors (present on main, unchanged by PR #31)

| Lint id | Where (under `app/src/main/java/com/myassistant/app/`) |
|---|---|
| `MissingPermission` | `prayer/Prayers.kt:231`, `focus/QuranPlayer.kt:103`, `reading/Reading.kt:130`, `terminal/Termux.kt:183`, `update/Updater.kt:108`, `update/Updater.kt:186` |
| `NewApi` | `admin/DnsFilterVpn.kt:40` (×2), `control/EdgeExtension.kt:66`, `control/EdgeExtension.kt:69`, `admin/ProtectionLock.kt:76`, `admin/ProtectionLock.kt:79` |
| `RememberReturnType` | `ui/TelegramShieldScreen.kt:149` |

Most `MissingPermission` calls post notifications inside `runCatching`, so a missing permission is swallowed, not a
crash. The `NewApi` findings above refer to the minimum SDK at the time of PR #31.
The current app requires Android 13 (`minSdk 33`). Guard calls to newer APIs by SDK level. Top warnings on main: `UseKtx` 142,
`ObsoleteSdkInt` 23, `ApplySharedPref` 9, `StaticFieldLeak` 5.

Lint differences branch vs main, warnings only: `res/raw/nova_thinking.json` unused (removed with Lottie); an unused
`navy` colour that the branch added was removed in Phase 3. `R.color.icon_bg`, `drawable/ic_launcher_art.png` and
`drawable/nova_moon.webp` are unused on both.

### Fixes for the 13 errors (branch `claude/fix-old-lint-errors`, stacked on PR #31)

Each fix adds the check lint asks for. None changes what the app does when the check passes, and in every case the
old code already ended the same way when it failed (inside `runCatching`).

| Lint id | Where | Fix | Why behaviour is the same |
|---|---|---|---|
| `MissingPermission` | `Prayers.onHalf`, `Reading.notify`, `Updater.notify` | Return early on Android 13+ without `POST_NOTIFICATIONS`, the same guard `Reminders.notify` already uses | Without the permission Android drops the notification anyway. The only skipped work is creating the channel and building the notification |
| `MissingPermission` | `Updater.backgroundCheck`, `Termux` job notification | Post only when Android < 13 or the permission is granted. The guard wraps just the `notify` call | `backgroundCheck` still records the version as asked before posting, as before |
| `MissingPermission` | `QuranPlayer.turnOnBluetooth` | Call `enable()` only when Android < 12 or `BLUETOOTH_CONNECT` is granted | Without it `enable()` threw `SecurityException`, which `runCatching` turned into `false`; now it returns `false` directly |
| `NewApi` | `DnsFilterVpn.phoneWideDnsOn` | `Build.VERSION.SDK_INT >= 29 &&` in front | Below Android 10 the call threw `NoSuchMethodError`, which `runCatching` turned into `false` |
| `NewApi` | `ProtectionLock.status` (`privateDnsMode`, `privateDnsHost`) | Device-owner getters only on Android 10+, else straight to the `Settings.Global` fallback | Same fallback values as when the call threw before |
| `NewApi` | `EdgeExtension` (MediaStore.Downloads) | `require(SDK_INT >= 29)` rewritten as `if (SDK_INT < 29) throw IllegalArgumentException(...)`, which lint understands | `require` throws the same exception with the same message |
| `RememberReturnType` | `TelegramShieldScreen` | `remember { if (linked) schedule(); 0 }` became `LaunchedEffect(Unit) { if (linked) schedule() }` | Runs once when the screen opens, as before; `schedule` uses `KEEP`-style unique work, so the call itself is unchanged |

Result on that branch (cloud, 2026-12-19): `compileDebugKotlin lintDebug testDebugUnitTest --continue` exit 0;
full lint **0 errors**, 202 warnings, 5 hints; 77 tests, 75 passed, 0 failed, 2 skipped. `pr-check.yml` there runs
full lint as a blocking step.

### PR #31 diff review (main...branch)

59 files. Checked mechanically and by reading:
- Per-file comparison of calls into the view model, settings, stores and system APIs, user-visible strings, and the
  number of click/toggle/dismiss handlers. Only cosmetic additions: haptic feedback and a send flash in the composer,
  the orb reading `vm.busy` and `Speaker.beat`.
- Non-UI code changes: `voice/Voice.kt` adds `Speaker.beat` (incremented in TTS `onRangeStart`); `MainActivity`
  system bars are now always dark (`SystemBarStyle.dark`); `app/build.gradle.kts` drops `material3`,
  `material-icons-core`, `material-icons-extended`, `lottie-compose` and adds `foundation`. No provider, agent,
  tool, storage, permission, service or manifest changes.
- `ModulePageScreen` passes Lunar colours to module web pages through the same CSS variables (`--bg`, `--surface`,
  `--text`, `--muted`, `--primary`, `--on-primary`, `--error`, `--line`); `color-scheme` is now always `dark`.

### Phase 3 fixes made on the branch

1. **Prayer lock button** (`prayer/PrayerLockActivity.kt`): the redesign had made the "صليت" button always enabled
   with a guard in `onClick`, so screen readers announced it as active during the countdown. It is disabled again
   until the time is up (as on main) and drawn at full strength through a new `LunarButton(dimWhenDisabled = false)`
   parameter, so the countdown stays readable.
2. **Large fonts**: `LunarTopBar` had a fixed 60 dp height and clipped its second line at 150 % font scale (chat
   header subtitle); `LunarChip` had a fixed 36 dp height. Both now use a minimum height.
3. Removed the unused `navy` colour from `res/values/themes.xml`.

After the fixes, `gradle :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` was re-run: exit 0, 18 suites,
77 tests, 75 passed, 0 failed, 2 skipped; debug APK 33,001,725 bytes; unsigned release APK 18,939,188 bytes.

### Rendered screens

Robolectric 4.18.1 (`@GraphicsMode(NATIVE)`, Compose `captureToImage`), run in a scratch copy (the harness is not in
the repo). Rendered: chat, chat working, error, empty chat, settings, memory, modules, voice panel and cards, setup,
chat forced LTR, typing, and chat/settings/empty/setup at 150 % font scale. Checked: Arabic RTL layout, English and
mixed messages laid out LTR inside the RTL app, no clipped text at 150 % after fix 2.
Not capturable this way: dialogs, menus, sheets (own windows), lock-screen activities, real Haze blur.

### Accessibility notes

- All 34 `LunarIconButton` uses have a content description.
- `NovaOrb` holds still when the system animator duration scale is 0, and uses
  `withInfiniteAnimationFrameNanos`.
- Lunar text sizes are in `sp`, so they follow the font-scale setting.

### Not tested here (needs the owner's PC or phone)

Voice input and the orb's listening glow; TTS and the per-word pulse (depends on the engine calling
`onRangeStart`); streaming answers on a real provider; file picking; Google sign-in; Gmail; Telegram shield;
Strict and Prayer lock screens on a device; device-owner features; real blur cost and frame timing; battery and RAM;
upgrade from v7.7.31 with existing data (needs a build signed with the production key).
