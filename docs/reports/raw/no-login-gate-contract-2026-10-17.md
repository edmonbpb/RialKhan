# Contract: remove the sign-in gate (2026-10-17)

Every agent dispatched for this change reads THIS file first. It is the requirement. Do not ask for
it to be restated and do not restate it in your own words in a report; cite this path.

## The decision the owner made, in his words

- "لاگین به گوگل رو حذف کن، نیازی به لاگین نباشه" -- remove the Google sign-in requirement.
- Drive backup and the other sections stay.
- Asked how backup should get permission once the gate is gone, he chose: **keep a sign-in entry in
  Settings**.
- Asked what happens to the current sign-in screen, he chose: **delete it entirely**.

## What "done" looks like

1. Launching the app shows the normal shell (bottom tabs: manual, scan, assistant, history,
   settings). No gate, no door, no first-run choice. Nothing is hidden until a choice is made.
2. Every section works with no account: manual conversion, scan, history, assistant, settings.
3. Backup to Google Drive still works, and only ever after a real Google sign-in. With no session the
   backup control must say what is missing and where to fix it, not silently do nothing.
4. There is a sign-in control in Settings. Signing out stays possible there too.
5. No code path renders a whole-screen gate.

## Ground truth measured before writing this (do not re-derive)

- Gate state lives in `app/src/main/java/com/rialkhan/app/util/AccessStateManager.kt`:
  `AccessState(isLoggedIn, isGuestMode, accountEmail)`, `isLocked = !isLoggedIn && !isGuestMode`,
  persisted in shared prefs named `rialkhan_auth_prefs`.
- `MainActivity.kt` renders `LoginScreen` alone while the state is locked (around line 112-120).
- `ui/screens/LoginScreen.kt` is that screen, including the guest note helpers
  (`guestScopeNoteFa`) used elsewhere as copy.
- Settings ALREADY has the backup tab: "حساب گوگل و Drive", `ارسال به Drive`, `بازیابی از Drive`,
  auto-backup switch, and `viewModel.pushBackupToDrive(activity)` around line 697/776.
- Backup already obtains permission on its own path; the comment at line 692 says a backup that was
  waiting on permission resumes when the control is pressed again.
- The four instrumented classes `AccessGateTest`, `CopyBadgeExpiryTest`, `HistoryPersistenceTest`,
  `MoneyConversionTest` currently expect the gate and tap a door to get past it.
- A unit test `app/src/test/java/com/rialkhan/app/ui/screens/DriveAccountCardTest.kt` touches this area.
- Device-measured 2026-10-17: `DriveSendResultTest` reddens when it runs right after another class,
  with "the send node reported 0 enabled of 1" -- i.e. the send control is disabled when there is no
  session. That is the same fact as decision 3 above, seen from the test side.

## API decisions, so both lanes compile against the same shape

Pick these and do not invent others; if one does not fit, stop and report instead of improvising.

- Keep `AccessState` and `AccessStateManager` as the persisted session store for Drive. Do NOT
  introduce a second session concept.
- `isLocked` must stop being a UI gate. The simplest honest change is for it to stop existing as a
  gate condition; if a boolean is still needed anywhere, name what it means rather than keeping a
  name that now lies. Existing call sites that branch on the gate go away with it.
- `isGuestMode` no longer has a door that sets it. Whatever remains of it must not decide what the
  user can reach; if it becomes dead, remove it rather than leave it as scenery.
- Signing in and out happens through the existing Google identity path
  (`auth/GoogleIdentityLauncher.kt` and whatever Settings already calls), never through typed text.

## Pin-down: the target shape the controller decided (2026-10-17, after two dead dispatches)

Part of M1 is already on disk in `MainActivity.kt` (the gate block is gone), and it is NOT shippable as
it stands: the top-bar logout still calls `logoutUser()`, which sets `AppScreen.LOGIN`, and the LOGIN
branch now renders `Unit` — one tap on «خروج» blanks the body. Finish the whole shape; do not leave a
half-applied gate.

- `AccessState` keeps only what a Drive backup needs: `isLoggedIn`, `accountEmail`.
  `isGuestMode`, `isLocked`, `asGuest()`, `asLocked()` and the `enterAsGuest`/`lockOut` manager methods
  are deleted — no door sets a guest any more, so the flags would be scenery.
  `signInWith(email)` stays; add one `clearSession()` that writes the two remaining keys.
- `AppScreen.LOGIN` is deleted. The six real destinations are all there ever were.
- `MainActivity` loses the top-bar logout icon, `RialKhanLogoutDialog` and `logoutRequested`: signing
  out is a Settings action now. An empty body branch must not survive.
- `MainViewModel`: `continueAsGuest()` and `landOnFirstScreenAfterUnlock()` go away. `logoutUser()`
  becomes `signOutOfGoogle()` — clears the session and runs the real Google/Firebase sign-out, and
  navigates nothing. `onGoogleSignedIn(email)` records the address only.
