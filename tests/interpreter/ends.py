# SPDX-License-Identifier: MIT
"""The end of one app beside another, by an exit: the ends APK (apks/ends/) exits with shutdown hooks that work, exit,
crash or hang, with its own crash handler, and while it holds a lock of shared code. The host hears that it ends before
its hooks run, and its exit status after them; its threads go, and the watch APK answers all along."""

import re

from scenario import Scenario, Start, absent, activate, check, close, ends, logged, minimize, on, restore, shows, source, start, tap, wait

ENDS = Start(source("ends"), "dev/dine/ends/MainActivity")
WATCH = Start(source("watch"), "dev/dine/watch/MainActivity")
FAIL = Start(source("fail"), "dev/dine/fail/EndsActivity")
LATE = Start(source("dialog"), "dev/dine/dialog/LateActivity")
LATE_SHOWN = 'dialog: presented "Late test"'
ENDING = r"^atl: app 1 ending: dev\.dine\.ends$"
ENDED = r"^atl: app 1 ended: dev\.dine\.ends "
FAILED = "^atl: app failed: "
WENT_ON = "^ends went on "


def in_order(*patterns: str):
    """The first line of each pattern comes after that of the one before it."""
    def look(ctx):
        at = -1
        for pattern in patterns:
            found = next((i for i, line in enumerate(ctx.lines) if re.search(pattern, line)), None)
            if found is None or found < at:
                return f"{pattern} {'is missing' if found is None else 'came too early'}"
            at = found
        return None
    return check(look)


def own_handler(texts: str) -> list:
    return [logged(f"{FAILED}A03 dev\\.dine\\.ends: {texts}"), check(lambda ctx: None if len(ctx.matches(FAILED)) == 1 else "want one report")]


def steps_were(steps: tuple):
    return check(lambda ctx: None if [m[1] for m in ctx.matches("^ends at (.*)$")] == [*steps] else f"want its steps {steps}")


def held(step: str, before: tuple) -> Scenario:
    """The user closes the app while its start is at step: none of its code runs after that. The other app
    starts and ends as ever."""
    return Scenario(f"closed-{step}", (Start(source("ends"), "dev/dine/ends/MainActivity", env={"ATL_HOLD_START": step, "ENDS_AT": "none"}), WATCH),
                    targets=("headless-one",), forbid=("^ends ready$", "^commands: "), steps=[
        wait(f"^atl: start held at {step}$"), on(1, close()), wait("^watch ready$"), on(1, ends(0)), on(2, tap("net")),
        wait("^watch event 1 available$"), absent(FAILED), on(2, tap("finish")), on(2, ends(0)), ends(0), steps_were(before),
        *([absent(r"^atl: app 1 started: ")] if step in ("prepare", "bound") else [])])


INSTANTIATE = r"java\.lang\.RuntimeException: Unable to instantiate activity ComponentInfo\{dev\.dine\.ends/dev\.dine\.ends\.MainActivity\}: "


def ends_at(how: str, step: str, before: tuple) -> Scenario:
    """The app crashes or exits at step of its start; what comes after that step doesn't run."""
    status = 10 if how == "crash" else 3
    return Scenario(f"{how}-{step}", (Start(source("ends"), "dev/dine/ends/MainActivity", env={"ENDS_AT": f"{how} {step}"}), WATCH),
                    targets=("headless-one",), allow=(r"^\tat ", "^FATAL EXCEPTION: ", FAILED) if how == "crash" else (),
                    forbid=("^ends ready$",), steps=[
        wait("^watch ready$"), on(1, ends(status)), on(2, tap("finish")), on(2, ends(0)), ends(status),
        steps_were((*before, step)),
        *([logged(rf"{FAILED}A01 dev\.dine\.ends: {INSTANTIATE if step == "constructor" else ""}java\.lang\.IllegalStateException: in {step}$")] if how == "crash" else [absent(FAILED)])])


# the text with its bold and its underlined part, without the link of the app's class; the intent without what only that app can read
CLIP = r"^watch clip held styles 1 underlines 1 of 2 extras Bundle\[\{\}\]$"


