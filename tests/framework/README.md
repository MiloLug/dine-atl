<!-- SPDX-License-Identifier: MIT -->
# Framework tests

`android.*` API tests against ATL's api-impl, run in-VM on the headless build:
`tools/dine test framework` (after `tools/dine linux build`; engine `tests/harness/framework.py`).
`--gtk` runs them on the gtk build instead, one suite at a time; it needs a display, and
`tools/dine test framework --gtk` gives it a hidden one. `--one-vm` runs the suites as apps side
by side in one VM of the one-process headless build (headless-one), graded against the headless expectations plus a `suite:one-vm` row
for the shared run. `--ios` runs them as apps of one Dine on the phone (engine `tests/harness/instrument.py`; Dine's
dev build bundles the APKs, after `tools/dine ios run`).

- Each `<suite>/` is a test APK (`AndroidManifest.xml`, `src/**/*.java`) built by
  `tests/harness/apk.py` against `test_runner.jar` and ART's JUnit 3 jars.
- The host runs it with `--instrument android.test.InstrumentationTestRunner`, which finds the
  APK's `TestCase`s in its dex. Tests that need a window start an activity of their own APK with
  `startActivitySync` and touch views in `runOnMainSync`.
- The harness grades the `INSTRUMENTATION_*` output, each line prefixed with the app's package
  (`[<package>] `), and a run that aborts, finds no tests or leaves a test unfinished fails
  `suite:<name>`. A finished run ends its app; the VM exits 0 after the last app.
- `expectations/linux-x86_64-headless.json` and `linux-x86_64-gtk.json` list each build's tests
  expected to fail, and the `.tests.txt` beside each the tests a whole run executes. The rules,
  and what `--update-expectations` records, are in the superproject's `tests/harness/README.md`
  "Baselines".
- Runs set `DINE_TEST_PROCESS_MODE` to the build's process mode, which `ProcessModeTest` compares with
  what Java and C have.
- Runs set `MALLOC_PERTURB_`: freed memory is filled, which makes a use-after-free more likely to
  fail a test.