- `SettingsScreen` backup card gains the sign-in control, ported from `LoginScreen`: the same
  `googleIdentityLauncher.requestIdentity(host)` call inside a coroutine, the same busy ring, the same
  `messageFa` outcome notice, plus a sign-out button when a session is already held.
  `driveAccountLabelFa` / `driveBackupEnabled` keep saying what is missing — that is decision 3.
- `guestScopeNoteFa` still has two unit-test readers (`HonestLoginCopyTest`,
  `MicRouteDisclosureHonestyTest`) and its sentence is the one the microphone surfaces share. Do not
  delete the copy: move the function into `util/SpeechHelper.kt` beside `recogniserRouteFa`, the table
  it already reads, and change only the lead clause so it no longer claims a guest mode exists.
- NO NEW PERSIAN PROSE. Reuse the exact bytes already on disk: «ورود با حساب گوگل» and
  «خروج از حساب» are in `LoginScreen.kt` / `MainActivity.kt` — copy them before deleting their homes.
  Hand-typed escapes corrupt RTL text on this host. Run `python tools/rtl_integrity.py` after writing.

## Lane split (disjoint file sets, one commit per numbered item)

**Lane MAIN** -- only under `app/src/main/**`.
- M1: stop gating the UI. `MainActivity` shows the shell unconditionally.
- M2: Settings -- make the Google/Drive card offer sign-in when there is no session, and say so where
  backup needs it. Keep sign-out.
- M3: delete `LoginScreen.kt` and its remaining call sites; keep any copy helper other screens still
  use, moved to wherever it belongs.

**Lane TEST** -- only under `app/src/test/**` and `app/src/androidTest/**`.
- T1: the four instrumented classes that tap a door must boot straight into the tabs instead.
- T2: `AccessGateTest` -- its premise is gone; repoint or retire it, and say which in your report.
- T3: unit tests that reference the removed screen or the gate condition.

## Report from lane MAIN-A

- (2026-10-17, start) Read the contract and all five named source windows. Working to the
  "Pin-down" shape exactly. Lane files touched: `util/AccessStateManager.kt`,
  `ui/navigation/AppScreen.kt`, `ui/viewmodel/MainViewModel.kt`, `MainActivity.kt`. Nothing under
  `ui/screens/` — `SettingsScreen.kt`, `SpeechHelper.kt`, `LoginScreen.kt` are lane MAIN-B.
  Item order: (1) trim the state + manager, (2) drop the LOGIN destination and the gate methods in
  the view model, (3) finish `MainActivity`.


- Do NOT run Gradle. Do NOT build. Do NOT touch a device or `adb`. The controller does all of that.
- Do NOT touch the other lane's files. If you need a change there, say so in your report.
- One item at a time, and write your findings to disk as you go rather than saving them for the end.
- Your report is intent, not evidence. The controller verifies on disk.

## Report from lane MAIN-B

Started 2026-10-17. Lane = `SettingsScreen.kt`, `util/SpeechHelper.kt`, delete `LoginScreen.kt`.
Contract and all four READ-FIRST files read in full before editing; the API names are copied from
"Pin-down: the target shape the controller decided" (`onGoogleSignedIn`, `signOutOfGoogle`,
`googleIdentityLauncher`, `driveAccountName`). No Gradle, no build, no device.

- 2026-10-17 item 1 in progress: the sign-in control goes into the «حساب گوگل و Drive» card, between
  the existing `driveAccountLabelFa` banner and the two Drive rows, ported from `LoginScreen.kt`
  lines 106-207 verbatim in behaviour (same `requestIdentity(host)` inside `scope.launch`, same ring
  brought down on every way out, same `messageFa` notice with the «بستن پیام» dismiss, same
  not-configured answer before any await). The Activity host is the card's own `activity`, already
  read during composition at line 693. Sign-out uses «خروج از حساب», copied from `MainActivity.kt:269`
  before that file loses it.
- 2026-10-17 item 1 DONE. `SettingsScreen.kt`: new `GoogleSignInControl` private composable plus
  `GoogleIdentityOutcome.toneFa()` (the notice-tone table that was private to `LoginScreen.kt` and would
  have died with it), called from the «حساب گوگل و Drive» card between the `driveAccountLabelFa` banner
  and `BackupButton("ارسال به Drive")`. Imports added: `AccountCircle`, `Button`, `ButtonDefaults`,
  `rememberCoroutineScope`, `GoogleIdentityOutcome`, `messageFa`, `kotlinx.coroutines.launch`.
  `DriveNoSessionFa`'s doc comment now names the in-card button instead of "the door", because the door
  is deleted.
  Checks run, not assumed: a python diff of non-ASCII string literals against `git show HEAD:` of the
  same file plus `LoginScreen.kt` and `MainActivity.kt` reported **0 literals not byte-identical to a
  disk original**, and confirmed «ورود با حساب گوگل» and «خروج از حساب» appear in `SettingsScreen.kt`
  byte-exact. `tools/rtl_integrity.py` run over the touched files (output at the end of this report).
  Compile depends on MAIN-A: `viewModel.signOutOfGoogle()` is NOT on disk yet — `MainViewModel.kt:409`
  still says `logoutUser()`. `googleIdentityLauncher` (line 112), `driveAccountName` (376) and
  `onGoogleSignedIn(accountEmail)` (428) already exist, so only the sign-out rename is load-bearing here.
