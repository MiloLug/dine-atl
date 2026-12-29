# SPDX-License-Identifier: MIT
"""Apps that hang, beside one that goes on: the hangs APK (apks/hangs/) has its main thread stuck in the handler of one
kind of input, in its start or in a deadlock, until the bystander APK releases it or the user closes it. The host hears of
it once per limit and hears when it answers again; a VM that lets no thread go on is no app's fault (D01).

On the phone the app is alone; Dine's question and the app that goes on beside it are dine-ui's. `way-*-ios` is one row for each of UIKit's ways
to hand an input to the app: each posts it by itself (`atl_input_post`), and an input posted any other way is never watched, so its
hang would be nobody's. Back, a menu's pick and the return to the front are posted by code that headless-one shares.

The limits are short (LIMITS). `happened` is every line of the watch in the row, in order."""

import dataclasses
import re

from scenario import (Ends, Scenario, Start, Wait, activate, answer, at, back, check, close, drag, dump, fails, freeze, go_on_waiting, insert, key,
                      minimize, night, on, pause, press, restore, shows, source, tap, text, touch, wait)

INPUT_S, START_S = 2, 10   # Dine's own are longer (watchdog.c); a start may be the VM's too
START_IOS_S = 5   # the VM is up already
WATCH = Start(source("bystander"), "dev/dine/bystander/MainActivity", env={"ATL_WATCH_LIMITS": f"{INPUT_S * 1000},{START_S * 1000}"})
ONE = ("headless-one",)
OF = r"dev\.dine\.hangs"
HUNG = rf"^atl: hung: {OF} input$"
HUNG_START = rf"^atl: hung: {OF} start$"
ANSWERS = rf"^atl: answers: {OF}$"
STUCK = r"^atl: app failed: D01 -: the VM hasn't answered for \d+ s$"
VM_ANSWERS = "^atl: vm answers$"
A07 = fails("A07", rf"no answer to an input for {INPUT_S} s")
A08 = fails("A08", rf"the start didn't finish in {START_S} s")
KEYCODE_A = 29
ASKS = [wait(HUNG)]
ASKS_START = [wait(HUNG_START)]


def happened(*lines: str):
    """These lines of the watch came, in this order, and no other one."""
    def look(ctx) -> str | None:
        got = [line for line in ctx.lines if re.search(r"^atl: (hung: |answers: |vm answers|app failed: D01)", line)]
        if len(got) == len(lines) and all(map(re.search, lines, got)):
            return None
        return f"the watch said {got}, want {list(lines)}"
    return check(look)


def not_before(event: str, seconds: float, since: str):
    """The last line of event came at least that long after the last one of since."""
    def look(ctx) -> str | None:
        a, b = (max(t for line, t in zip(ctx.lines, ctx.times) if re.search(p, line)) for p in (since, event))
        return None if b - a >= seconds else f"{event} came {b - a:.1f} s after {since}, want {seconds} s"
    return check(look)


def report(code: str, *patterns: str):
    """The last report is of that code and has a line for each pattern."""
    def look(ctx) -> str | None:
        lines = ctx.session.reports()[-1].splitlines()
        missing = [p for p in (f"^code: {code}$", *patterns) if not any(re.search(p, line) for line in lines)]
        return f"the report has no {missing}:\n" + "\n".join(lines) if missing else None
    return check(look)


def watch_answers(n: int) -> list:
    """App 1 runs Java meanwhile: its n-th event of the network."""
    return [on(1, tap("net")), wait(f"^watch event {n} {'available' if n % 2 else 'lost'}$")]


RELEASE = [on(1, tap("release"))]


def row(name: str, activity: str, steps: list, *lines: str, end: Ends | None = None, then: list = (), env: dict | None = None, ready: str = "^hang ready$",
        **options) -> Scenario:
    """The hangs APK's activity, app 2, beside the watch app; end: the user's Close ends it so, `then` after that."""
    closed = [] if end is None else [on(2, close()), on(2, end)]
    return Scenario(name, (dataclasses.replace(WATCH, env={**WATCH.env, **(env or {})}), Start(source("hangs"), f"dev/dine/hangs/{activity}")),
                    targets=ONE, allow=(HUNG, HUNG_START, STUCK), steps=[wait(*([ready] if ready else [])), *steps, *closed, *then, happened(*lines)], **options)


