<!-- SPDX-License-Identifier: MIT -->
# app-ui suite

dine-atl's test APKs as scenarios: each one starts an APK, sends the system verbs and input, and
checks the lines ATL prints. The engine is the superproject's `tests/harness/` (`appui.py`
runs the suite, `scenario.py` holds the format); grading follows `tests/harness/README.md`
"Baselines". The test APKs' sources are in `apks/`, the goldens in `goldens/`; `private-bus.conf` is
the D-Bus config of rows that need a bus of their own. `desktop/fake_notifications.c`, which the gtk build
compiles, is the notification server of `background:notifications`: no row may post to the user's desktop.
`desktop/launch.py` starts a row's app through a desktop entry, as a desktop does.

```sh
tools/dine test app-ui [--gtk | --one-process | --ios [--fresh]] [-f REGEX] [--update-expectations] [--update-goldens]
```

`--gtk` runs the gtk target on a hidden display. `--one-process` runs the headless-one target. `--ios` runs the ios rows in Dine on the phone: a
dev build installed by `tools/dine ios run`, and the debug server, which the runner starts when none
runs; `--fresh` gives each row a Dine of its own. `-f` filters on row names. `--update-goldens` writes each golden a scenario compares against from
this run's dump; review the diff before committing it.

## Targets

| Target | Build | Expectations | Verbs |
|---|---|---|---|
| headless | `out/linux/build/dine-atl-headless`, driven through the cli host's `-c` (`tools/py/dine/headless.py`, which `tools/dine dbg --target headless` shares) | `linux-x86_64-headless` | `back`, `minimize`, `restore`, `insets`, `size`, `night`, `tap`, `touch`, `key`, `text`, `answer`, `dump` |
| headless-one | `out/linux/build/dine-atl-headless-one`, the same host built for several apps in one process; the same `-c`, where `@<n> <verb>` names the app | `linux-x86_64-headless-one` | as headless, `fail`, `close`, `start` |
| gtk | `out/linux/build/dine-atl`, driven through its debug agent's socket (`src/backends/ui/gtk/agent.c`, `tools/py/dine/gtkdrive.py`), one row at a time | `linux-x86_64-gtk` | `back`, `touch`, `activate`, `insert`, `gdkkey`, `state`, `settle`, `ls`, `dump` |
| ios | Dine's dev build on the phone, which rows share (below): the APK starts through Dine's dev control (`apps/Dine/Sources/Dine/Dev/DevControl.swift`, `tools/py/dine/iosdrive.py`), input goes through uidrive's agent, output is the debug server's syslog capture | `ios-arm64-uikit` | `back`, `minimize`, `restore`, `close`, `wait`, `start`, `away`, `activate`, `declined`, `insert`, `tap`, `tap_window`, `dine_window`, `screen`, `drag`, `pinch`, `press`, `appearance`, `ls`, `dump` |

A scenario lists its targets (default `headless`). One that lists `headless` runs on headless-one too, where its
`only("headless", …)` items hold as well; `one_process=False` keeps out a row that is about the per-process mode, with
the reason beside it. A step whose verb its target lacks fails the row
before ATL starts, `only`'s targets and the closing `dump` included, as does a `Start` with `dpi` or
`back` on gtk, whose command line has neither. A scenario about the host's
exact values (insets in dp, sizes, `-b`, 480 dpi) names one target. A scenario whose subject is the
APK names both and marks what differs with `only(targets, item)`: a class, an expected line or a
step that holds on those targets alone. On gtk, scripted dialog answers come from
`ATL_DIALOG_ANSWERS` in `Start`'s `env`; there are no host lines.

On ios:
- Rows whose first `Start` has the same `env` run one after another in one Dine; those of `graphics` and `media`, which
  measure time, in another. Between two rows the control's `reset` closes every app, takes down Dine's windows and deletes
  what the apps stored, installs excepted; its lines count for the row before. A row that needs a VM no other
  app ran in has `own_process=True`. A new Dine follows 40 app starts, a slow or failed reset, a thread left over and a
  dead Dine; one that died between two rows fails the one before. A row that fails in a shared Dine runs once more
  alone: it stays failed, and its problem ends with `fails shared, passes alone` or `fails alone too`. That run's log is
  in `runs/<run>/alone/`, and `runs/<run>/rows.tsv` has each row's status, seconds, Dine, its app starts and MiB, and why no
  other row could use that Dine.
- `start` and the system verbs run Dine's own paths: the atl tiles' start, the gestures' Back and
  Home, the apps list's return (`restore()` opens the list and takes its "back to app"). Dine makes its VM when it
  opens, with a `DINE_PREFIX` that is empty at each launch; the first `Start`'s `env` goes into the launch, so a
  later one can't have any. `on(n, restore())` brings app n back through its
  tile's start, and `start(apk, activity, title)` starts the next app amid the steps.
