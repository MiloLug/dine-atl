# Interpreter suite

dine-atl's test APKs as scenarios: each one starts an APK, sends the system verbs and input, and
checks the lines ATL prints. The engine is the superproject's `tests/harness/` (`interpreter.py`
runs the suite, `scenario.py` holds the format); grading follows `tests/harness/README.md`
"Baselines". The test APK sources and the goldens are in `../headless/`.

```sh
tools/dine test interpreter [-f REGEX] [--update-expectations] [--update-goldens]
```

`-f` filters on row names. `--update-goldens` writes each golden a scenario compares against from
this run's dump; review the diff before committing it.

## Targets

| Target | Build | Expectations | Verbs |
|---|---|---|---|
| headless | `out/linux/build/dine-atl-headless`, driven through the cli host's `-c` | `linux-x86_64-headless` | `back`, `minimize`, `restore`, `insets`, `size`, `tap`, `touch` |

On headless, `minimize` and `restore` are the cli host's `home` and `front`. A scenario lists its
targets (default `headless`); a step whose verb its target lacks fails the row before ATL starts.
A scenario about the host's exact values (insets in dp, sizes, `-b`, 480 dpi) names one target.

## Format

Each module here defines `SCENARIOS`, a list of `Scenario`s built from `scenario.py`:

```python
from scenario import Scenario, Start, back, expect, minimize, restore, source

NAV = source("nav")   # ../headless/nav, built by the runner; third_party("x.apk") for a third-party one
SCENARIOS = [
    Scenario("main", Start(NAV, "dev/dine/nav/MainActivity"), lines=("nav: ", "host: "), steps=[
        expect("nav: A onCreate", "nav: A onStart"),
        minimize(),
        expect("nav: A onPause", "nav: A onStop", "host: task back host"),
    ]),
]
```

- A row is `<module>:<scenario>` (`nav:main`), one ATL process with its own `DINE_PREFIX`.
- `Start(apk, activity, dpi=None, back=False, env={}, vm_args=())`: `back` is `-b` (minimize
  before the start), `vm_args` go to ART as `-X` options.
- `lines` are the prefixes of the line classes `expect` sees; `viewtree: end` is always one of them.
  A line's log prefix (`I/nav     (1234): `) is dropped before it is compared.
- Steps:

| Step | Does |
|---|---|
| `back()`, `minimize()`, `restore()`, `insets(*dp)`, `size(w, h)`, `tap(text)`, `touch(action, pointer, x, y)` | sends the verb |
| `expect(*lines)` | the next lines of the classes are exactly these, in this order |
| `wait(pattern)` | reads on, past lines of any kind, to one that matches the regex |
| `logged(*patterns)` | each regex matches a line read so far; `{build}` stands for the build dir |
| `golden(file)` | reads on to the end of the next view-tree dump; its `viewtree:` lines equal `../headless/<file>` |

- A command that must do nothing is checked by the next command's lines coming first.
- After the last step every scenario sends `dump`: its `viewtree: end` must be the next line of the
  classes, so a checked line after the last expected one fails. ATL must still be running then;
  the runner kills it and fails the row on a fault anywhere in its output (a Java stack line,
  `UnsatisfiedLinkError`, `JNI DETECTED ERROR`, `Runtime aborting`, the uncaught handler).
- A line the cli host refused (`commands: …; not "<line>"`) fails the row at once.
- A wanted line waits 30 s; a row has 60 s, then it is graded `timeout`.

Each row's log, with the sent commands as `> <command>` lines, is in
`out/tests/interpreter/runs/<run>/<module>-<scenario>/log`.