def way(name: str, activity: str, steps: list, where: str, **options) -> Scenario:
    """One input of its kind, whose handler hangs."""
    sends = [step if isinstance(step, Wait) else on(2, step) for step in steps]
    return row(f"way-{name}", activity, [*sends, wait(f"^hang in {where}$"), *ASKS, *watch_answers(1)], HUNG, end=A07, **options)


def on_phone(name: str, activity: str, steps: list, where: str, hung: str = HUNG, end: Ends = A07) -> Scenario:
    return Scenario(f"{name}-ios", Start(source("hangs"), f"dev/dine/hangs/{activity}", env={"ATL_WATCH_LIMITS": f"{INPUT_S * 1000},{START_IOS_S * 1000}"}), targets=("ios",), allow=(hung,), steps=[
        *steps, wait(f"^hang in {where}$"), wait(hung), on(1, close()), end, happened(hung)])


def field(n: int) -> list:
    return [dump(), text("tap", at(cls="android.widget.EditText", nth=n))]


STACK = report("A07", "^thread: main$", r"^main \(", r"^\tat dev\.dine\.hangs\.Hang\.here\(")
HANGS = [on(2, tap("hang")), wait("^hang in a click$")]
SHOWN = wait("^hang ready$", "nav: container shown hangs")
LISTENS = 1.5 * INPUT_S   # s of quiet that show that no event comes