- 2026-10-17 item 2 DONE. `util/SpeechHelper.kt`: `guestScopeNoteFa` now sits directly under
  `recogniserRouteFa` with its two constants (`GUEST_SCOPE_LEAD_FA`, `GUEST_DRIVE_NEEDS_SESSION_FA`) and
  the B-39/B-59 notes, folded in from the `GuestScopeNote` composable's own doc so the qa-48 log evidence
  and the "blanket promise measured false" history survive the file. Lead clause rewritten once — the old
  one opened by naming guest mode; the new one says no part of the app is closed without a Google
  account. Tail clause untouched byte-for-byte, as instructed, `درِ گوگل` in it included (documented as
  stale rather than edited, because tests quote those bytes). Three comments in this file that named the
  door as a present thing were fixed: the `RecogniserRoute.OfflineModelPresent` note (it cited
  `LoginScreen.kt` by path), `RecogniserRouteOfflineFa`, `micRouteNoticeFa`.
  Checks run: python confirmed the tail literal is byte-identical to the LoginScreen original, the old
  lead literal is gone, and every word of the new lead already appears in `app/src/**/*.kt` — so the
  claim written into `GUEST_SCOPE_LEAD_FA`'s comment is measured, not asserted.
  NEEDS LANE TEST: both readers import `com.rialkhan.app.ui.screens.guestScopeNoteFa`
  (`HonestLoginCopyTest.kt:4`, `MicRouteDisclosureHonestyTest.kt:3`) — the function is now in
  `com.rialkhan.app.util`. Two test assertions are also now false by design and are the TEST lane's to
  repoint, not mine: `HonestLoginCopyTest.theDoorStillSaysGuestModeClosesNothingAndNamesTheOneLimit`
  (its `GUEST_OPENS_EVERYTHING` codepoints spell the old «حالت مهمان …» lead) and
  `MicRouteDisclosureHonestyTest`'s `DOOR = "ui/screens/LoginScreen.kt"` source read, which throws once
  the file is deleted.