- What a person can't do on Dine's screen fails: Back, minimize and input for an app that isn't in front, and a
  start or restore while another app is. `on(n, dump())` and the log steps reach an app in the back too.
- A reply means the verb was asked for: a step after a system verb waits for what it did (`nav:
  container dismissed home` and `- onStop - yay!` after a minimize).
- `activate`, `declined`, `insert`, `shows`, `gone` and `field` pick the element with exactly that
  label (a field's label is its hint); `tap(label)`, `drag(start, end, ms)` (screen points) and
  `press(key)` are real input, sent once no present or dismiss runs on Dine's screen.
- Three writers reach the log: ATL's and Java's lines relayed in order, Dine's Swift lines and
  artbridge's `atl … main returned N`. A relayed line can come after a Swift line logged later, so
  `expect` and the classes take relayed lines only, and Swift and artbridge lines go through
  `wait(...)`, which takes its patterns in any order.
- An app's end is Dine's `nav: app ending <name>`, at which its container goes, then `nav: app ended <name>
  <status>`; the row's output ends at the last app's, or at the `nav: container dismissed exit` after it, 2 s
  at most. A main thread that is left over logs no `atl … main returned N`. A Dine whose process is gone at the
  end fails the row. Other subsystems' lines of Dine's process (UIKit's, uidrive's) count for the faults alone.
- A row has 120 s, a wanted line 60 s. A request that usbmux didn't deliver goes out once more, with a note in
  the row's log; undelivered twice it stops the run with nothing graded (exit 2), as a launch that fails twice does. A
  request to Dine's control that was sent and got no reply fails the row, and every thread's stack is in
  `stacks-<pid>` beside its log. An undelivered first `start` launches Dine once more, before the run stops.

## Areas

| Area | What it is about | Test apps |
|---|---|---|
| `accounts` | the clipboard, keys, wallpaper and push as an app hears them | `accounts` |
| `activities` | start, result, Back, Home, lifecycle; an app without Java | `activities`, `nativeapp` |
| `background` | notifications | `background` |
| `controls` | buttons, switches, bars, settings pages | `controls` |
| `crashes` | an app fails, the others go on: every way to crash (on the phone the app is alone; its windows are dine-ui's), C after a failure (`native-*`), the report and the crash window | `crashes`, `crashes-native`, `crashes-report` |
| `device` | sensors, location, vibration, network | `device` |
| `dialogs` | alerts, an app's own dialogs, pickers | `dialogs`, `controls` |
| `exits` | an app ends by itself or is closed, and starts again (`again-*`) | `exits` |
| `graphics` | drawing, animation, frames | `graphics` |
| `hangs` | an app stops answering | `hangs` |
| `input` | taps, drags, scrolling, keys, focus | `input`, and the app touched |
| `installer` | an app that installs others | the package suite's `driver` |
| `isolation` | what the apps of one VM share: two apps, shared code, static initializers, the process mode | `isolation`, `isolation-lib`, `isolation-lib-user`, `isolation-initializers`, `isolation-overflows` |
| `keyboard` | when the keyboard opens and the room left above it | `keyboard` |
| `media` | sound, video, recording, speech | `media` |
| `permissions` | the question for a permission; the review of an app that targets 22 | `permissions`, `permissions-legacy` |
| `popups` | popup windows, menus, drop-down lists, toasts | `popups` |
| `screen` | window size, bars, fullscreen, dark mode | `screen` |
| `sharing` | opening links and files, sharing, picking files | `sharing` |
| `startup` | a start while Dine or ATL isn't ready | `broken.apk`, and the apps started |
| `text` | text, text fields | `text` |
| `threads` | compiled code | `jit` |
| `views` | how views are laid out, added and removed; a real app | `views`, `demo_app.apk` |

An app in `apks/` is named after its area, or `<area>-<role>`; its package is `dev.dine.` and the name without hyphens.
`bystander` is the app beside one that fails, hangs or ends. A file `sources` beside a manifest names more source folders,
one per line, relative to the manifest (`helpers/src`).

## Format

Each module `<area>/<module>.py` defines `SCENARIOS`, a list of `Scenario`s built from `scenario.py`; `shared.py` has what
modules of several areas use:

```python
from scenario import Scenario, Start, back, expect, minimize, restore, source

APP = source("activities")   # apks/activities, built by the runner; third_party("x.apk") for a third-party one
SCENARIOS = [
    Scenario("main", Start(APP, "dev/dine/activities/MainActivity"), lines=("nav: ", "host: "), steps=[
        expect("nav: A onCreate", "nav: A onStart"),
        minimize(),
        expect("nav: A onPause", "nav: A onStop", "host: task back host"),
    ]),
]
```

- A row is `<area>:<scenario>` (`activities:main`), whichever module it is in, one ATL process with its own `DINE_PREFIX`.
- A tuple of `Start`s runs an app each in that process (headless-one and ios). `on(n, step)` sends a command, a poll or
  a dump to app n, from 1 in the order of the starts; a step without it goes to app 1. `on(n, ends(status))` is app
  n's end while the others go on. The process's options (`env`, `dpi`, `back`, `vm_args`, `wrap`) go into the
  first `Start`. On headless-one all apps are in front at once, and a later `start(apk, activity)` adds one, as on ios. On ios each app but the last is
  sent Home, once it resumed, before the next one starts, so the last is in front when the steps begin.
- `Start(apk, activity, dpi=None, back=False, env={}, vm_args=(), jit=False, wrap=())`: `back` is `-b`
  (minimize before the start), `vm_args` go to ART as `-X` options, `jit` leaves out the
  `-X -Xint` every other row starts with, `wrap` comes before ATL's argv
  (`dbus-run-session --config-file=… --`).
- `lines` are the line classes `expect` and `seek` see: a prefix, a compiled regex searched in the
  line, or `tag(name)`, the app's log lines with that log tag; `viewtree: end` is always one of them. A line's log prefix (`I/nav     (1234): `) is
  dropped before it is compared.
- `Scenario(..., forbid=(), allow=(), serial=False, one_process=True, timeout=None)`: `forbid` adds regexes no line
  may match, its log prefix (`I/tag(pid): `) dropped; `allow` lets through fault lines that no `fails` step covers, all of a pattern's,
  matched with the prefix; `timeout` is the row's own, in s;
  a `serial` row runs alone, after the others (timing bounds).
- A command argument or an expected line may be computed: a callable of the run's `Ctx` (`lines`
  read so far, their arrival `times`, `matches(regex)`, the last dump `tree`, named dumps `trees`).
  `at(text, cls, nth, dx, dy, tree)` is a view's centre in a dump (the last one, or the one named
  `tree`); on gtk it is the agent's `at` of the element with that label, in app-window px (the
  header bar included), and a dump gives no points. A point fills two arguments of any verb.
  `keep(name, value)` resolves a value once into `ctx.kept`, `kept(name, dx, dy)` reads it back:
  a point taken before the screen changes.