def garbage(how: str, status: int, end) -> Scenario:
    """The app ends in the middle of things: nothing of its run stays in the heap."""
    return Scenario(f"garbage-{how}", (ENDS, WATCH), targets=("headless-one",), forbid=(WENT_ON,),
                    allow=(r"^\tat ", "^FATAL EXCEPTION: ", FAILED) if how == "failed" else (), steps=[
        wait("^ends ready$", "^watch ready$"), on(1, tap("hold")), wait("^ends holds much$"), on(2, tap("clip")), wait(CLIP), on(1, end), on(1, ends(status)),
        on(2, tap("clip")), wait(CLIP), on(2, tap("garbage")), wait("^watch garbage: "), logged("^watch garbage: all of it$"), on(2, tap("finish")), on(2, ends(0)), ends(status)])


def on_phone(name: str, status: int, end: list, *gone: str) -> Scenario:
    """The app in front ends; the other one, in the back with an alert up, comes back with it."""
    allow = (r"^\tat ", "^FATAL EXCEPTION: ", FAILED) if status == 10 else ()
    return Scenario(name, LATE, targets=("ios",), allow=(*allow, r"^atl (app )?main returned "), steps=[
        wait("nav: container shown dialog", LATE_SHOWN), minimize(), wait("nav: container dismissed home"),
        start(ENDS.apk, ENDS.activity, "ends"), wait("^ends ready$", "nav: container shown ends"), *end,
        wait("^nav: app ending ends$", "nav: container dismissed exit", *gone), on(2, ends(status)),
        on(1, restore()), wait("nav: container shown dialog", LATE_SHOWN), on(1, shows("Yes")), on(1, activate("Yes")), wait("late done"),
        on(1, ends(0)), ends(status)])


STEPS = ("attach", "provider", "application", "constructor", "create", "resume")


def ends_beside(name: str, label: str | None, status: int, *patterns: str, first: str = ENDING, steps: list = (), then: list = (),
                **options) -> Scenario:
    """The button with this label (None: the user) ends the app with status, with first and these lines in order around its two; the other one
    answers after it."""
    options.setdefault("allow", ())
    gone = [] if then is UNBLOCK else [on(2, tap("left")), wait("^watch left none$")]
    if FAILED not in options["allow"]:
        then = [*then, absent(FAILED)]
    return Scenario(name, (ENDS, WATCH), targets=("headless-one",), forbid=(WENT_ON,), steps=[
        wait("^ends ready$", "^watch ready$"), on(2, tap("net")), wait("^watch event 1 available$"),
        on(1, tap(label) if label else close()), *steps, on(1, ends(status)), in_order(first, ENDING, *patterns, ENDED + str(status)),
        on(2, tap("net")), wait("^watch event 2 lost$"), *gone, *then,
        on(2, tap("finish")), on(2, ends(0)), ends(status)], **options)


UNBLOCK = [on(2, tap("unblock")), on(2, tap("left")), wait("^watch left none$")]
SHARED = [wait("^ends holds the key$"), on(2, tap("shared")), wait("^watch shared answered at once$")]