- 2026-10-17 item 3 DONE. `LoginScreen.kt` deleted (plain `rm`, no `git rm` — staging stays the
  controller's). Nothing was left in it that anything else needed: its two keep-worthy pieces were the
  guest sentence (moved, item 2) and the outcome-tone table + the sign-in call pattern (ported, item 1).
  Its screen-only pieces — the word mark, the «یا» divider, the guest door card, `LoginContentMaxWidth` —
  went with it, along with the gate-era documentation, which described code that no longer exists.
  Residual grep over `app/src/main` for `LoginScreen`, `isGuestMode`, `isLocked`, `enterAsGuest`,
  `AppScreen.LOGIN` — all remaining hits are in MAIN-A's files, reported not fixed:
  `MainViewModel.kt` 116, 397 (comments), 411, 420, 434, 444, 1122, 1726 (real code: `AppScreen.LOGIN`,
  `accessManager.enterAsGuest()`, `state.isGuestMode || state.isLocked`, `guestMode =`);
  `AppScreen.kt` 17-18 and `AccessStateManager.kt` 19 (comments only). One hit is mine and deliberate:
  `SettingsScreen.kt:879` names the deleted file as provenance, in past tense.
  WARNING for the controller, from the same grep: `AppScreen.kt` already reads as if LOGIN is gone (its
  comment says "There used to be a seventh entry") while `MainViewModel.kt:411/434/444` still use
  `AppScreen.LOGIN`, and `MainViewModel.kt` still has `logoutUser()`/`continueAsGuest()`. `app/src/main`
  does not compile at this moment on MAIN-A's side, and my card needs `signOutOfGoogle()` to exist. Build
  only after both lanes are on disk.
  `python tools/rtl_integrity.py` over `SettingsScreen.kt`, `SpeechHelper.kt` and this contract:
  `--- 0 finding(s) in 3 file(s)`, exit 0. No Gradle, no build, no device command was run by this lane.

- (item 1, done) `util/AccessStateManager.kt` trimmed to the Drive session only: `AccessState`
  keeps `isLoggedIn` + `accountEmail` and loses `isGuestMode`, `isLocked`, `asGuest()`, `asLocked()`
  and the `KEY_IS_GUEST_MODE` constant; `AccessStateManager` loses `isLocked` and `enterAsGuest()`,
  `lockOut()` becomes `clearSession()` writing the two remaining keys in one commit. Comments that
  described a gate were rewritten in place; `rialkhan_auth_prefs` keeps its name so an existing
  sign-in survives. An `is_guest_mode` value left on disk by an old install is now simply never read.
- (item 2, done) `ui/navigation/AppScreen.kt`: the `LOGIN` entry and its now-unused
  `automirrored.rounded.Login` import are gone; a comment records what the seventh entry was and
  points at this contract. Verified byte-for-byte against HEAD that the six surviving Persian
  labels were not disturbed (`git diff` on that file shows only the LOGIN line and its KDoc).
- LANE MAIN-B, read this before you delete `LoginScreen.kt`: the two labels the Settings card needs
  are reproduced below exactly as they sit in the code today. «ورود با حساب گوگل» stays readable in
  `LoginScreen.kt` until you remove that file, but «خروج از حساب» lives ONLY on
  `MainActivity.kt`'s logout icon, and item 3 deletes that icon today - so take the sign-out label
  from this block, not from memory:

  ```kotlin
  signInLabel = "ورود با حساب گوگل"
  signOutLabel = "خروج از حساب"
  ```

## Controller measurement (2026-10-17): why the Drive send row reddens in sequence

The phone read, taken after both lanes were dispatched, `adb -s R58X30GS9QJ shell run-as
com.rialkhan.app.rkdev cat .../shared_prefs/rialkhan_auth_prefs.xml`:

    <boolean name="is_guest_mode" value="true" />
    <string name="account_email"></string>
    <boolean name="is_logged_in" value="false" />

`driveAccountNameFor` (MainViewModel, the function the contract pins as losing its gate clauses) returns
null when `isGuestMode` holds, even though it is a display-only question about which address a backup
belongs to. `driveBackupEnabled(driveAccount)` therefore disables `ارسال به Drive`, and
`DriveSendResultTest` asserts the node `isEnabled` -- so any class that writes guest mode earlier in the
same instrumentation run makes this class fail with "0 enabled of 1". Run alone, with the stored state
still naming an identity, it passes. The premise line in that class says it out loud: "No
resetSignedInState(): the premise of this measurement is a signed-in handset."

So this is not a flake and not a production defect. It is a test that assumes a device state it neither
sets nor checks. Lane TEST must make the class read the stored state and assert the branch that state
implies -- enabled when a session is held, disabled *and* explained when it is not -- so it stops
depending on which class ran before it.

- (item 3, done) `MainActivity.kt`: `logoutRequested`, the top-bar logout `IconButton` and
  `RialKhanLogoutDialog` are gone, `RialKhanTopBar()` now takes no parameter, and the
  `AppScreen.LOGIN -> Unit` branch is deleted - the `when` covers exactly the six destinations, so no
  route can leave the body empty. The bar's `actionIconContentColor` / `navigationIconContentColor`
  went with the controls they styled. Imports dropped as now-unused: `Icons`,
  `automirrored.rounded.Logout`, `AlertDialog`, `IconButton`, `TextButton`, `sizeIn`, `remember`,
  `mutableStateOf`, `setValue`. The dialog function was cut with a line-range script rather than a
  hand edit because its body carries four Persian literals; retyping them is forbidden and the script
  moved the bytes instead of reproducing them. `RialKhanBottomBar` and the tab wiring are untouched.
- (item 4, done) `ui/viewmodel/MainViewModel.kt`: the section header reads "google session", not
  "access gate". `logoutUser()` is `signOutOfGoogle()` - `accessManager.clearSession()` then the real
  `googleIdentityLauncher.signOut()`, and it navigates nothing. `continueAsGuest()` and
  `landOnFirstScreenAfterUnlock()` are deleted, `onGoogleSignedIn(email)` only records the address, and
  `setScreen` no longer refuses a seventh destination. `driveAccountNameFor` now asks
  `!state.isLoggedIn` instead of the guest/lock pair, so `driveAccountName` is the address when a
  session is on record and null otherwise. `AutoBackupGate` lost its `guestMode` field and
  `AutoBackupBlock.GuestMode` is deleted: with no guest door the case cannot be told apart from
  "no session", which `NoSignedInSession` already answers, so keeping it would be scenery. The
  tick at `runOneAutoBackupTick` no longer feeds it.
- LANE MAIN-B, what your card reads now: there is no guest flag and no lock anywhere. Use
  `viewModel.driveAccountName` for both the label and the enable decision - it is null exactly when
  `AccessState.isLoggedIn` is false, which is exactly when a Drive push has no owner, and it stays null
  through the window where Firebase still answers `currentUser` after `signOutOfGoogle()`. So
  `driveAccountLabelFa(null)` / `driveBackupEnabled(null)` keep saying what is missing (decision 3) and
  your sign-in row should be offered while `driveAccountName` is null, with the sign-out row only while
  it is not. Nothing left to name a guest: any copy in your card that contrasts two kinds of user has
  one kind too many, and `guestScopeNoteFa` (now yours, in `util/SpeechHelper.kt`) is the sentence the
  microphone surfaces share, not a mode.
- FOLLOW-UP for lane TEST, these are your files and my change reddens them before any build of mine
  is needed: `AccessStateManagerTest` (guest/lock/asGuest/lockOut/KEY_IS_GUEST_MODE - about 57 hits,
  the whole gate premise), `AutoBackupChangedOnlyGuardTest:250,290,291` (`guestMode =` and
  `AutoBackupBlock.GuestMode` no longer exist), `DriveSendBusyStateTest` and
  `VoiceNoKeyTurnNotHistoryTest` (both name `isGuestMode` / `logoutUser` in source-text assertions),
  `HonestLoginCopyTest` + `MicRouteDisclosureHonestyTest` (`LoginScreen` home of the copy helper),
  `AccessGateTest` (retire), and the four instrumented classes that tap a door. `RialKhanTopBar` now
  takes no argument, so any caller in androidTest that passes `onLogoutRequested` will not compile;
  `RialKhanLogoutDialog` is private and gone.
- CHECK RUN: `python tools/rtl_integrity.py` -> "--- 0 finding(s) in 754 file(s)", exit 0. No Gradle,
  no build, no device - the compile is the controller's.

## Report from lane TEST-B

Started 2026-10-17. Lane = the five instrumented classes named in the dispatch, all under
`app/src/androidTest/java/com/rialkhan/app/`. Contract + `MainActivity.kt` + `SettingsScreen.kt`
(755-1029) + `AppScreen.kt` + `AccessStateManager.kt` read before editing.

- 2026-10-17 (inventory, before any edit) The grep the dispatch asked for
  (`LoginScreen|isGuestMode|isLocked|enterAsGuest|continueAsGuest|logoutUser|AppScreen.LOGIN|حالت مهمان|ورود به عنوان مهمان`)
  over `app/src/androidTest` returns hits in exactly the five named files and in nothing else:
  `AccessGateTest.kt` (57, 60, 61, 63, 66, 127, 152), `MoneyConversionTest.kt` (72, 73),
  `HistoryPersistenceTest.kt` (60, 61), `CopyBadgeExpiryTest.kt` (82),
  `DriveSendResultTest.kt` (118). No hit belongs to a class I do not recognise.
  Two files under androidTest reference the removed era in prose but NOT through that grep, and they are
  not mine, so they are reported and not touched:
  (a) `AppStateReset.kt:7` — "Put the app back behind its own gate." The function is still correct
  (it clears `rialkhan_auth_prefs` and Firebase), only its first sentence now lies. Two-line doc fix,
  owner: the controller's small-work lane.
  (b) `LocalOcrAgainstTheOwnerReceipts.kt:70` cites `AccessGateTest.kt:111` and `:460` cites
  `DriveSendResultTest.kt:319` — both into files I am about to rewrite, so those two pins can rot with
  my change. Re-pin list, with the doc rows, is at the end of this report.
- 2026-10-17 (decision, T2) `AccessGateTest` is REPOINTED, not retired, and it keeps its file and class
  name so `docs/ISSUES.md` / `docs/STEPS.md` / `LocalOcrAgainstTheOwnerReceipts.kt` keep finding it.
  New subject = what "done" says in this contract, §"What done looks like" 1, 2, 4 and 5: the shell
  opens with no account, every bottom-bar destination draws its own body, and the only thing a missing
  session blocks is the two Drive rows, which must be visibly blocked (disabled control) next to a
  banner that names the sign-in button in the same card. How it turns red if a gate ever comes back —
  measured, not assumed: (1) the guest-door, two-doors-header and one-tap-promise strings have **0 hits
  anywhere under `app/src/main`** today (counted with a python scan of every `.kt` there), so the three
  `assertDoesNotExist` needles in this class are a real absence guard rather than a copy of live UI;
  (2) the per-tab body landmarks fail on their own wait if a lock owns the screen, because while a
  whole-screen gate is drawn there is no Scaffold and no tab node to click — that is the mechanism
  `MainActivity.kt:99-113` shows today; (3) `خروج از حساب` exists in production at exactly one place
  (`SettingsScreen.kt:970`, rendered only while a session is held), so asserting it absent with no
  session also fails if the top-bar logout icon the gate era carried is ever restored.
- MISTAKE TO REPORT, first: I ran `python tools/androidtest_compile_check.py --help` expecting a usage
  line. That script is not a usage-reporting tool — its `run()` invokes
  `gradlew.bat :app:compileDebugAndroidTestKotlin` (`tools/androidtest_compile_check.py:27-33`). It was
  killed by my 60 s `timeout` and printed `gradle exit 143`, so it did **not** complete, and I have
  compiled nothing. `Get-CimInstance Win32_Process -Filter "Name='java.exe'"` now lists ONE process,
  PID 3788, created 10/17/2026 12:09:55 — most likely a Gradle daemon my killed call started. It is the
  controller's to reuse or stop; I did not touch it. No Gradle command will be run again by this lane.

## Report from lane TEST-A

Dispatched 2026-10-17 for T3. Lane = `app/src/test/java/com/rialkhan/app/`:
`util/AccessStateManagerTest.kt`, `ui/screens/DriveAccountCardTest.kt`,
`ui/viewmodel/DriveSendBusyStateTest.kt`, `auth/HonestLoginCopyTest.kt`,
`util/MicRouteDisclosureHonestyTest.kt`. No Gradle, no build, no test run, no device.

- 2026-10-17 (plan, written before any edit) Read the contract in full and all four named source
  windows, then my five test files in full. Three work items, in this order:
  (1) `AccessStateManagerTest` — rewrite against the two-key session (`clearSession`, no
  guest/lock/asGuest/lockOut/`KEY_IS_GUEST_MODE`);
  (2) `DriveSendBusyStateTest.aLockedOrGuestGateNamesNoDriveAccountWhileTheSessionStillHoldsOne` and
  the two `HonestLoginCopyTest` / `MicRouteDisclosureHonestyTest` copy pins — repoint the gate
  assertion at what `driveAccountNameFor` now does, and repoint the copy quotes at the bytes now on
  disk in `util/SpeechHelper.kt`;
  (3) `MicRouteDisclosureHonestyTest`'s `DOOR = "ui/screens/LoginScreen.kt"` source reads — the file
  is deleted, so both `bodyOf(DOOR, ...)` calls throw; repoint at the new home of the sentence and
  keep the guard meaningful.
- 2026-10-17 (item 0, measurement, no file written) The copy move was measured, not trusted, against
  `git show HEAD:` of the deleted `ui/screens/LoginScreen.kt` (saved to the temp dir, then diffed in
  python; no bulk search, no Gradle). Result, with the same clause-slicing the new tests use:
  `GUEST_DRIVE_NEEDS_SESSION_FA` is byte-identical old vs new (150 chars both sides), and
  `GUEST_SCOPE_LEAD_FA` is not (33 chars -> 45). The old lead's bytes are «حالت مهمان …»+". ", which is
  why `HonestLoginCopyTest.GUEST_OPENS_EVERYTHING` (its codepoints, minus the trailing period+space) is
  a substring of the OLD lead and is now repointed to an ABSENCE pin — if the guest sentence comes
  back, that case reddens. Both clause markers are unique in `util/SpeechHelper.kt`
  (`const val GUEST_SCOPE_LEAD_FA` count 1, `const val GUEST_DRIVE_NEEDS_SESSION_FA` count 1), so a
  test can slice them off disk without matching a comment.
- 2026-10-17 (measured, report-only) `guestScopeNoteFa` has NO production caller left: the only hits in
  `app/src` outside `util/SpeechHelper.kt` itself are the two unit tests
  (`HonestLoginCopyTest` 173/185/197/198/210, `MicRouteDisclosureHonestyTest` 257). The composable that
  called it, `private fun GuestScopeNote()`, existed only in HEAD's `LoginScreen.kt` (confirmed with
  `'private fun GuestScopeNote' in old` -> True), so
  `MicRouteDisclosureHonestyTest.theGuestDoorAsksTheDeviceForTheRouteInsteadOfHardCodingOne` has no
  caller left to inspect. The live surface is `VoiceCustomizationSheet.kt:108` (`LocalContext.current`)
  + `:152` (`micRouteNoticeFa(context)`); that is what the repinned case will read.