SCENARIOS = [
    # one tap: the question, Wait, a second one a full limit later, Close
    row("click", "MainActivity", [*HANGS, *ASKS, *watch_answers(1), on(2, go_on_waiting()), *watch_answers(2), *ASKS],
        HUNG, HUNG, end=A07),
    row("click-released", "MainActivity", [*HANGS, *ASKS, *RELEASE, wait("^hang went on$", ANSWERS), on(2, tap("slow")), wait("^hang was slow$")],
        HUNG, ANSWERS),
    row("click-report", "MainActivity", [*HANGS, *ASKS], HUNG, end=A07, then=[STACK]),
    row("deadlock", "MainActivity", [on(2, tap("deadlock")), wait("^hang waits for the other lock$"), *ASKS, *watch_answers(1), on(2, close()), on(2, A07),
                                     report("A07", r"^main \(BLOCKED\)$", r"^hang-other \(BLOCKED\)$", r"^\tat dev\.dine\.hangs\.MainActivity\.lockBoth\(")], HUNG),
    row("start", "CreateActivity", [wait("^hang in onCreate$"), *ASKS_START, *watch_answers(1)], HUNG_START, end=A08, ready=""),
    *(row(name, activity, [wait("^hang in onCreate$"), *ASKS_START, *watch_answers(1)], HUNG_START, end=A08, ready="")
      for name, activity in (("start-second", "SplashActivity"), ("start-second-finished", "FinishedSplashActivity"))),
    way("touch", "TouchActivity", [touch("down", 0, 20, 20)], "onTouchEvent"),
    way("key", "KeyActivity", [key("down", KEYCODE_A)], "onKeyDown"),
    way("back", "BackActivity", [back()], "onBackPressed"),
    way("text", "TextActivity", [*field(0), text("commit", "x")], "a text watcher"),
    way("action", "TextActivity", [*field(1), text("action")], "an editor action"),
    way("scroll", "ScrollActivity", [touch("down", 0, 100, 300), touch("move", 0, 100, 200), touch("move", 0, 100, 100)], "a scroll listener"),
    way("dialog", "DialogActivity", [answer("Yes")], "a dialog button"),
    way("menu", "MenuActivity", [], "a menu item", env={"ATL_DIALOG_ANSWERS": "Copy"}),
    way("pick", "PickActivity", [], "onActivityResult"),
    way("permission", "PermissionActivity", [answer("Allow")], "onRequestPermissionsResult", ready='^dialog: show title="Allow hangs '),
    on_phone("way-touch", "TouchActivity", [SHOWN, drag((195, 400), (195, 420), 100)], "onTouchEvent"),
    on_phone("way-key", "KeyActivity", [SHOWN, press("a")], "onKeyDown"),
    on_phone("way-text", "TextActivity", [SHOWN, insert("text", "x")], "a text watcher"),
    on_phone("way-action", "TextActivity", [SHOWN, tap("action"), wait("^hang field focused$"), press("return")], "an editor action"),
    on_phone("way-scroll", "ScrollActivity", [SHOWN, drag((195, 600), (195, 300), 300)], "a scroll listener"),
    on_phone("way-dialog", "DialogActivity", [shows("Yes"), activate("Yes")], "a dialog button"),
    # a touch that a text view of UIKit's takes, beside a popup that hears of it; a tap would tell the app of a click too
    on_phone("way-outside", "OutsideActivity", [SHOWN, shows("popup"), drag((195, 445), (235, 445), 100)], "a touch outside"),
    on_phone("way-activate", "MainActivity", [SHOWN, activate("hang")], "a click"),
    on_phone("start", "CreateActivity", [], "onCreate", HUNG_START, fails("A08", rf"the start didn't finish in {START_IOS_S} s")),
    row("way-front", "ReturnActivity", [on(2, minimize()), wait("- onStop - yay!"), on(2, restore()), wait("^hang in onRestart$"), *ASKS, *watch_answers(1)],
        HUNG, end=A07),
    # the VM is held for 9 s, then the app alone hangs
    *(row(name, "MainActivity", [on(2, tap(label)), wait(STUCK), wait(VM_ANSWERS), *ASKS, report(
        "D01", "^dev.dine.hangs: running, on screen$", "^dev.dine.bystander: running, on screen$", "^atl-pulse$", r"^The VM answered again after \d+ s: the apps went on\.$")],
        STUCK, VM_ANSWERS, HUNG, end=A07, serial=True)
      for name, label in (("vm-collection", "hold collection"), ("vm-pause", "hold pause"))),
    row("vm-while-hung", "MainActivity", [on(2, tap("hang, hold")), *ASKS, wait(STUCK), wait(VM_ANSWERS), report("D01", "^dev.dine.hangs: running, on screen, hung$")],
        HUNG, STUCK, VM_ANSWERS, end=A07, serial=True),
    row("crash", "MainActivity", [on(2, tap("hang, crash")), *ASKS, on(2, fails("A01", "java.lang.IllegalStateException: crash beside a hang", "hang-crashes")),
                                  *watch_answers(1)], HUNG),
    row("home", "MainActivity", [*HANGS, *ASKS, on(2, minimize()), wait(ANSWERS), pause(LISTENS), happened(HUNG, ANSWERS), on(2, restore()), *ASKS],
        HUNG, ANSWERS, HUNG, end=A07, serial=True),
    row("back-hung", "MainActivity", [on(2, tap("hang in the back")), wait("^hang later$"), on(2, minimize()), wait("^hang in the back$"), on(2, key("down", KEYCODE_A)), pause(LISTENS), happened(),
                                      on(2, restore()), *ASKS], HUNG, end=A07, serial=True),
    row("home-front", "StopActivity", [on(2, minimize()), wait("^hang in onStop$"), on(2, night(True)), on(2, restore()), *RELEASE, wait("^hang in a new configuration$"), *ASKS], HUNG, end=A07),
    # slow, not hung: one handler, a queue of touches and one of keys, all longer than the limit
    row("slow", "MainActivity", [on(2, tap("slow")), wait("^hang was slow$"), pause(LISTENS), happened(), *HANGS, *ASKS], HUNG, end=A07, serial=True),
    row("slow-touches", "MainActivity", [on(2, dump()), on(2, touch("down", 0, at(cls="dev.dine.hangs.MainActivity$1"))),
                                         *(on(2, touch("move", 0, at(cls="dev.dine.hangs.MainActivity$1", dx=i))) for i in range(1, 20)),
                                         on(2, touch("up", 0, at(cls="dev.dine.hangs.MainActivity$1"))), wait("^hang touch 1$"), happened(), *HANGS, *ASKS],
        HUNG, end=A07, serial=True),
    row("slow-keys", "MainActivity", [*(on(2, key("down", KEYCODE_A + i)) for i in range(20)), wait(f"^hang key {KEYCODE_A + 19}$"), happened(), *HANGS, *ASKS],
        HUNG, end=A07, serial=True),
    row("frozen", "MainActivity", [*HANGS, freeze(1.5 * INPUT_S), on(1, tap("net")), wait("^watch event 1 available$"), *ASKS,
                                   not_before(HUNG, INPUT_S - 0.6, "^watch event 1 ")], HUNG, end=A07, serial=True),
]
