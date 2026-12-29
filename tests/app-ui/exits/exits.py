# SPDX-License-Identifier: MIT
"""The end of one app beside another, by an exit: the exits APK (apks/exits/) exits with shutdown hooks that work, exit,
crash or hang, with its own crash handler, and while it holds a lock of shared code. The host hears that it ends before
its hooks run, and its exit status after them; its threads go, and the bystander APK answers all along."""

from scenario import (Ends, Scenario, Start, absent, activate, check, close, close_window, ends, fails, gone, in_order,
                      logged, minimize, on, restore, shows, source, start, tap, wait)
from shared import ENDS, LATE, WATCH

FAIL = Start(source("crashes-native"), "dev/dine/crashesnative/EndsActivity")
LATE_SHOWN = 'dialog: presented "Late test"'
ENDING = r"^atl: app 1 ending: dev\.dine\.exits$"
ENDED = r"^atl: app 1 ended: dev\.dine\.exits "
ATTACH = r"java\.lang\.RuntimeException: Unable to instantiate application dev\.dine\.exits\.StepApplication: "
ISE = r"java\.lang\.IllegalStateException: "
FAILS = fails("A01", f"{ISE}later", "main")   # "alert crash", "toast crash"
NO_HOOK = "^ends hook runs$"
WENT_ON = "^ends went on "


def steps_were(steps: tuple):
    return check(lambda ctx: None if [m[1] for m in ctx.matches("^ends at (.*)$")] == [*steps] else f"want its steps {steps}")


def held(step: str, before: tuple) -> Scenario:
    """The user closes the app while its start is at step: none of its code runs after that. The other app
    starts and ends as ever."""
    return Scenario(f"closed-{step}", (Start(source("exits"), "dev/dine/exits/MainActivity", env={"ATL_HOLD_START": step, "ENDS_AT": "none"}), WATCH),
                    targets=("headless-one",), forbid=("^ends ready$", "^commands: "), steps=[
        wait(f"^atl: start held at {step}$"), on(1, close()), wait("^watch ready$"), on(1, ends(0)), on(2, tap("net")),
        wait("^watch event 1 available$"), on(2, tap("finish")), on(2, ends(0)), ends(0), steps_were(before),
        *([absent(r"^atl: app 1 started: ")] if step in ("prepare", "bound") else [])])


INSTANTIATE = r"java\.lang\.RuntimeException: Unable to instantiate activity ComponentInfo\{dev\.dine\.exits/dev\.dine\.exits\.MainActivity\}: "


# an expected failure (:=bug-tracker::ATL-498=:)
PROVIDER = r"java\.lang\.RuntimeException: Unable to get provider dev\.dine\.exits\.StepProvider: "
# with or without Android's words before the app's exception (:=bug-tracker::ATL-496=:), which crash-words-application has
UNCHECKED = r"(?:java\.lang\.RuntimeException: Unable to .*: )?"


def ends_at(how: str, step: str, before: tuple) -> Scenario:
    """The app crashes or exits at step of its start; what comes after that step doesn't run."""
    around = {"attach": ATTACH, "constructor": INSTANTIATE, "provider": PROVIDER}.get(step, UNCHECKED)
    end = fails("A01", f"{around}{ISE}in {step}", "main") if how == "crash" else ends(3)
    return Scenario(f"{how}-{step}", (Start(source("exits"), "dev/dine/exits/MainActivity", env={"ENDS_AT": f"{how} {step}"}), WATCH),
                    targets=("headless-one",), forbid=("^ends ready$",), steps=[
        wait("^watch ready$"), on(1, end), on(2, tap("finish")), on(2, ends(0)), ends(end.status), steps_were((*before, step))])


# the text with its bold and its underlined part, without the link of the app's class
CLIP = r"^watch clip held styles 1 underlines 1 of 2$"


def garbage(how: str, end: Ends, command) -> Scenario:
    """The app ends in the middle of things: nothing of its run stays in the heap."""
    return Scenario(f"garbage-{how}", (ENDS, WATCH), targets=("headless-one",), forbid=(WENT_ON,), steps=[
        wait("^ends ready$", "^watch ready$"), on(1, tap("hold")), wait("^ends holds much$"), on(2, tap("clip")), wait(CLIP), on(1, command), on(1, end),
        on(2, tap("clip")), wait(CLIP), on(2, tap("garbage")), wait("^watch garbage: "), logged("^watch garbage: all of it$"), on(2, tap("finish")), on(2, ends(0)), ends(end.status)])