- 2026-10-17 (verified, not assumed) The breakage list in my dispatch holds, with two corrections to
  report rather than act on. Confirmed on disk: `AccessStateManager.kt` has only `isLoggedIn` +
  `accountEmail`, `asSignedIn`, `KEY_IS_LOGGED_IN`/`KEY_ACCOUNT_EMAIL` and `clearSession()` (lines
  24-38, 100); `guestScopeNoteFa` is `internal` in `com.rialkhan.app.util` at `SpeechHelper.kt:409`,
  with `GUEST_SCOPE_LEAD_FA` private at 418 and `GUEST_DRIVE_NEEDS_SESSION_FA` private at 428;
  `driveAccountNameFor` at `MainViewModel.kt:1707` now branches on `!state.isLoggedIn` alone;
  `signOutOfGoogle` at 410 and `onGoogleSignedIn` at 420. `ui/screens/LoginScreen.kt` is gone.
  CORRECTION 1: the two private constants means the copy is NOT reachable by name from my tests —
  `internal fun guestScopeNoteFa` is, so the expected lead/tail bytes must be read off
  `util/SpeechHelper.kt` as text, exactly as `DriveSendBusyStateTest.bodyOf` already does for
  `MainViewModel.kt`. That is also the stronger pin: quoting a constant by name would still pass if
  someone rewrote the constant's value, reading the bytes off disk pins the sentence as shipped.
  CORRECTION 2: `driveAccountLabelFa` / `driveBackupEnabled` are still in
  `com.rialkhan.app.ui.screens` (`SettingsScreen.kt:1003,1010`), so `DriveAccountCardTest` needs no
  import change — see its own item below.