- `Sweep(name, start, kind, before, path, at_least)` (`crashes/native.py`, headless-one) is one row of many processes: the first
  one counts the methods and constructors C calls on the `path`, and must find `at_least` of them. Then each call fails
  in a run of its own: it throws (`throw`), or the app ends in it (`stop`). C has to go on and the app has to end in order.
  `before` are the steps up to the path; None puts the path at the app's start. A failed row names each number and
  call that failed; a run that passed leaves no directory. Of the calls that run due messages (`Looper.loop`) only the
  first of each step counts, since how many the messages take varies. A call that comes in another order is tried again, twice.
- `ctx.reply` is the target's reply to the last command (gtk's agent JSON; headless: none).
- Steps:

| Step | Does |
|---|---|
| `back()`, `minimize()`, `restore()`, `insets(*dp)`, `size(w, h)`, `night(on)`, `tap(text)`, `answer(label)` | sends the verb |
| `touch(action, pointer, x, y)`, `key(action, code, meta, unicode)`, `text(op, *args)` | sends the input line; `text commit\|compose` escape a newline and a backslash |
| `activate(label)`, `insert(hint, text, key)`, `gdkkey(action, keyval, keycode, state)`, `state(label)`, `settle(ms)` | gtk: the agent's verbs (a view's tap, an EditText's focus or a dialog button's activation; text into the field with that hint, `key` pressed after it; a GDK key event; the element's `sensitive` and `focused`; the wait for the last action) |
| `fail(n, kind)`, `fail("settle")`, `fail("end")` | headless-one: the n-th call from here on fails; waits until the app's main thread is quiet; that, and then the window closes |
| `close()`, `go_on_waiting()` | headless-one, ios: the user's Close, or the Wait of an app that hangs; on ios they press the button of its open question |
| `window(code)`, `close_window()`, `tap_window(button)` | ios, nothing elsewhere: Dine's window of that code opens, its Close, and any button of it (0 is Close). While one is open, taps and `shows` see only the window |
| `dine_window(event, **values)` | ios: an event of Dine's windows, as the control's `window` takes it, from an app that isn't there; its buttons only log |
| `finger(x, y, ms)` | ios: a finger on a screen point that long: a tap, or a hold |
| `pinch(x, y, start, end, ms)` | ios: two fingers left and right of a screen point, `start` points apart, then `end` |
| `screen(statusBar=…, staysOn=…)` | ios: polls until iOS shows or hides its status bar, or keeps the screen on, as named |
| `freeze(seconds)` | headless-one: the whole process stands still for that long, by a signal |
| `on(n, step)` | headless-one, ios: the command, poll, dump or `ends` for app n |
| `start(apk, activity, title)` | headless-one (which needs the activity), ios (while no other app is in front): the next app |
| `away(seconds)`, `declined(label)`, `drag(start, end, ms)`, `press(key)`, `appearance(style)`, `gone(label)` | ios: iOS's Settings in front of Dine for that long, then Dine again; an activation the element must decline; a finger's drag; a keyboard key (`uidrive.client.KEYS`); `light`, `dark` or `system`; polls `ls` until the label is off the screen |
| `replied(**fields)` | the reply to the last command has these fields |
| `poll(cmd, ok, timeout, what)`, `shows(label)`, `field(hint, text)` | sends the query until `ok(reply)`, at most `timeout` s; `shows` and `field` poll `ls` for a label or a field's "hint: text" |
| `expect(*lines)` | the next lines of the classes are exactly these, in this order; an item may be a compiled regex |
| `apart(key, *lines)` | the next lines of the classes are these; those in which the regex `key` finds the same text keep their order, the order between two such groups isn't checked |
| `wait(*patterns)` | reads on, past lines of any kind, until each regex matched a line, in any order |
| `seek(pattern)` | reads on to a line that matches; a line of the classes that doesn't fails |
| `logged(*patterns)` | each regex matches a line read so far; `{build}` stands for the build dir |
| `absent(*patterns)` | no line read so far matches any of them |
| `check(fn)` | `fn(ctx)` returns the problem, or None |
| `dump(golden, check, name)` | sends `dump` and reads it: parsed (`ctx.tree`, `ctx.trees[name]`), its `viewtree:` lines equal `goldens/<golden>`, `check` run on it; a line of the classes inside it fails |
| `tree(golden, check, name)` | the same for the next dump without sending one (the first layout's under `ATL_DUMP_VIEWTREE`); lines of the classes inside it are read past |
| `golden(file, pattern)` | each raw line's first match of `pattern`, over the lines read so far, equals `goldens/<file>`'s lines |
| `pause(s)` | reads on for `s` seconds; ATL must not end meanwhile |
| `ends(status)` | ATL ends by itself with this exit status (None: any), with several apps that of the first one to end with another than 0; a line of the classes after the last step fails it; only `logged`, `absent`, `check` and `golden` may follow |
| `fails(code, summary, thread, trace, status)` | `ends(status)` of an app that fails, 10 unless said, alone or in `on(n, …)`; it also reads on to the app's report, `atl: app failed: <code> <package>: <summary>` (`summary` a regex for all of it). `thread` (a regex) is the one its `FATAL EXCEPTION` names, `trace` the line above a stack trace that comes without one; neither: no trace |

- A command that must do nothing is checked by the next command's lines coming first.
- After the last step a scenario without `ends` sends `dump`, with several apps one to each that no `on(n, ends())` ended (gtk's agent prints it once the main
  loop has no ready work; on ios Dine's control asks ATL's test hooks for it, and the runner reads
  to artbridge's `artbridge: dump done` behind it): its `viewtree: end` must be the next
  line of the classes, so a checked line after the last expected one fails. ATL must still be
  running then; the runner kills it and fails the row on a fault anywhere in its output (a Java
  stack line, `UnsatisfiedLinkError`, `JNI DETECTED ERROR`, `Runtime aborting`, the uncaught
  handler, an `atl: hung:` line, a `dump: busy` line: the dump waited 1 s, for a due Java message on headless, for the main
  loop's ready work on gtk; an `atl: fail: busy` line: the main thread wasn't quiet within 5 s).
- Each `fails` step lets one failure through: its report, the one stack trace it names, up to the report, and for
  A04 one `JNI DETECTED ERROR` line. Another app's, a second one, or one that is missing fails the row. On ios each
  `ends` and `fails` covers Dine's one `atl … main returned <status>`.
- A row may start an APK again once its last run has ended or is ending; each start counts as an app of its own for `on(n, …)`. On ios only the
  last one takes commands.
- `update(apk, version)` is a `source()` APK built with that version code, for the Linux targets.
- A line the cli host refused (`commands: …; not "<line>"`) or an agent error reply (`usage: …`,
  `the screen changed since the last ls`) fails the row at once.
- A wanted line waits 30 s; a row has 60 s, then it is graded `timeout`.

Each row's log, with the sent commands as `> <command>` lines, is in
`out/tests/app-ui/runs/<run>/<area>-<scenario>/log`.
