# SPDX-License-Identifier: MIT
"""The crash APK (apks/crash/), with CheckJNI on: an activity per kind of failure (KINDS), which fails by itself after
its start and has a thread that only the app's end stops.

A kind's row alone is one app in its process. `beside-<kind>` has the watch APK in the same process: only the app that
fails ends, no thread of it stays, and the watch app answers. In `beside-back` it fails in the back, with a dialog
open. `twenty` is all kinds in a row in one process, then a further app starts."""

import re
from dataclasses import dataclass

from scenario import (APKS, Apk, Ends, Scenario, Start, absent, check, ends, fails, home, logged, on, only, renamed,
                      restore, source, start, tap, wait)

CRASH = source("crash")
WATCH = Start(source("watch"), "dev/dine/watch/MainActivity")
FAIL = source("fail")
BROKEN = Apk("broken", file=APKS / "broken.apk", bundled="dev/broken.apk")
CHECKJNI = r"^crash checkjni true$"
BOTH = ("headless-one", "ios")
STAYS = r"^atl: the thread .* is left over$"
HOOK_RAN = "^crash hook ran$"


def activity(name: str) -> str:
    return f"dev/dine/crash/{name}Activity"


def a01(message: str, thread: str | None = "main", trace: str | None = None) -> Ends:
    return fails("A01", rf"java\.lang\.IllegalStateException: {re.escape(message)}", thread, trace)


@dataclass(frozen=True)
class Kind:
    name: str
    activity: str   # its name without "Activity"
    end: Ends
    lines: tuple[str, ...] = ()
    alone: tuple[str, ...] = ()   # the targets of its row without another app
    beside: tuple[str, ...] = BOTH


ALONE = ("headless", "ios")
KINDS = [
    Kind("create", "Create", a01("crash in onCreate"), alone=ALONE),
    Kind("resume", "Resume", a01("crash in onResume"), alone=ALONE),
    Kind("post", "Post", a01("crash in a posted Runnable"), alone=ALONE),
    Kind("start", "Start", a01("crash in onCreate"), alone=ALONE),
    Kind("layout", "Layout", a01("crash in onLayout"), alone=ALONE),
    Kind("pause", "Pause", a01("crash in onPause"), alone=ALONE),
    Kind("destroy", "Destroy", a01("crash in onDestroy"), alone=ALONE),
    Kind("thread", "Thread", a01("crash in a thread", r"Thread-\d+"), alone=ALONE),
    Kind("handler", "Handler", a01("crash under a handler", None), ("^crash handled crash under a handler$",), alone=ALONE),
    Kind("throwing-handler", "ThrowingHandler",
         a01("crash under a throwing handler", None, "^error: the uncaught exception handler threw:$"),
         (r"IllegalStateException: crash in the handler$",), alone=("headless",)),
    Kind("hook", "Hook", a01("crash with a hook", None), ("^crash handled crash with a hook$",), alone=("headless",)),
    Kind("builtin-hook", "BuiltinHook", a01("crash with a hook, no handler"), alone=("headless",)),
    Kind("pool", "Pool", a01("crash in a pool", r"AsyncTask #\d+")),
    Kind("finalizer", "Finalizer",
         fails("A06", r"java\.util\.concurrent\.TimeoutException: .*\.finalize\(\) timed out after .*", "FinalizerWatchdogDaemon")),
    Kind("library", "Library", fails("A09", r"java\.lang\.UnsatisfiedLinkError: .*absent.*", "main")),
    # fail.py and ends.py have these on headless-one
    Kind("memory", "Memory", fails("A02", r"java\.lang\.OutOfMemoryError: Failed to allocate .*", "main"), beside=("ios",)),
    Kind("jni-error", "JniError",
         fails("A04", "JNI DETECTED ERROR IN APPLICATION: GetStringUTFChars received NULL jstring"), beside=("ios",)),
    Kind("references", "References",
         fails("A05", "JNI global reference table: more than 51200 entries of one app"), beside=("ios",)),
    Kind("own-exit", "OwnExit", fails("A03", r"java\.lang\.IllegalStateException: crash under an exiting handler", status=7),
         ("^crash handled crash under an exiting handler$",), beside=("ios",)),
]
# ATL prints these and goes on, where Android ends the app: :=MA3::T14=: moves them to KINDS
SURVIVING = [("measure", "Measure", "onMeasure"), ("draw", "Draw", "onDraw")]