- 2026-10-17 item 1 DONE. `app/src/test/java/com/rialkhan/app/util/AccessStateManagerTest.kt` rewritten
  against the two-key session. Repointed (premise moved, assertion kept): the guest-door case became
  `signInStoresTheTrimmedAddressAndTheFlagInOneCommit`, which now also counts the `store.write` calls —
  one commit, the rule `clearSession`'s own doc claims; `lockOutClearsTheStoredAccountAndBothFlags`
  became `clearSessionEmptiesBothKeysInOneCommit`; `lockOutIsRepeatableAndADoorStillOpensAfterwards`
  became `clearSessionWithoutAnySignInIsRepeatableAndChangesNothing`; `lockOutLeavesTheDefaultState` is
  folded into that as an `assertEquals(AccessState(), ...)`; the sign-in relaunch case survived and a
  `aClearedSessionSurvivesARelaunch` was added; `anEmailIsNeverPersistedWithoutASession` kept, with only
  its `isGuestMode` argument dropped; `persistedKeyNamesFollowSpecSection32` became
  `persistedKeyNamesFollowTheSessionShape` and now asserts the written key SET is exactly
  `is_logged_in` + `account_email` after both a sign-in and a sign-out — that is the anti-gate pin (a
  fourth key, a lock or a guest flag, reddens it) and it is a data assertion, not a source read.
  RETIRED, each because it pinned a rule the product change removed and a softened version would have
  stayed green while the app broke: `freshInstallStartsLocked`,
  `googleDoorUnlocksAsAccountAndDropsGuestMode`, the three remaining `lockOut*` cases,
  `guestChoiceSurvivesARelaunch`, `lockedIsExactlyNeitherFlagSet`, `neitherDoorSetsBothFlags`.
  NEW, because the contract claims it and nothing tested it:
  `aGuestKeyLeftByAnOldInstallIsNeitherReadNorRewritten` seeds `is_guest_mode = true` in the store (the
  exact preferences file the controller read off the phone) and asserts it reaches no state and is not
  clobbered on write; `anAddressOnRecordDoesNotMakeTheSessionSignedIn` pins that the flag, not the
  stored address, is what a caller must ask. No Persian in this file.