def reads_beside() -> Scenario:
    """An Intent's extra beside one whose class the reader lacks: Android 10 throws for the whole Bundle (BaseBundle.initializeFromParcelLocked),
    13 and newer give it. An expected failure (:=bug-tracker::ATL-491=:)."""
    return Scenario("clip-extras", (ENDS, WATCH), targets=("headless-one",), steps=[
        wait("^ends ready$", "^watch ready$"), on(1, tap("hold")), wait("^ends holds much$"), on(2, tap("clip")),
        wait("^watch clip beside (?:BadParcelableException|next to it)$"),
        on(1, tap("finish")), on(1, ends(0)), on(2, tap("finish")), on(2, ends(0)), ends(0)])


def on_phone(name: str, end: Ends, commands: list, *gone: str, forbid: tuple[str, ...] = ()) -> Scenario:
    """The app in front ends; the other one, in the back with an alert up, comes back with it."""
    return Scenario(name, LATE, targets=("ios",), forbid=(WENT_ON, *forbid), steps=[
        wait("nav: container shown dialogs", LATE_SHOWN), minimize(), wait("nav: container dismissed home"),
        start(ENDS.apk, ENDS.activity), wait("^ends ready$", "nav: container shown exits"), *commands,
        wait("^nav: app ending exits$", "nav: container dismissed exit", *gone, *([f"^window: open {end.failure.code} "] if end.failure else [])),
        on(2, end), *(close_window() if end.failure else []),
        on(1, restore()), wait("nav: container shown dialogs", LATE_SHOWN), on(1, shows("Yes")), on(1, activate("Yes")), wait("late done"),
        on(1, ends(0)), ends(end.status)])


STEPS = ("attach", "provider", "application", "constructor", "create", "resume")


def ends_beside(name: str, label: str | None, end: int | Ends, *patterns: str, first: str = ENDING, steps: list = (), then: list = (),
                **options) -> Scenario:
    """The button with this label (None: the user) ends the app so (int: ends with it), with first and these lines in order around its two; the other one
    answers after it."""
    end = ends(end) if isinstance(end, int) else end
    gone = [] if then is UNBLOCK else [on(2, tap("left")), wait("^watch left none$")]
    return Scenario(name, (ENDS, WATCH), targets=("headless-one",), forbid=(WENT_ON,), steps=[
        wait("^ends ready$", "^watch ready$"), on(2, tap("net")), wait("^watch event 1 available$"),
        on(1, tap(label) if label else close()), *steps, on(1, end), in_order(first, ENDING, *patterns, ENDED + str(end.status)),
        on(2, tap("net")), wait("^watch event 2 lost$"), *gone, *then,
        on(2, tap("finish")), on(2, ends(0)), ends(end.status)], **options)


UNBLOCK = [on(2, tap("unblock")), on(2, tap("left")), wait("^watch left none$")]
SHARED = [wait("^ends holds the key$"), on(2, tap("shared")), wait("^watch shared answered at once$")]