SCENARIOS = [
    ends_beside("exit", "exit", 3),
    ends_beside("exit-thread", "exit thread", 3),
    ends_beside("exit-hooks", "hooks", 3, "^ends hook two done$", "^ends hook one done$"),
    ends_beside("hook-exits", "hook exits", 3, "^ends hook runs$", r"^atl: another exit of dev\.dine\.ends, after its end$"),
    ends_beside("hook-crash", "hook crash", 3, "^ends hook runs$", r"^atl: another failure of dev\.dine\.ends, after its end$",
                "^ends hook done$", allow=(r"^\tat ", "^FATAL EXCEPTION: ")),
    ends_beside("hook-start", "hook start", 3, "^ends hook start hangs$", r"^atl: the end of dev\.dine\.ends: an exit hook hangs$"),
    ends_beside("hook-hangs", "hook hangs", 3, "^ends hook runs$", r"^atl: the end of dev\.dine\.ends: an exit hook hangs$"),
    # its hook takes 4 s, the shared lock is free at once
    ends_beside("exit-shared", "exit shared", 3, "^watch shared answered", "^ends hook done$", steps=SHARED),
    ends_beside("own-handler", "handler", 7, "^ends hook runs$", "^ends hook done$", first="^ends handles IllegalStateException$",
                allow=(FAILED,), then=own_handler(r"java\.lang\.IllegalStateException: for the own handler$")),
    ends_beside("handler-shared", "handler shared", 7, "^ends text hangs$", first="^ends holds the key$",
                steps=SHARED, allow=(FAILED,), then=own_handler("the app's own crash handler ended it$")),
    ends_beside("kill", "kill", 0, then=[absent("^ends hook runs$")]),
    ends_beside("interrupts", "interrupts", 3),
    *(held(step, ()) for step in ("prepare", "bound", "join", "looper")),
    held("application", STEPS[:3]), held("activity", STEPS[:4]),
    *(ends_at(how, step, STEPS[:i]) for how in ("crash", "exit") for i, step in enumerate(STEPS)
      if (how, step) != ("crash", "provider")),   # ATL prints that one and goes on
    ends_beside("closed", None, 0),
    # its shutdown hooks don't run
    ends_beside("closed-stuck", "main stuck", 0, r'^atl: the thread "main" of dev\.dine\.ends is left over$',
                steps=[wait("^atl: blocked$"), on(1, close()), wait(r'^atl: the thread "main" of dev\.dine\.ends is left over$')], then=UNBLOCK),
    ends_beside("native-read", "native read", 3, r'^atl: the thread "ends-native" of dev\.dine\.ends is left over$',
                steps=[wait("^atl: blocked$"), on(1, tap("exit"))], then=UNBLOCK),
    ends_beside("clean-up-hangs", "clean-up hangs", 3, r"^atl: the end of dev\.dine\.ends: atl-cleanup hangs$", then=[on(2, tap("unblock"))]),
    garbage("finished", 0, tap("finish")), garbage("exited", 3, tap("exit")), garbage("failed", 10, tap("crash")), garbage("closed", 0, close()),
    on_phone("closed-ios", 0, [on(2, close())]),
    on_phone("alert-ends", 10, [on(2, tap("alert crash")), wait('^dialog: presented "Ends test"$')], "^dialog: gone with its app$"),
    on_phone("toast-ends", 10, [on(2, tap("toast crash")), wait('^toast: shown "ends toast"$')], "^toast: gone with its window$"),
    # ATLTestHooks' turns, which a test app takes and gives back in two calls
    Scenario("turns", (ENDS, WATCH), targets=("headless-one",), steps=[
        wait("^ends ready$", "^watch ready$"), on(2, tap("give")), on(1, tap("turns")), wait("^ends has all turns$"), on(2, tap("turns")),
        on(1, close()), wait("^atl: app 1 ended: dev\\.dine\\.ends 0$", "^watch has all turns$"), in_order("^ends has all turns$", ENDING, "^watch has all turns$"),
        on(2, tap("finish")), on(2, ends(0)), ends(0)]),
    # the process ends with the status of the first one that ended with another than 0
    Scenario("status", (ENDS, WATCH), targets=("headless-one",), forbid=(WENT_ON,), steps=[
        wait("^ends ready$", "^watch ready$"), on(1, tap("exit")), on(1, ends(3)), on(2, tap("exit")), on(2, ends(4)), ends(3)]),
    Scenario("status-other-order", (ENDS, WATCH), targets=("headless-one",), forbid=(WENT_ON,), steps=[
        wait("^ends ready$", "^watch ready$"), on(2, tap("exit")), on(2, ends(4)), on(1, tap("exit")), on(1, ends(3)), ends(4)]),
    Scenario("both", (ENDS, FAIL, WATCH), targets=("headless-one",), forbid=(WENT_ON,), allow=(r"^\tat ", "^FATAL EXCEPTION: ", FAILED), steps=[
        wait("^ends ready$", "^fail ready ends$", "^watch ready$"), on(1, tap("interrupts")), on(2, tap("crash")), on(2, ends(10)), on(1, ends(3)),
        on(3, tap("left")), wait("^watch left none$"), on(3, tap("finish")), on(3, ends(0)), ends(10)]),
]