- 2026-10-17 item 2 DONE, two files.
  `ui/viewmodel/DriveSendBusyStateTest.kt`: `aLockedOrGuestGateNamesNoDriveAccountWhileTheSessionStill
  HoldsOne` was built on `asLocked()` / `asGuest()` and is repointed onto what protects the Drive rows
  now, which is `AccessState.isLoggedIn` alone. Arms: no record (with and without a leftover address on
  record) beside a live session -> null; signed-in with a live address -> that address; signed-in with a
  null address -> null; signed-in with a blank address -> null. The last three keep the first two from
  passing on an emptied rule. Renamed
  `aSessionWithNoRecordNamesNoDriveAccountWhileTheLiveOneStillHoldsOne`; case count in this class is
  unchanged.
  `auth/HonestLoginCopyTest.kt`: the import is repointed to `com.rialkhan.app.util.guestScopeNoteFa`
  (plus `recogniserRouteFa`). `theDoorStillSaysGuestModeClosesNothingAndNamesTheOneLimit` RENAMED to
  `theSentenceStillSaysNothingIsClosedAndNamesTheOneLimit` and repointed: it asserted the OLD lead bytes
  were present, and the old lead is exactly what this change removed. It now (a) slices both clauses off
  `util/SpeechHelper.kt` with a new `clauseOf(marker)` helper, asserting each marker appears exactly
  once and each clause is non-blank, (b) asserts the whole sentence equals lead +
  `recogniserRouteFa(route)` + tail, which is the same agreement
  `MicRouteDisclosureHonestyTest` reads from the other side, (c) keeps `GUEST_OPENS_EVERYTHING`'s
  codepoints — renamed `GUEST_MODE_CLAIM`, the same 31 characters, untouched — as an ABSENCE pin over
  all four route states, adds `GUEST_WORD` ("mehman", five codepoints taken from inside that same
  constant) as an absence pin on the lead itself, and (d) keeps the `LOCAL_BACKUP_BUTTON` presence pin.
  Nothing was typed in Persian here: the two clause strings are read off disk at run time, and every
  Persian constant in the file is codepoints that were already on disk.
  KNOWN LIMIT of this case, said out loud rather than hidden: check (b) compares the sentence against
  the same file it comes from, so a dishonest reword of BOTH clauses in one edit would stay green in
  (b); what is independent of that file is (c), (d) and the existing `NO_DATA_TO_GOOGLE_CLAIM` /
  route-tag pins, and those carry the honesty claim.
