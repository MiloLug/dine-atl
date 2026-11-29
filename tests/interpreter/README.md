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
| headless | `out/linux/build/dine-atl-headless`, driven through the cli host's `-c` (`tools/py/dine/headless.py`, which `tools/dine dbg --target headless` shares) | `linux-x86_64-headless` | `back`, `minimize`, `restore`, `insets`, `size`, `night`, `tap`, `touch`, `key`, `text`, `answer`, `dump` |

A scenario lists its targets (default `headless`); a step whose verb its target lacks fails the row
before ATL starts. A scenario about the host's exact values (insets in dp, sizes, `-b`, 480 dpi)
names one target.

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
- `lines` are the line classes `expect` and `seek` see: a prefix, or a compiled regex searched in
  the line; `viewtree: end` is always one of them. A line's log prefix (`I/nav     (1234): `) is
  dropped before it is compared.
- `Scenario(..., forbid=(), allow=(), serial=False)`: `forbid` adds regexes the whole log must not
  match; `allow` lets through the fault lines the row's checks need (crash's trace and handler);
  a `serial` row runs alone, after the others (timing bounds).
- A command argument or an expected line may be computed: a callable of the run's `Ctx` (`lines`
  read so far, their arrival `times`, `matches(regex)`, the last dump `tree`, named dumps `trees`).
  `at(text, cls, nth, dx, dy, tree)` is a view's centre in a dump (the last one, or the one named
  `tree`); a point fills two arguments of any verb.
- Steps:

| Step | Does |
|---|---|
| `back()`, `minimize()`, `restore()`, `insets(*dp)`, `size(w, h)`, `night(on)`, `tap(text)`, `answer(label)` | sends the verb |
| `touch(action, pointer, x, y)`, `key(action, code, meta, unicode)`, `text(op, *args)` | sends the input line; `text commit\|compose` escape a newline and a backslash |
| `expect(*lines)` | the next lines of the classes are exactly these, in this order; an item may be a compiled regex |
| `wait(pattern)` | reads on, past lines of any kind, to one that matches the regex |
| `seek(pattern)` | reads on to a line that matches; a line of the classes that doesn't fails |
| `logged(*patterns)` | each regex matches a line read so far; `{build}` stands for the build dir |
| `absent(*patterns)` | no line read so far matches any of them |
| `check(fn)` | `fn(ctx)` returns the problem, or None |
| `dump(golden, check, name)` | sends `dump` and reads it: parsed (`ctx.tree`, `ctx.trees[name]`), its `viewtree:` lines equal `../headless/<golden>`, `check` run on it; a line of the classes inside it fails |
| `tree(golden, check, name)` | the same for the next dump without sending one (the first layout's under `ATL_DUMP_VIEWTREE`); lines of the classes inside it are read past |
| `pause(s)` | reads on for `s` seconds; ATL must not end meanwhile |
| `ends(status)` | ATL ends by itself with this exit status; only `logged`, `absent` and `check` may follow |

- A command that must do nothing is checked by the next command's lines coming first.
- After the last step a scenario without `ends` sends `dump`: its `viewtree: end` must be the next
  line of the classes, so a checked line after the last expected one fails. ATL must still be
  running then; the runner kills it and fails the row on a fault anywhere in its output (a Java
  stack line, `UnsatisfiedLinkError`, `JNI DETECTED ERROR`, `Runtime aborting`, the uncaught
  handler, a `dump: busy` line: the dump waited 1 s for due Java messages).
- A line the cli host refused (`commands: …; not "<line>"`) fails the row at once.
- A wanted line waits 30 s; a row has 60 s, then it is graded `timeout`.

Each row's log, with the sent commands as `> <command>` lines, is in
`out/tests/interpreter/runs/<run>/<module>-<scenario>/log`.