def event(app: int, n: int) -> list:
    """The app has an event of the network, its n-th."""
    return [on(app, tap("net")), wait(f"^watch event {n} {'available' if n % 2 else 'lost'}$")]


def comes_back(events: int) -> list:
    """The watch app, app 1, is in front again and answers."""
    return [on(1, restore()), only("ios", wait("nav: container shown watch")), *answers(events)]


def answers(events: int) -> list:
    return [*event(1, events + 1), on(1, tap("left")), wait("^watch left none$")]


def finishes(status: int) -> list:
    return [on(1, tap("finish")), on(1, ends(0)), ends(status)]


def size_after(name: str):
    """The process's memory and threads, into the row's log."""
    def note(ctx) -> None:
        text = open(f"/proc/{ctx.session.atl.pid}/status").read()
        rss, threads = (re.search(rf"^{key}:\s*(\d+)", text, re.M)[1] for key in ("VmRSS", "Threads"))
        ctx.session.note(f"# after {name}: {rss} kB resident, {threads} threads")
    return only("headless-one", check(note))


def alone(kind: Kind) -> Scenario:
    return Scenario(kind.name, Start(CRASH, activity(kind.activity)), targets=kind.alone, forbid=(HOOK_RAN,),
                    steps=[kind.end, logged(CHECKJNI, *kind.lines)])


def beside(kind: Kind) -> Scenario:
    return Scenario(f"beside-{kind.name}", WATCH, targets=kind.beside, forbid=(HOOK_RAN, STAYS), steps=[
        wait("^watch ready$"), *event(1, 1), *home(1, kind.beside),
        start(CRASH, activity(kind.activity)), on(2, kind.end), logged(CHECKJNI, *kind.lines),
        *comes_back(1), *finishes(kind.end.status)])


def in_a_row() -> Scenario:
    steps = [wait("^watch ready$"), *event(1, 1), *home(1), size_after("the watch app's start")]
    for n, kind in enumerate(KINDS, 1):
        steps += [start(renamed(CRASH, n), activity(kind.activity)), on(n + 1, kind.end), size_after(kind.name)]
    last = len(KINDS) + 2
    return Scenario("twenty", WATCH, targets=BOTH, forbid=(HOOK_RAN, STAYS), timeout=300, steps=[
        *steps,
        start(BROKEN, "none/None"),
        on(last, fails("A10", r"java\.io\.IOException: base\.apk is no valid APK \(-101\)",
                       trace=r"^java\.io\.IOException: .* is no valid APK", status=1)),
        size_after("broken"),
        logged(*(line for kind in KINDS for line in kind.lines)),
        *comes_back(1), *home(1),
        start(FAIL, "dev/dine/fail/EndsActivity"), wait("^fail ready ends$"), on(last + 1, tap("alive")), wait("^fail alive$")])


SCENARIOS = [
    *(alone(kind) for kind in KINDS if kind.alone),
    *(Scenario(name, Start(CRASH, activity(short)), allow=(r"^\tat ",), steps=[
        ends(0),
        logged(CHECKJNI, f"IllegalStateException: crash in {where}$", r"^atl: app exception cleared:$", f"^crash survived {where} true$"),
    ]) for name, short, where in SURVIVING),
    *map(beside, KINDS),
    # its dialog is open, and the watch app is in front
    Scenario("beside-back", WATCH, targets=BOTH, forbid=(STAYS,), steps=[
        wait("^watch ready$"), *event(1, 1), *home(1),
        start(CRASH, activity("Back")), wait('dialog: (show title=|presented )"Crash test"'), *home(2),
        on(1, restore()), only("ios", wait("nav: container shown watch")),
        on(1, tap("go")), on(2, a01("crash in the back")), absent("nav: container dismissed exit"),
        *answers(1), *finishes(10)]),
    in_a_row(),
]