- 2026-10-17 item 3 DONE. `util/MicRouteDisclosureHonestyTest.kt`: the `guestScopeNoteFa` import is
  deleted outright (the test and the function are both in `com.rialkhan.app.util` now, so no import is
  needed). `const val DOOR = "ui/screens/LoginScreen.kt"` is deleted together with its only reader:
  `theGuestDoorAsksTheDeviceForTheRouteInsteadOfHardCodingOne` sliced `private fun GuestScopeNote()` out
  of that file, and that composable existed ONLY in HEAD's `LoginScreen.kt` (measured above), so the
  caller it inspected is gone. REPPOINTED, not retired — new name
  `theSharedPromiseTakesARouteAndTheSheetAsksTheDevice`, reading `util/SpeechHelper.kt` and the sheet:
  the promise builder still takes a `RecogniserRoute` (a `Boolean`/`String` parameter coming back
  reddens it), the dead `guestScopeNoteFa(true)` / `(false)` overloads stay dead, and the one surface
  that renders a route sentence still takes it from `micRouteNoticeFa(context)` with
  `LocalContext.current` and names no `RecogniserRoute.` in its own body.
  `theDoorAndTheMicSheetRenderTheSameRouteSentence` became
  `theSharedSentenceAndTheMicSheetRenderTheSameRoute` (same body, the `door` local renamed `note`, the
  message no longer claims a sign-in door exists). Five stale present-tense "door"/"guest" comments and
  failure messages in this file were fixed; case count unchanged.
  `ui/screens/DriveAccountCardTest.kt`: NO assertion changed — the two functions it calls
  (`driveAccountLabelFa` / `driveBackupEnabled`) are still in `com.rialkhan.app.ui.screens`, now
  `SettingsScreen.kt:1003,1010`, so this file never referenced the gate. Two fixes only: the failure
  message that said "the door that does buy a session" now names the in-card control, and the one typed
  RTL literal in that assertion is rebuilt from codepoints measured off `SettingsScreen.kt`'s own
  `DriveNoSessionFa` literal (17 characters), so the hand-carried copy is gone.
- 2026-10-17 CHECKS RUN, and what they do not prove:
  `python tools/rtl_integrity.py` over my five test files plus this contract ->
  "--- 0 finding(s) in 6 file(s)", exit 0. The clause diff against `git show HEAD:` of the deleted
  screen (the item-0 bullet above) was run in python with the same slicing the new test uses. NOT run:
  Gradle, any build, any test execution — the controller owns those. So every "this case reddens if..."
  sentence above is design intent, not a measurement, and nothing in this report is evidence that the
  suite is green or even compiles.
- 2026-10-17 LEFTOVER REFERENCES to the removed names, reported not edited. Under `app/src/test`:
  `auth/AutoBackupChangedOnlyGuardTest.kt:250,290,291` is a REAL compile break outside my file set
  (`guestMode =` on the gate value, `AutoBackupBlock.GuestMode`), and
  `ui/viewmodel/VoiceNoKeyTurnNotHistoryTest.kt:169,178` is NOT a break — it mentions `isGuestMode` only
  inside a `countOf(body, "isGuestMode") == 0` source-text pin, so it compiles and now passes for a
  reason that no longer exists, and its break instruction (line 169) names a field that cannot be added
  back. Both are the controller's to place. Under `app/src/androidTest` (lane TEST-B): `AccessGateTest.kt`
  lines 57, 60, 63, 66, 94, 114, 127, 152, 184 still describe the door and pin `is_guest_mode`, and
  `DriveSendResultTest.kt:118` cites `LoginScreen.kt:204`, a deleted file. Neither is Kotlin code that
  names a removed symbol, so TEST-B's compile risk is the gate-tapping scenarios, not these names.
  One live doc line goes stale from my rename: `docs/ISSUES.md` names
  `theDoorStillSaysGuestModeClosesNothingAndNamesTheOneLimit` in its B-39 row, and the case is now
  `theSentenceStillSaysNothingIsClosedAndNamesTheOneLimit`. `docs/STEPS.md` cites two `theGuestDoor*`
  cases whose names I deliberately left alone, because their assertions are route-based and still true.
- 2026-10-17 one correction to MAIN-A's report, from reading `driveAccountNameFor`
  (`MainViewModel.kt:1707-1712`): the note that begins "LANE MAIN-B, what your card reads now" says
  `driveAccountName` "is null exactly when `AccessState.isLoggedIn` is false". Measured, it is also null
  when `isLoggedIn` is true and the token source answers nothing or answers blank
  (`sessionEmail?.takeIf { it.isNotBlank() }`) — the third and fourth arms I pinned. So the Settings
  card must not read "offer sign-in while `driveAccountName` is null" as "signed in": a handset with a
  stored session whose provider is not answering shows the sign-in row and the no-session banner.
  Report only — `MainViewModel.kt` and `SettingsScreen.kt` are not mine.
- 2026-10-17 one reassurance for the controller, from the same scan MAIN-A's follow-up list asked for:
  no file under `app/src/androidTest` invokes `RialKhanTopBar` or names `RialKhanLogoutDialog` /
  `onLogoutRequested`, so the deleted top-bar logout does not break TEST-B's compile. What androidTest
  still touches is `rialkhan_auth_prefs` by name (`AppStateReset.kt:25,27`), which is unchanged and
  correct, plus `AccessGateTest`'s own `KEY_IS_GUEST_MODE` constant and door-tapping scenarios
  (T1/T2, lane TEST-B). Final state of this lane: `python tools/rtl_integrity.py` over the five test
  files and this contract -> "--- 0 finding(s) in 6 file(s)", exit 0; `git diff --stat` on my five
  files -> 396 insertions / 221 deletions. No Gradle, no build, no test run, no device command.