SCENARIOS = [
    ends_beside("exit", "exit", 3),
    ends_beside("exit-thread", "exit thread", 3),
    ends_beside("exit-hooks", "hooks", 3, "^ends hook two done$", "^ends hook one done$"),
    ends_beside("hook-exits", "hook exits", 3, "^ends hook runs$", r"^atl: another exit of dev\.dine\.exits, after its end$"),
    ends_beside("hook-crash", "hook crash", 3, "^ends hook runs$", r"^atl: another failure of dev\.dine\.exits, after its end$",
                "^ends hook done$", allow=(r"^\tat ", "^FATAL EXCEPTION: ")),
    ends_beside("hook-start", "hook start", 3, "^ends hook start hangs$", r"^atl: the end of dev\.dine\.exits: an exit hook hangs$"),
    ends_beside("hook-hangs", "hook hangs", 3, "^ends hook runs$", r"^atl: the end of dev\.dine\.exits: an exit hook hangs$"),
    # its hook takes 4 s, the shared lock is free at once
    ends_beside("exit-shared", "exit shared", 3, "^watch shared answered", "^ends hook done$", steps=SHARED),
    ends_beside("own-handler", "handler", fails("A03", f"{ISE}for the own handler", status=7), "^ends hook runs$", "^ends hook done$",
                first="^ends handles IllegalStateException$"),
    ends_beside("handler-shared", "handler shared", fails("A03", "the app's own crash handler ended it", status=7), "^ends text hangs$",
                first="^ends holds the key$", steps=SHARED),
    ends_beside("kill", "kill", 0, then=[absent(NO_HOOK)]),
    ends_beside("halt", "halt", 5, then=[absent(NO_HOOK)]),
    ends_beside("exit-pool", "exit pool", 3, first="^ends exits on ForkJoinPool"),
    ends_beside("interrupts", "interrupts", 3),
    *(held(step, ()) for step in ("prepare", "bound", "join", "looper")),
    held("application", STEPS[:3]),
    held("activity", STEPS[:4]),
    *(ends_at(how, step, STEPS[:i]) for how in ("crash", "exit") for i, step in enumerate(STEPS)),
    Scenario("crash-words-application", Start(source("exits"), "dev/dine/exits/MainActivity", env={"ENDS_AT": "crash application"}), steps=[
        fails("A01", rf"java\.lang\.RuntimeException: Unable to create application dev\.dine\.exits\.StepApplication: {ISE}in application", "main")]),
    ends_beside("closed", None, 0),
    # its shutdown hooks don't run
    ends_beside("closed-stuck", "main stuck", 0, r'^atl: the thread "main" of dev\.dine\.exits is left over$',
                steps=[wait("^atl: blocked$"), on(1, close()), wait(r'^atl: the thread "main" of dev\.dine\.exits is left over$')], then=UNBLOCK),
    ends_beside("native-read", "native read", 3, r'^atl: the thread "ends-native" of dev\.dine\.exits is left over$',
                steps=[wait("^atl: blocked$"), on(1, tap("exit"))], then=UNBLOCK),
    ends_beside("clean-up-hangs", "clean-up hangs", 3, r"^atl: the end of dev\.dine\.exits: atl-cleanup hangs$", then=[on(2, tap("unblock"))]),
    reads_beside(),
    garbage("finished", ends(0), tap("finish")),
    garbage("exited", ends(3), tap("exit")),
    garbage("failed", fails("A01", f"{ISE}with much held", "main"), tap("crash")),
    garbage("closed", ends(0), close()),
    on_phone("closed-ios", ends(0), [on(2, close())]),
    on_phone("hooks-ios", ends(3), [on(2, tap("hooks"))], "^ends hook two done$", "^ends hook one done$"),
    on_phone("hook-hangs-ios", ends(3), [on(2, tap("hook hangs"))], r"^atl: the end of dev\.dine\.exits: an exit hook hangs$"),
    on_phone("kill-ios", ends(0), [on(2, tap("kill"))], forbid=(NO_HOOK,)),
    on_phone("halt-ios", ends(5), [on(2, tap("halt"))], forbid=(NO_HOOK,)),
    on_phone("exit-pool-ios", ends(3), [on(2, tap("exit pool"))], "^ends exits on ForkJoinPool"),
    on_phone("alert-ends", FAILS, [on(2, tap("alert crash")), wait('^dialog: presented "Ends test"$')], "^dialog: gone with its app$"),
    on_phone("toast-ends", FAILS, [on(2, tap("toast crash")), wait('^toast: shown "ends toast"$')], "^toast: gone with its window$"),
    # ATLTestHooks' turns, which a test app takes and gives back in two calls
    Scenario("turns", (ENDS, WATCH), targets=("headless-one",), steps=[
        wait("^ends ready$", "^watch ready$"), on(2, tap("give")), on(1, tap("turns")), wait("^ends has all turns$"), on(2, tap("turns")),
        on(1, close()), wait("^atl: app 1 ended: dev\\.dine\\.exits 0$", "^watch has all turns$"), in_order("^ends has all turns$", ENDING, "^watch has all turns$"),
        on(2, tap("finish")), on(2, ends(0)), ends(0)]),
    # the process ends with the status of the first one that ended with another than 0
    Scenario("status", (ENDS, WATCH), targets=("headless-one",), forbid=(WENT_ON,), steps=[
        wait("^ends ready$", "^watch ready$"), on(1, tap("exit")), on(1, ends(3)), on(2, tap("exit")), on(2, ends(4)), ends(3)]),
    Scenario("status-other-order", (ENDS, WATCH), targets=("headless-one",), forbid=(WENT_ON,), steps=[
        wait("^ends ready$", "^watch ready$"), on(2, tap("exit")), on(2, ends(4)), on(1, tap("exit")), on(1, ends(3)), ends(4)]),
    Scenario("both", (ENDS, FAIL, WATCH), targets=("headless-one",), forbid=(WENT_ON,), steps=[
        wait("^ends ready$", "^fail ready ends$", "^watch ready$"), on(1, tap("interrupts")), on(2, tap("crash")), on(2, fails("A01", f"{ISE}on main", "main")), on(1, ends(3)),
        on(3, tap("left")), wait("^watch left none$"), on(3, tap("finish")), on(3, ends(0)), ends(10)]),
]
