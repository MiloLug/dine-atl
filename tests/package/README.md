<!-- SPDX-License-Identifier: MIT -->
# Package tests

Install, query and removal through the package registry on the headless build:
`tools/dine test package` (after `tools/dine linux build`; engine `tests/harness/package.py`). Every
check runs in a prefix of its own (`DINE_PREFIX`).

- `fixtures/`: the APKs the checks install, built by `tests/harness/apk.py`; `package.py`'s
  `FIXTURES` names each variant (version code, renamed package, signing key, strings replaced in the
  manifest). `ext` has no launcher activity and requests the feature `dine.test.extension`; `driver`
  is an installer app; `plain` is `app` with its own provider authority, `provdup` is `app` renamed
  with `app`'s authority kept; `acct`, `acctpeer` (its certificate) and
  `acctrival` (another) declare one account type, `acct-v2` moves its XML to another resource id,
  and `acct-v3` declares no type; `shown-v2` renames `shown`'s activity and changes its icon; `bare` has
  neither `<application>` nor `<instrumentation>`.
- `keys/`: two test keystores (`a.p12`, `b.p12`, password `dine-test`), our own; a fixture with a
  key in `FIXTURES` is v1-signed with it, since ATL reads no v2 or v3 signature block; the others
  are unsigned for ATL (a test needs that).
- Rows `cli:*`: installs, uninstalls, runs and a refused second app through the CLI, graded on exit codes, the registry's
  rows (read with Python's `sqlite3`) and the files in the prefix.
- `suite/`: a JUnit APK run with `--instrument` after the harness installs its fixtures; its rows are
  `<Class>#<test>`, with `suite:junit` for the run itself and `cli:reparse`, graded in the same
  phase on a row the harness made stale.
- Rows `scenario:*`: the `driver` app installs the way apps do (sessions, intents, a content URI from
  its own provider), one process per scenario, its dialogs answered in order by `ATL_DIALOG_ANSWERS`;
  after each, every stored APK must exist and staging and the trash must be empty. `session_forged_*`: the driver
  forges a signature block and changes its own providers so that it would hold, or changes a signed package and brings a charset with the alias `UTF-8`;
  ATL must see an unsigned package.
- On the phone, the dev build's atl screen has an `installer` tile: `driver` installs `ext` through a
  session and confirms from its Application context, the dialog answered by hand or `dbg ui activate`.
- `expectations/linux-x86_64-headless.json`: rows expected to fail; `.tests.txt` beside it: the rows a
  whole run executes (the superproject's `tests/harness/README.md` "Baselines").

Not covered yet: v2 and v3 signatures (:=bug-tracker::ATL-35=: in `notes/bug-tracker.md`), per-ABI native libraries
(:=general-todo::ATL-106=:), multidex, broken zips and the other gaps listed in :=general-todo::TOOL-16=: (`notes/general-todo.md`).
