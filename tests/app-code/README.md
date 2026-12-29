<!-- SPDX-License-Identifier: MIT -->
# app-code tests

`android.*` API tests against ATL's api-impl, run in-VM on the headless build:
`tools/dine test app-code` (after `tools/dine linux build`; engine `tests/harness/appcode.py`).
`--gtk` runs them on the gtk build instead, one suite at a time; it needs a display, and
`tools/dine test app-code --gtk` gives it a hidden one. `--one-vm` runs the suites as apps side
by side in one VM of the one-process headless build (headless-one), with expectations of its own and a `suite:one-vm` row
for the shared run. `--ios` runs them as apps of one Dine on the phone (engine `tests/harness/instrument.py`; Dine's
dev build bundles the APKs, after `tools/dine ios run`).

- The first folder is the area. A folder with an `AndroidManifest.xml` is a suite, one test APK, built by
  `tests/harness/apk.py` against `test_runner.jar` and ART's JUnit 3 jars. Its path is its id
  (`isolation/target-25`): the name in `suite:<id>`, in the run directory and for `-f`. Its Java package
  is `dev.dine.appcode.` and the id with dots, without hyphens.
- A class that needs another manifest (permissions, target SDK) gets a suite of its own inside its area.
- `helpers/src` has the activities, services and providers that several suites use. A file `sources`
  beside a manifest names such folders, one per line, relative to the manifest; the suite declares the
  components it uses. A file `targets` beside it names the targets the suite runs on (`headless`, `gtk`, `ios`), one per line;
  without it the suite runs on all. It is for what only some builds have: `device/real` needs the phone's own services,
  `device/none` a build without any. `isolation/shared/src` has the tests that both isolation apps run, each under a
  class of its own name.
- The host runs it with `--instrument android.test.InstrumentationTestRunner`, which finds the
  APK's `TestCase`s in its dex. Tests that need a window start an activity of their own APK with
  `startActivitySync` and touch views in `runOnMainSync`.
- The harness grades the `INSTRUMENTATION_*` output, each line prefixed with the app's package
  (`[<package>] `), and a run that aborts, finds no tests or leaves a test unfinished fails
  `suite:<name>`. A finished run ends its app; the VM exits 0 after the last app.
- `expectations/<build>.json`, one for each of headless, headless-one (`--one-vm`), gtk and the phone, lists the tests
  expected to fail, and the `.tests.txt` beside each the tests a whole run executes. The rules,
  and what `--update-expectations` records, are in the superproject's `tests/harness/README.md`
  "Baselines".
- Runs set `DINE_TEST_PROCESS_MODE` to the build's process mode, which `ProcessModeTest` compares with
  what Java and C have.
- `--one-vm` sets `DINE_TEST_APPS` to the packages it starts. A test that needs another app
  (`helpers/OneVm`) then fails when that one is gone, instead of passing without it.
- Runs set `MALLOC_PERTURB_`: freed memory is filled, which makes a use-after-free more likely to
  fail a test.

## Areas

| Area | What it is about |
|---|---|
| `accounts` | accounts, keys, certificates |
| `activities` | start, result, Back, lifecycle, receivers, fragments |
| `background` | services, jobs, alarms, notifications, push |
| `controls` | buttons, switches, bars, lists of rows, settings pages |
| `crashes` | what a failure's report says of an exception |
| `device` | sensors, location, vibration, network, power; `no-permission` declares none |
| `dialogs` | alerts, an app's own dialogs, date and time pickers |
| `graphics` | drawing, images, animation; `legacy` targets 22 |
| `input` | touch dispatch, gestures, scrolling, keys, focus |
| `installer` | install sessions, what an app learns about packages, the desktop entry's queries |
| `intents` | which component an intent or a provider call reaches |
| `isolation` | what each app of one VM keeps to itself; the two apps run side by side in `--one-vm` and on the phone |
| `keyboard` | soft input modes, the input method, the keyboard's configuration |
| `media` | sound, video, recording, speech; `codecs` needs a build with decoders; `raw` has the files and packets the suites link to |
| `parcels` | Parcel, Binder and what travels in them |
| `permissions` | asking and the answers; `legacy` targets 22, `normal` asks only for normal ones |
| `popups` | popup windows, menus, toasts |
| `resources` | resources, assets, languages, a context's library directories |
| `screen` | windows, bars, insets, configuration changes, wallpaper |
| `sharing` | opening links, sharing, picking files, clipboard |
| `storage` | SQLite, cursors, preferences, providers, files, settings values |
| `text` | text views and fields, spans, formats |
| `threads` | loops, messages, clocks, processes, log, native reads |
| `views` | layout, attaching, inflating |
