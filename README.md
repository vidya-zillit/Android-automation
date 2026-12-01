# Zillit Automation

Standalone Appium UI-automation project for the Zillit Android app
(drives the installed APK from outside — the app repo stays untouched).

## Stack

- Java 17 + Gradle + JUnit 5
- Appium 2 (local install via npm) + UiAutomator2 driver
- Page Object Model under `src/test/java/com/zillit/automation/pages`

## One-time setup

```bash
npm install            # installs Appium + UiAutomator2 driver locally
```

## Running the tests (manual runbook)

**Terminal 1 — build the app** (only when the app code changed):
```bash
cd ~/StudioProjects/Zillit-Android
./gradlew assembleDevelopDebug
```

**Terminal 2 — emulator** (or start Pixel_10_Pro from Android Studio's Device Manager):
```bash
~/Library/Android/sdk/emulator/emulator -avd Pixel_10_Pro
```
Wait until Android is fully booted (home screen visible).

**Terminal 3 — Appium server** (leave it running):
```bash
cd ~/StudioProjects/Zillit-Automation
ANDROID_HOME=$HOME/Library/Android/sdk npm run appium
```

**Terminal 4 — run everything and report to the Google Sheet:**
```bash
cd ~/StudioProjects/Zillit-Automation
./run-and-report.sh            # full suite — watch the emulator, type the OTP when the sheet opens
./run-and-report.sh --no-e2e   # unattended run without the OTP/E2E test
```

Results: Google Sheet "Test Reports" tab (developers see failures in red),
HTML report at `build/reports/tests/test/index.html`, screenshots in
`build/screenshots/`.

Notes
- Entering a project triggers permission prompts (an in-app "important
  Notifications" sheet, then Android's system notification/location dialogs).
  The framework auto-dismisses all of them (`dismissPermissionPrompts()`), so
  no manual clicking is needed during a run.
- Tests are pinned to the emulator via `zillit.udid=emulator-5554` in
  `config/config.properties` — a plugged-in phone won't be touched. To test on
  a real device instead, set `zillit.udid` to its serial from `adb devices`.
- If tests can't start: check the Appium terminal is still running and shows
  no errors, and `adb devices` lists `emulator-5554` as `device`.
- The E2E test creates a real project on the dev backend each time it passes.

## Configuration

Defaults live in [config/config.properties](config/config.properties); every key can be
overridden per-run with a system property or environment variable:

```bash
# Submit a real project code in the join flow
./gradlew test -Dzillit.projectCode=ABC123

# Test an already-installed build instead of reinstalling the APK
./gradlew test -Dzillit.apkPath= -Dzillit.appPackage=com.zillit.zillitapp.dev
```

### Locked phone or app: the run asks you (QA Agents)

The Zillit app locks itself at every start: `ZillitApplication.kt:384` turns the app lock on, and Splash
shows a system BiometricPrompt ("Authentication Required" / "Authenticate to proceed") that takes a
fingerprint or the device's screen-lock PIN / password (AppLockHandler, DEVICE_CREDENTIAL). After a
cancel, Splash shows "Authentication is required to Continue." with "Try Again". The same prompt guards
opening a notification and Share. A device with no screen lock never shows it. The phone itself can also
lock (the keyguard) while it sits idle, e.g. during web steps.

**No code is ever typed** (user, 23 Nov: "the qa agent app should inform me to unlock the app or phone").
[`core/AppLock`](src/test/java/com/zillit/automation/core/AppLock.java) and
[`core/AskUser`](src/test/java/com/zillit/automation/core/AskUser.java) handle it:
1. They notice the app's prompt or "Try Again" snackbar (matched by the app's own strings; it's a system
   window with no app ids), or a locked phone (`isDeviceLocked`). A dark screen is woken once first, and
   "Try Again" is tapped so the prompt is up.
2. They ask you: `<QA_OUT_DIR>/ask/<id>.json` = `{"question": "Unlock Zillit on <device> (user1): it's
   showing its lock screen", "at": <ms>}` (or "Unlock <device> (…): the phone is locked"). This is the
   protocol of `ios-e2e/shared/fixtures.js` askUser. On a Mac they also play the Glass sound and say what's
   needed, naming the phone as you call it ("Unlock Zillit on the Nothing phone. The test is waiting.", "…on
   the Samsung"). They ring again every 2 minutes while the wait goes on. Off with `zillit.ringBell=false`.
3. They poll every second for `<QA_OUT_DIR>/answers/<id>.txt` and re-check the screen. The run continues
   as soon as the lock is gone or you answer. After 15 minutes it fails with what the screen showed.
4. Without `QA_OUT_DIR` (a terminal run) the question is printed and the run waits for the screen to change.

Where it runs: `BaseTest` (landing, `dismissPermissionPrompts`, start-up back presses, and a
`waitIfLocked()` for subclasses; `CcBaseTest` uses it before re-activating the app), `Phone`
(`enterProject`, `dismissPermissionPrompts`, `goHome`, `relaunch`; user2 / user3 too), `RoleSuiteTest.web`
(every device after web steps), and `TwoUserChatTest` (its landing loop, prompt dismissal and relaunch).
So every test class gets it through its base class.

### First-run dialogs are always declined

A fresh install or a fresh login shows Zillit's first-run dialogs. The same prompt clearing closes them with
[`core/FirstRunGuard`](src/test/java/com/zillit/automation/core/FirstRunGuard.java), and so does every generic
Yes / OK click (through `LeaveGuard.refuseIfShown`):

- "Tutorial: Do you want to see Zillit Tutorial?" (BottomNavigationActivity): tapped **No**, never Yes, which
  would start the tooltip tour.
- "Incoming calls may not ring" (CallHealthCheck): tapped **Not now**, never Fix now.

The home banner "You do not have Posting Rights on this Home unit… REQUEST" is never tapped. The suite only
checks whether it shows.

## Current coverage

Scope: **Create Project** and **Join Project** flows, the in-project chat /
calendar / email / C&C / Tools suites, and the **Account Hub modules** (see
[Account Hub modules](#account-hub-modules-time-card-payroll-cost-report-ad-dashboard-supporting-artistes)).

**JoinProjectTest** (7 cases)
1. All screen elements visible (code field, terms, Next, QR option)
2. Empty code → "Project Code Cannot be Empty"
3. Whitespace-only code → treated as empty
4. Code without accepting terms → terms error
5. Invalid code → server rejection, stays on screen
6. 184-char special-character code → no crash, no navigation
7. Back button returns to Start & Join

**CreateProjectValidationTest** (20 cases — mirrors the app's validation ladder;
all project creation uses the Entertainment type, never Personal Communication)
1. Form renders end-to-end (scroll to Submit)
2. Verify tap without language (masks email error)
3. Empty form → "All Fields are required"
4–6. First name: too short / too long / special characters
7–9. Last name: empty / too short / special characters
10. Missing project type
11. Entertainment without sub-type
12. Sub-type (Feature) selected, missing language
13–15. Project name: empty / under 3 chars / over 25 chars
16–18. Email: empty / malformed / valid-but-unverified
19–20. Verify tap with empty / malformed email (language selected)

**CreateProjectSubTypeTest** (3 cases, skipped if the backend lacks the type)
1. Entertainment without sub-type → error
2. "Other" with sub-type under 3 chars → error
3. Personal hides the sub-type field

**HomeChatTest** (13 cases — inside a project, needs posting rights; runs via
`--home`). Units strip + per-unit chat:
units listed / select unit → chat opens; send validation (empty keeps Send
hidden, whitespace not sendable, typing reveals Send, valid message posts,
>2000 chars → limit error); attachment picker offers ALL 8 media types
(Photo/Gallery/Video/Video Gallery/Audio/Document/Location/Contact) and each
type opens its next screen without crashing / cancel sends nothing; reply via
long-press menu → preview → cancel, and reply-to-own-message posts. Sends real
messages tagged `qa-auto-…`.

Note: HomeChatTest verifies every type is present and each route opens. Full
send + editing + post-send is automated for the app's-own-UI types in
**MediaPreviewTest** (`--home`); the system-picker/camera types are covered by
[MANUAL_MEDIA_CHECKLIST.md](MANUAL_MEDIA_CHECKLIST.md).

**MediaPreviewTest** (8 cases — image preview/editor + post-send; needs a chat
unit with posting rights and an image on the device — the runner pushes one):
preview opens (caption/edit/send); caption accepts text; editor exercises the
three tools (Paint/Crop/Add-Text — **no rotate exists**) with draw+apply, text,
crop, undo, save; send posts with loader + media bubble; tapping opens the
viewer; download control (received media); reply-on-media; and Video Gallery
send (skips if no video on device). Fixtures in src/test/resources/fixtures.

**CallSheetTest** (6 cases — the call-sheet unit's document-upload popups; runs
via `--home`). On a call-sheet unit with existing content, tapping attachment
shows the first confirmation popup (Continuation / New / Cancel): popup appears,
Cancel opens nothing, **Continuation → document-only picker**; New → the
replace-warning popup (No / Yes): No cancels, **Yes → document-only picker**.
Skips when the project has no call-sheet unit or it is empty.

**CalendarTest** (13 cases — verified live against the real new-calendar UI):
calendar screen loads (+ auto-allows the calendar-permission popup); month
next/prev/Today navigation; event form shows **all** fields (title, color,
full-day, start/end dates+times, timezone, repeat, description, location,
call-type, invitees, Create); form **defaults populated** (today, times,
timezone, "Audio Call"); validation ladder (empty/short title, members-no-
invitees, recurring-no-end) asserted via **save-blocked / form-stays-open**
(Android 12+ hides Toasts from automation); Repeat dialog options; all-day
hides time pickers; Personal type; description accepts text; back discards.

**CalendarTest** (26 cases — comprehensive, verified against the real UI):
screen + month/week navigation; all form fields + populated defaults; validation
ladder (empty/short title, members-no-invitees, recurring-no-end) via save-blocked
signal; **all pickers** (call-type, reminder, timezone search+select, invitee
picker, colour, date, time) + Repeat dialog; **successful Personal event create →
appears on calendar → view detail → edit → delete**; week-view toggle; Events /
Join Call quick actions. Errors are Toasts (hidden from automation on Android 12+),
so validation asserts on save-blocked + navigation, not toast text.

Legacy note — the older 13/9-case descriptions are superseded. **CalendarTest** (older 13-case block — Home "Calendar" unit → new-calendar event form; runs
via `--home`). Calendar loads (month grid + FAB); next/prev month navigation;
event-form validation ladder (empty title / <3 chars → "Title must be at least
3 characters"; members event with no invitees blocked; recurring event without
a repeat-end blocked); Personal vs Members type; All-day hides time pickers;
back discards. Errors are Android Toasts.

**ProjectListTest** (7 cases — needs a logged-in app with projects; every case
skips with instructions otherwise. Runs after the E2E.)
1. List shows project rows, search, Start/Join buttons
2. Search filters by name
3. Non-matching search shows empty state
4. Clearing search restores the list
5. Tapping a project enters it (toolbar shows the project name)
6. "Change Project" switches to another project from inside the app
7. Relaunch lands back on the list (multi-project account)

**JoinProjectE2ETest** (14 cases — joins with the REAL project code from
`zillit.projectCode` in config, currently 983699; clear it to enter the code
manually on the emulator instead)
1. Valid code opens the user-details page
2. Empty form flags first name (the "All Fields required" branch is unreachable — app quirk)
3–7. First/last name: length + special-character rules
8. Missing department
9. Designation tapped before department → "select department first"
10–11. Missing designation / missing unit
12–13. Malformed optional email / phone without country code
14. Fully valid details reach the take-a-selfie dialog
    (the selfie + final submission stay manual — camera/face recognition)

**CreateProjectE2ETest** (1 case, creates real backend data)
- Full form → send OTP to `vidyasagar+01@zillit.com` → **human enters OTP on
  the emulator (up to 5 min)** → verified badge → editing email resets
  verification (and restoring it restores the badge) → storage-code special
  chars rejected → phone without country code rejected → submit without terms
  rejected → accept terms → project created (Share Project Code screen).

## Account Hub modules (Time Card, Payroll, Cost Report, AD Dashboard, Supporting Artistes, Petty Cash, Expense Cards, Purchase Order, Invoices, Deal Memo, Talent Deals, Crew DOOD, Asset Register, Account Hub)

Android counterparts of the web Playwright kits (`zillit_web/e2e/<module>/scenarios.md`)
and the iOS kits (`ios-e2e/<module>/`), for what the Android app has (mapped from
Zillit-Android `origin/development`, 21 Nov 2026). Case ids: `ATC-` Time Card,
`APAY-` Payroll, `ACR-` Cost Report, `AAD-` AD Dashboard, `ASA-` Supporting Artistes.
Not run on a device yet. Every class also has a web `SEED` case (Order 0) and, where
the web / iOS kits put something back, a `SWEEP` case (counts below exclude them).

**Rules every suite follows**
- Project **Account Hub Test** only (`zillit.project`); a device on another project is
  switched to it, never tested elsewhere.
- **No static users.** A suite declares role slots (`user1`, `user2`, `user3`); each slot
  is a device and whoever is logged in there is that slot's user, read from the
  Settings header (name, designation, admin). `user1` = the primary device
  (`zillit.udid`); `user2` / `user3` = `ZILLIT_USER2_UDID` / `ZILLIT_USER3_UDID`
  (logged in as different users). A missing device makes the case skip with what
  to set up.
- **Web side (user, 21 Nov): "accountant side will always be on web side. android
  will do its own step".** The devices act only as the crew-side users (user,
  approver, coordinator). Every accountant / admin step — rights in the permission
  grid, approval levels, settings, Ready to Collect / Collected / audit / post /
  top-ups, review / match / post, invoice Accept, issuing a deal, closing a float,
  verifying a vendor — is done **on the web by the suite itself** (`core/WebSteps`
  → `tools/web-steps/run.mjs`, which runs the iOS kits' own `ios-e2e/<kit>/web-steps.js`
  plus a few repo steps in `tools/web-steps/*.mjs`). Each suite's `SEED` case sets
  its preconditions on the web and its `SWEEP` puts back what the web / iOS kits
  put back. A web step that can't be done **fails** the case with the step and
  what the web showed — never a skip. After SEED a missing role fails too.
  Needs `ZILLIT_WEB_PROFILE` = a signed-in QA Agents web profile folder
  (e.g. `~/Documents/zillit/qa-agents/data/profiles/web-1`) and Node (Playwright
  comes from `zillit_web`, linked via `ios-e2e`).
- **Writes need `ZILLIT_ALLOW_DATA_CHANGES=true`** (like the kits' `E2E_ALLOW_DATA_CHANGES`);
  read-only cases always run.
- Shared state with the web / iOS kits: `~/Downloads/zillit-e2e/<kit>/kit-state.json`
  (Time Card `runCounter`, `approvedWeeks`; AD `cArtiste`, `submittedDays`; Cost
  Report `lastSnapshotUrl`). Written: the Time Card counter, and each suite's own
  `android-<kit>` record (run number, what SEED changed, what the run left).
- Run order: the chained classes carry a class `@Order` (Time Card 100–102, Petty
  Cash 110–114). Appium's idle limit is raised to 900 s (`zillit.newCommandTimeout`)
  because extra devices wait while the web works.

```bash
ZILLIT_USER2_UDID=<serial2> ZILLIT_USER3_UDID=<serial3> ZILLIT_ALLOW_DATA_CHANGES=true \
ZILLIT_WEB_PROFILE=$HOME/Documents/zillit/qa-agents/data/profiles/web-1 \
  ./gradlew test --tests 'com.zillit.automation.tests.TimecardWeeklyTest'
./run-and-report.sh --account-hub      # every module class (+ Google Sheet report)
```
Receipt images for Petty Cash / Expense Cards are read from
`src/test/resources/fixtures/receipts/`, then `zillit.receiptImagesDir`, then
`~/Downloads/receipt-images/`, and pushed to the device's Pictures folder (kept).

**TimecardWeeklyTest** (8 cases — user1 week owner with a deal covering earlier
weeks, user2 approver on Time Card's Default level 1)
- ATC-01 landing: Daily Login + Menu → Weekly Time Card; no Configuration ·
  ATC-01b user2's Menu has Approval Queue
- ATC-02 this run's week (via History → "View Full Time Card"): range, seven days,
  Draft, Submit week / + Assign / + Add note
- ATC-03 Monday SWD 08:00–18:00, Tuesday Day-Off, Save, kept after reopening
- ATC-04 notes: empty note refused; note listed
- ATC-05 submit → Awaiting approval; user2's queue lists it
- ATC-06 reject: empty reason not accepted; with a reason → Rejected, resubmittable
- ATC-07 Wednesday added, resubmitted, approved ("Approve £…") → Approved and locked

**TimecardDailyLoginTest** (1 case — user3): ATC-10 Log In / Log Out → "Login /
Logout recorded" → Day complete (location switch off first; once a day, then
read-only); today's Weekly day offers "Log in/out".

**TimecardCompleterTest** (4 cases — user1 owner, user3 completer)
- ATC-20 assign the run's second week to user3 ("This week") → Assigned Time Card
- ATC-21 user3 fills Monday / Tuesday (no rates shown), "Submit to … for review"
- ATC-22 Review Inbox: a return needs a note; Tuesday returned, Monday approved
- ATC-23 user3 sees "Returned by …" + note; unassign → week leaves user3's list

**Full spec additions (22 Nov; matched with web TC-40…47 / PAY-40…46 and iOS by
scenario — tables in `zillit_web/e2e/timecard/scenarios.md` and `…/payroll/scenarios.md`).**
TimecardWeeklyTest: ATC-40 a published production report fills UNIT CALL / UNIT WRAP
(the web makes it; "Production report" filling My Call / My Wrap fails today) · ATC-41
meal · ATC-42 a web-locked week is read-only · ATC-43 History offers a download for a
posted / paid week (none on Android today, so it fails).
**TimecardEntriesTest** (class order 103, the entries week): ATC-50 Weekly auto-save
(Weekly needs Save today, so it fails) · ATC-51 allowances / rentals / extras and the
"3 in 5" / "5 Days Week" rule = rate × min(worked days, cap) / cap (fails today) ·
ATC-52 submit refused with unfilled days, Holiday / Day-Off need no times · ATC-53 a
crew note read by the web accountant in Processing · ATC-54 the web sends the pending
week straight to the Payroll Run (Approved, note in the drawer; read-only on the phone).
**TimecardReviewTest** (class order 104, the review week): ATC-60…62 "All weeks"
assigned, Assigned Time Cards oldest week first then owner A→Z · ATC-63 completer
auto-save · ATC-64…66 whole week submitted, "Return All to Completer" (reason needed),
"Approve All Days" · ATC-67 / SWEEP unassigned.
PayrollTest APAY-06: the run's locked / posted week on the Producer Board.
Extra weeks: each run also takes a second number m from the same counter → review week
1 + 2m and entries week 2 + 2m back. Web steps: `tools/web-steps/timecard.mjs`
(production report), `payroll.mjs` (lock / unlock, post + pay, Processing notes, send to
Run, Run notes). What stays: the entries week submitted and in the Run as Approved.

Weeks: time cards can't be deleted, so each run takes the next number n from the
web kit's counter and uses week 1 + 2n back (weekly) and 2 + 2n back (completer) —
one sequence across web, iOS and Android. Opening Weekly always drafts the
**current** week and pre-fills empty days from the production report; leaving
discards that pre-fill (Save on the run's week saves it). Not on Android: TC-00 /
TC-08 / SEED (web setup) and TC-30…32 (Configuration).

**PayrollTest** (5 cases, read-only — user1 with the Payroll tool's Viewing, or
Accounts, or a producer): APAY-01 landing has only "Producer Board Payroll
Status" · APAY-02 week stepper (no future weeks, "Go to this week") · APAY-03
department groups + status pills, empty search · APAY-04 the Time Card kit's
newest approved week: KPIs BASIC / WORKED / OVERTIME / ALLOWANCES / EST. GROSS,
DAILY BREAKDOWN, no write action · APAY-05 day cards toggle; back to the list.
Not on Android: the accountant workspace (Processing, Run, Journal Ledger,
History, Entry Setup) and Production Report Payroll — Processing / Run /
Accountant Payroll / BACS are coded but unreachable (PAY-05, 10…13, 20…24, 30, 31). The scenario-by-scenario tables with the web and iOS IDs (22 Nov) are in `zillit_web/e2e/timecard/scenarios.md` → "Web · iOS · Android (Time Card, 22 Nov)" and `zillit_web/e2e/payroll/scenarios.md` → "Web · iOS · Android (Payroll, 22 Nov)".

**CostReportTest** (7 cases, read-only — user1 with the Cost Report tool's
Viewing): ACR-01 tabs Current CR / Posted CRs, no worksheet · ACR-02 filters,
WEEK TO DATE UP TO today, table, Fullscreen (or the unavailable message) ·
ACR-03 company / budget / currency filters · ACR-04 date picker Cancel keeps the
date · ACR-05 Fullscreen (landscape) → Close · ACR-06 Posted CRs rows (cadence,
period, "Posted to ledger"), pull to refresh · ACR-07 a post's page (the web
kit's post when listed): CADENCE / PERIOD / POSTED / BY, note, View Cost Report ·
ACR-08 without the right (web CR-01): the web takes user1's Viewing → Android sends
user1 out of Cost Report silently and hides the Tools row; Viewing given back (recorded).
Not on Android: worksheet (Save Version, Publish, Overages, Export, Lock), Trial
Balance, Bible Report, search, an account's entries, a post's Export.

**AdDashboardTest** (AAD-01…24 + SEED / SWEEP — user1 viewer without the AD Dashboard's
Posting, user2 the AD; setup spec matched with web / iOS by scenario, 22 Nov — table in
`zillit_web/e2e/ad-dashboard/scenarios.md` → "Web · iOS · Android (AD Dashboard, 22 Nov)").
AAD-01…11 launcher, without-Posting gates, Register + filters + the web kit's artiste,
Add Extras form, Today's List, Submit Day (the web kit's day: "Agency · CUR" row,
"Purchase Order — e2e Agency" card), day screens, PO / Payroll Queue (the agency PO),
reports, queries, Rates & Config + Agency · AAD-12/13 the run's external artiste
created, blocked, unblocked (it stays: no Register Delete) · AAD-14…18 Rates & Config:
a day rate changed / saved / put back, day types, allowances and fees (no non-union
rentals — finding), OT / premium / penalty rules, a union's rates per category ·
AAD-19…22 tomorrow's day: the run's artiste booked, Upcoming lists it (no "future day
is read only" on Android — finding), the run's artiste absent / undo / present and
wrapped (so the web's Submit Day the next day isn't refused; call-in for everyone stays
the web kit's, on today), an allowance / fee tile toggled ·
AAD-23 the newest unsubmitted past day submitted from Shoot Schedule (agency PO refs
recorded for the web sweep; fails when none) · AAD-24 the CSV agency list (web AD-39):
Artistes Onboarding → Upload → Agency Upload, a CSV of ONE "e2e AndCsv<run>" artiste of
"e2e Agency" pushed to /sdcard/Download → 1 valid → "Import 1 valid" → in the Register
(Pending) and on today's list (Android books every imported row on today), checked on
the web Register too (`tools/web-steps/ad-dashboard.mjs`, read only). When today is
already submitted, Agency Upload should say so and add to the register only, as the web
does; Android has no such check — finding, nothing imported. No Direct PAYE list —
finding, like AD-39.
Data (user, 21–22 Nov): what can't be undone stays — the run's artiste, its tomorrow
booking, a submitted past day and its PO, and the run's CSV row (user: "Write it, keep
the rows"; recorded in `android-ad-dashboard → csvRows`). The web kit marks the CSV row
present with everyone (AD-43), wraps it out (AD-13) and submits it with the day; its
agency line goes on the kit agency's PO, which the web sweep deletes.

**SupportingArtistesTest** (11 cases + SEED / SWEEP — user1 the artiste on the AD Register with a
submitted day, user2 the AD): ASA-01 dashboard greets user1; WORK / MY ACCOUNT;
"Action needed" exactly while a voucher waits · ASA-02 voucher chips + statuses ·
ASA-03 voucher page + Export PDF (chooser) · ASA-04 sign the waiting voucher once
(typed, both consents; Sign stays off until then) or check the signature ·
ASA-10 raise today's query (one thread per day) · ASA-11 user2 replies as the AD ·
ASA-12 user1 reads it and resolves · ASA-20 mobile number changed, shown, put
back · ASA-21 Productions and Pay History. Run the web AD Dashboard kit first (it
registers the artiste and submits the day). Not on Android: "Export all", the KPI
row, a voucher's raise-query link; New query has no topic / priority.
ASA-22 Productions shows only this project · ASA-23 Pay History should list the past
vouchers, signed and not (Android lists pay runs, so it fails — finding). Table:
`zillit_web/e2e/supporting-artists/scenarios.md` → "Web · iOS · Android (Supporting
Artistes, 22 Nov)".

### Petty Cash, Expense Cards, Purchase Order, Invoices, Deal Memo, Talent Deals, Crew DOOD, Asset Register, Account Hub

Written 21 Nov from the Android code (`origin/development`) and the web / iOS kits;
not run yet. Each class starts with a web `SEED` and ends with a `SWEEP`
(counts below include them). Decisions: `android-questions-batch2.md` /
`android-questions-batch3.md` in the session notes.

**Petty Cash** — `PettyCashA1FloatsTest` (11) → `B1ReceiptsTest` (4) → `C1OopTest` (2) →
`D1TopUpsTest` (4) → `D2ExtrasTest` (7) → `E1CloseTest` (3), one chain, class `@Order`
110–115 (user1 holder, user2 approver, user3 coordinator; full spec matched with web /
iOS by scenario, 22 Nov). SEED: Viewing, kit switches, user1's department level 1 =
user2; earlier kit floats settled on the web, those still Awaiting Approval rejected by
user2. APC-00…07 floats (form checks, request 50, user2 rejects 20, approves; web Ready
to Collect / Collected) · APC-08 web overrides a float → Approved · APC-09 float cap flat
/ weekly-salary (Android only warns and the server doesn't enforce it, so this fails as a
finding) · APC-10…13 receipts (web audit, user2 rejects / approves, web post) ·
APC-20/21 Out of Pocket (bank details blank) · APC-30…33 top-ups (full, skipped, partial
with a note) · APC-50…56 on their own float: coordinator coding (user3 codes and forwards
to audit; as level-1 approver too, user3 approves it later in the Approval Queue like any
approver — cash has no "Approve & Submit", user rule), OOP via payroll on / off (the
form ignores the setting, so "off" fails), "Reimburse to Float" → web Top-Ups, web
override of a receipt approval, a claim over the float → BACS in Payment Routing ·
APC-40/41 closing batch → Pending Return, web records the return. Settings changed for
the run are put back (also by the SWEEP if a case failed). Receipt images 34–38 and 40,
used by no other kit. Not on Android: Record Cash Return, Cash Recon, Funds, accountant
views. The web "Override" shows only when the app sends `can_override`. The scenario-by-scenario table with the web and iOS IDs is in `zillit_web/e2e/cash-expenses/scenarios.md` → "Matched on web, iOS and Android".

**Production Expense Cards** — `ExpenseCardsTest` (35; user1 holder, user2 approver,
user3 coordinator; full spec, matched with web / iOS by scenario, 22 Nov). SEED: Viewing,
kit settings, level 1 = user2. Card: AEC-03…08 request checks, request → edit → web
review → user2 rejects → re-submit → **user2 approves** (AEC-07), a second request
deleted · AEC-09 web activates it as DIGITAL ("DIGITAL ACTIVE", last four) · AEC-25 the
web assigns the physical card → ACTIVE / PHYSICAL CARD with the new last four · AEC-26/28 web suspends (phone: SUSPENDED, no upload or
top-up) → reactivates · AEC-27 a card the web requested for user1 shows on the phone; user2 approves, the web
activates it as physical straight away (ACTIVE / PHYSICAL CARD), then suspends it ·
AEC-29 request cap (flat / weekly-salary; **not on Android** — the form doesn't check
it, so this fails as a finding). Receipts: AEC-10…16 checks, batch upload (Harrow ticks
"Request top-up"), details, delete, web import + match, approve / reject with reason,
resubmit, web post → Posted · AEC-17 statement line sent to the crew portal · AEC-18
upload after the statement line (Bella Forno Pizzeria 36.30, an image no other kit uses)
→ matched / suggestion · AEC-30…33 coordinator coding
(web turns "Require Coordinator Coding" on and makes user3 coordinator; user3 codes →
user2's queue; as level 1 too → auto-approved; all put back). Top-ups: AEC-19 the
upload's top-up in the web Top-Up To Do · AEC-20…23 Card Extension request (checks) →
full / partial / skipped, details and history. BS control code (user rule): asked at
**activation**, not at submit — the web app does the reverse today, so AEC-06 / 07 / 09
(and 27 if the accountant form refuses a blank code) fail on it by design, then fill the
code and carry on. Each run makes a new card and the previous one stays suspended (iOS
rule). Not on Android: card Override, Return to Approval, the accountant console. The scenario-by-scenario table with the web and iOS IDs is in `zillit_web/e2e/card-expenses/scenarios.md` → "Matched on web, iOS and Android".

**Purchase Order** — `PurchaseOrderTest` (16; user1 raiser, user2 approver). SEED:
Viewing, user1's department PO level. APO-01…05 entry, tabs, form / line / tax /
delivery checks, pickers (dry) · APO-06…09 raise → user2 rejects (reason) → edit →
approves · APO-10 draft · APO-11 template create / delete · APO-12 delete pending ·
APO-13 no accountant actions. Approved PO kept; no attachments.
**Invoices** — `InvoicesTest` (17; scenarios matched with the web and iOS kits, 22 Nov): AIN-01 entry · AIN-02 6-page PDF refused · AIN-12 a .txt refused ("Only PDF, JPG, or PNG" on web) · AIN-03
two generated PDFs uploaded · AIN-04 Inbox detail (PAYMENT METHOD printed: the OCR's
pay_method, else BACS) · AIN-05/06 web Accept + send → user2 approves / rejects ·
AIN-07 no accountant pipeline · AIN-08 processing options ("Send to Accounts": Against
Purchase Order / Cheque Request / Wire Request) → web Inbox "Wire Transfer" / "Cheque",
Approval Queue pills "Urgent Wire Request" / "Cheque Request" · AIN-09 payment run
approved by user2 (web: Run Authorization Level 1 = user2, the kit invoice posted, a
BACs run created only at "1 Selected"; Android: Payment Runs → "BACS" / "Pending (0/1)"
→ Approve; web reads "Approved"; the run stays) · AIN-10 payment run rejected (an empty
reason must give a message — the app silently ignores it, so this fails until fixed;
with a reason → web "Rejected" + who / why; the web cancels the run) · AIN-11 My
Department lists the department's invoice raised by someone else (and My Invoices doesn't) ·
AIN-13 the reading: My Invoices and the web Inbox review match the generated PDF (number,
supplier, dates, gross; the device's preview shows only the file name) · AIN-14 "Payment
Runs" only for run signers (user1 none, user2 once Level 1). SWEEP puts Run
Authorization back exactly as recorded. The scenario-by-scenario table with the web and iOS
IDs is in `zillit_web/e2e/invoices/scenarios.md` → "Matched on web, iOS and Android".
User rule (22 Nov): "Mobile only uploads the invoice, approves/rejects invoice and
payment runs" — the rest is web steps (`tools/web-steps/invoices.mjs`). Not on Android: the
whole accountant console (Enter PO, Process, Post, Send to Vendor; Inbox,
Pre-approval, Entry, Register).

**Deal Memo** — `DealMemoTest` (17; user1 crew, user2 approver, user3 coordinator).
SEED: Viewing, an Issued deal for user1 (web), user1's department level. ADM-01…05
menu, My Deal, Complete Your Details (no typing), NDA, Approval Queue · ADM-06
details filled · ADM-07/08 send gate, Reject sheet (Cancel) · ADM-10 crew signs and
sends · ADM-11 user2 approves · ADM-13…18 audit trail, All Deals, Notices, Create
gate, Edit menu (read-only). Left out: real Reject, Chase, amend acknowledge,
builder / setup edits.
**Talent Deals** — `TalentDealsTest` (12; user1 writer, user2 viewer). SEED: rights.
ATD-01…04 list, role picker, empty form, withholding maths (unsaved) · ATD-05…08
save, view, edit, search, delete a contract (live on user2) · ATD-10/11 without
Viewing / view-only.

**Crew DOOD** — `CrewDoodTest` (28; user1 viewer, user2 editor). SEED: rights.
ACD-01…19 open, search, departments, codes vs the web's data, a person's page ·
ACD-20…24 editor checks, save / remove a holiday · ACD-25 export · ACD-27 live
change · ACD-02…04 Viewing revoked / given back. Left out: phone-settings cases,
notice live update.
**Asset Register** — `AssetRegisterTest` (12; user1 crew, user2 editor). SEED: rights.
AAR-01…09 register, filters, web rule, read-only crew, Keep + note, unsaved note,
web Sell arrives live, add a PDF, export. SWEEP puts Keep / Sell back and removes
the PDF.
**Account Hub** — `AccountHubTest` (16; user1 crew, user2 accountant / admin).
AAH-01 / 02 the Account Hub web-only dialog and its ⓘ (Budget Builder isn't one of the user's modules: no case) · AAH-10 / 14
Production Setup company and bank forms (dry) · AAH-20…28 Vendors (in Purchase
Orders): checks, accountant vendor Verified, crew vendor Unverified → web verifies
→ edit, crew limits, a PO's vendor (Cancel), both deleted. Not on Android: Budget,
Chart of Accounts, Period Close, Forms Configuration, approval levels.

Found in the Android code (to confirm in runs; reported, not fixed): Payroll's
workspace screens are built but unreachable, and unmapped statuses show raw
("Final_approved"); Time Card's owner sees no rejection reason, an empty
rejection reason is only refused by the server ("Couldn't reject"), Submit /
Approve have no confirmation, opening Weekly drafts the week; AD lists Run Current
Day / Onboarding / Rates to users without Posting, a missing rights row counts as
Posting, and the read-only Run Day text says "submitted" for view-only users;
the SA reply toast tells the artiste "the artiste sees it instantly".
New modules: Payroll / Cost Report / Expense Cards / Petty Cash accountant
screens are coded but unreachable from the Tools tile; card write calls ignore the
HTTP status (a "success" toast next to a server error), receipts never show a
rejection reason, the card "+" shows while a card is active; Petty Cash forms'
Back → "Save" submits the request and the receipt date isn't validated; Invoices
accepts a .txt and an approved invoice may read "Pending"; Deal Memo's Complete
Your Details PATCHes the whole deal 1.5 s after any edit, "Approved" filter lists
Active deals only, "Activate" is offered on Approved deals, a false "You have
edited your signed deal memo" snackbar follows the crew's signature; Talent Deals'
territory no longer sets the currency; the crew vendor banner says vendors are
"automatically marked Verified" (the web makes them Non-Verified); the Asset
Register attachment remove button's content-desc is "Export".

## Google Sheet reporting (no Claude needed)

One-time setup (~3 min):
1. Open the team Google Sheet → **Extensions → Apps Script**.
2. Paste the contents of [tools/google-apps-script.gs](tools/google-apps-script.gs) and
   **Deploy → New deployment → Web app** (Execute as: *Me*, Access: *Anyone with the link*).
3. Copy the `/exec` URL into `config/config.properties` as `zillit.sheetWebhook=…`.

Then a single command runs everything and reports for the developers:

```bash
./run-and-report.sh            # full suite (E2E pauses for manual OTP entry)
./run-and-report.sh --flow     # ONLY the ordered journey: create -> join -> select
./run-and-report.sh --no-e2e   # validation suites only, fully unattended
```

### The happy-path flow (`--flow`)

`ProjectFlowE2ETest` runs the real user journey on ONE app session, in order:
**1. Create a project → 2. Join project 983699 → 3. Select a project.**
The app launches once; permission popups are allowed automatically throughout.
Only step 1 pauses (up to 5 min) for you to type the email OTP on the device.
This is the flow to watch when you want to see create/join/select actually
exercised end to end (the validation suites only check error messages).

The sheet gets a color-coded **Test Reports** tab: a summary row per run
(green = all passed, red = failures) plus one row per test case with the
failure message developers need. `node tools/report-to-sheet.mjs` can also be
run alone to re-push the latest results.

## Adding flows

Create a page object per screen in `pages/` (locators use the app's view IDs,
prefix `com.zillit.zillitapp:id/`), then compose them in a test under `tests/`.
