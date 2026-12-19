# Device test plan (phase 4: Nova Dev on the owner's phone)

This is the checklist for step 4.2 of the plan in `NOVA-STATUS.md` (repo root, `main`). It covers the combined
preview (draft PR #38: PRs #31–#37 and #39 together), installed as **Nova Dev** next to the real Nova. Each item
has steps, the expected result, and the PR it checks.

## Before you start

- **APK:** Nova Dev built on the PC from the preview worktree (plan step 3.3, `gradle :app:assembleDev`).
  - A cloud-built copy exists too (`nova-dev-preview-<sha>.apk` in the Claude project files). It is signed with a
    different debug key, so switching between the two needs `adb uninstall com.myassistant.app.dev` first.
  - Use one source and stay with it.
- **Install:** `adb install app\build\outputs\apk\dev\app-dev.apk`. Use `adb install -r` for later updates of
  Nova Dev.
- **Check the real Nova is untouched:**
  - `adb shell pm list packages com.myassistant.app` lists both `com.myassistant.app` and
    `com.myassistant.app.dev`.
  - `adb shell dpm list-owners` still names `com.myassistant.app`.
- **Never:**
  - `adb uninstall com.myassistant.app`;
  - install a debug or release APK over the real Nova;
  - grant Nova Dev device admin, VPN, accessibility or notification access unless an item below says so.
- **Default build:** every phone-wide integration is off in Nova Dev (`docs/NOVA-DEV.md`). These items are written
  for that default build (`DEV_OPT_INS` empty).
- **Telegram:** a PC build without the `TG_API_ID`/`TG_API_HASH` environment variables has no Telegram app id
  (PR #34). Nova Dev's Telegram is off anyway.
- **Recording results:**
  - Mark each item PASS, FAIL or N/A.
  - For a FAIL: the steps, what you saw, and a screenshot (`adb exec-out screencap -p > item-<n>.png`).
  - For a crash: `adb logcat -d -t 2000 --pid=$(adb shell pidof com.myassistant.app.dev) > crash-<n>.txt`.
  - Report in the plan's section 3.3 format and update the ledger.

## 1. Lunar Soul look (PR #31)

| # | Steps | Expected |
|---|---|---|
| 1.1 | Open Nova Dev for the first time | Moon splash, then the setup or main screen. The launcher icon is the moon on an **amber** background, labelled "Nova Dev" |
| 1.2 | Main chat screen, no messages | Empty state with the Nova Orb idle; night-sky background; glass composer at the bottom. No clipped text |
| 1.3 | Phone in Arabic (RTL) | Layout mirrored correctly; IBM Plex Sans Arabic font; icons on the correct side |
| 1.4 | Android font size and display size at maximum | Text grows; nothing clipped or overlapping in chat, composer, settings, prayer button (fixed in `366aec7`) |
| 1.5 | Open every menu, dialog and bottom sheet you can find (settings, model picker, attachments, long-press on a message) | Each opens in the Lunar style, closes with back and with a tap outside, no Material leftovers |
| 1.6 | Scroll a long chat quickly | Smooth; note any stutter, especially behind the blurred glass. Subjective: write "smooth", "slight stutter" or "bad" |
| 1.7 | Turn on Android "Remove animations" (Accessibility) and reopen | The orb and transitions stop or reduce; nothing breaks |

## 2. Voice

| # | Steps | Expected |
|---|---|---|
| 2.1 | Tap the mic, speak a short question | The orb shows the listening glow while you speak; your words appear; Nova answers |
| 2.2 | Let Nova read an answer aloud | The orb pulses with the speech. The pulse is per word **only if** the phone's TTS engine reports word ranges (`onRangeStart`). Otherwise a steady pulse is the expected result, not a bug. Write which one you saw and the TTS engine name |
| 2.3 | Stop speech mid-answer | Speech stops; the orb returns to idle |

## 3. Chat with a real AI provider

| # | Steps | Expected |
|---|---|---|
| 3.1 | Add an API key in Nova Dev's settings (its data is separate from Nova's), ask something long | The answer streams word by word |
| 3.2 | Stop a long answer | Streaming stops; the partial answer stays |
| 3.3 | Kill the app during an answer, reopen | No crash; the chat is intact |

## 4. Confirmations (PR #35, SEC-03)

| # | Steps | Expected |
|---|---|---|
| 4.1 | With "ask before sending" **on**: "send a WhatsApp message to <a contact of yours> saying test" | A confirmation card. Choose **no**: nothing is sent |
| 4.2 | Same with the switch **off** | The message is prepared without asking (only messages skip the question) |
| 4.3 | Ask Nova to put away unused tools ("شيل الأدوات اللي مش مستخدمة") | A confirmation card always, whatever the send switch says. Choose no |
| 4.4 | With "ask before controlling the screen" on, ask Nova to replay a learned shortcut (if you have one) | It asks first (RunRecipe now counts as screen control) |
| 4.5 | A module that tries to call a tool needing approval | The module is refused with "it needs the user's OK; ask Nova to do it instead" |

WhatsApp and email items need the relevant app and accounts. Mark N/A if they're not set up in Nova Dev.

## 5. Memory, reminders, files, modules

| # | Steps | Expected |
|---|---|---|
| 5.1 | "remember that my test colour is blue", then ask for it later | Remembered in Nova Dev; the real Nova doesn't know it |
| 5.2 | Set a reminder for 2 minutes from now | It fires **once**, from Nova Dev (amber icon), and not from the real Nova |
| 5.3 | Attach a file from the phone in chat | Picker opens; the file is attached and read |
| 5.4 | Ask Nova Dev to save or export a file | It lands in `Download/Nova Dev/`, not `Download/Nova/` |
| 5.5 | Open the modules screen; load or update a module | Works; modules are stored inside Nova Dev |

## 6. Isolation from the real Nova (PR #37): the most important section

| # | Steps | Expected |
|---|---|---|
| 6.1 | With Nova Dev installed, open the **real** Nova and chat | Works as before |
| 6.2 | Wait through one prayer time with Nova Dev installed | Only one adhan or notification, from the real Nova |
| 6.3 | Look at the status bar key icon (VPN) | Still the real Nova's VPN; Nova Dev never asks to start a VPN |
| 6.4 | Use Edge browser control as usual | Still reaches the real Nova (port 47613) |
| 6.5 | Nova Dev: Settings, update, "check for update" | Message: "Nova Dev مابيحدّثش نفسه: نزّل نسخة dev جديدة بإيدك." No download |
| 6.6 | Nova Dev: try to start the Telegram shield | Refused with "Nova Dev: Telegram is off (build with -PnovaDevOptIns=telegram)" |
| 6.7 | Ask Nova Dev to auto-reply to a message | Refused with "Not sent: automatic replies are off in Nova Dev …" |
| 6.8 | Long-press the Nova Dev icon, "talk" shortcut | Opens Nova Dev, not Nova |
| 6.9 | After all tests: `adb shell dpm list-owners` | Still `com.myassistant.app` |

## 7. Expected limitations (record them, they're not bugs)

- Google sign-in and Gmail in Nova Dev: expected to fail (different package and signing key).
- Device-owner features, strict and prayer lock screens, the DNS VPN, auto-reply and the Telegram shield are off or
  unreachable in Nova Dev. They are tested on the real Nova after the release (plan step 7.4), or earlier on an
  emulator.

## 8. Performance notes (no pass or fail)

- After a few hours: Settings, Battery, Nova Dev's share.
- `adb shell dumpsys meminfo com.myassistant.app.dev | findstr TOTAL` while chatting.
- Anything that felt slow.

## 9. After the tests

Leave Nova Dev installed for re-tests (phase 5), or remove it with `adb uninstall com.myassistant.app.dev`. That
removes Nova Dev and its test data only.
