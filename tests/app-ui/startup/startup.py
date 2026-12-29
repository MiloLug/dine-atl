# SPDX-License-Identifier: MIT
"""Apps that start while Dine or ATL isn't ready: before the VM is made, two at once, one whose APK
can't be loaded; and one that the user closes before the VM is there."""

import dataclasses
from pathlib import Path

from scenario import (Apk, Scenario, Start, absent, check, close, ends, fails, home, in_order, logged, minimize, on,
                      restore, start, tap, wait, window)
from shared import ENDS, LATE, LATE_SHOWN, TEXT, VM_READY, WATCH, fills, late_ends, still_filled

SECOND = r"^atl app start text\.apk$"   # artbridge's
CLOSED = "^nav: app ending exits$"


def same_size(ctx) -> str | None:
    """The screen the VM was made with is the app's window."""
    screen, window = ([(m[1], m[2]) for m in ctx.matches(rf"^nav: {what} (\d+)x(\d+)$")] for what in ("the VM's screen", "app window"))
    return None if len(screen) == 1 and screen == window else f"the VM's screen {screen}, the app's window {window}"


SCENARIOS = [
    # an APK that can't be loaded: its app alone ends, with 1
    Scenario("unreadable", (Start(Apk("not-an-apk", file=Path(__file__)), "none/None"), LATE), targets=("headless-one",),
             steps=[
        wait(LATE_SHOWN),
        on(1, fails("A10", r"java\.io\.IOException: base\.apk is no valid APK \(-101\)",
                    trace=r"^java\.io\.IOException: .* is no valid APK", status=1)),
        logged(r"^atl: app 1 ended: /.*/startup\.py 1$",
               r"^atl: app 2 started: dev\.dine\.dialogs$"),
        *late_ends(2, ("headless-one",)),
        ends(1),
    ]),
    Scenario("start-two", LATE, targets=("headless-one",), steps=[
        wait(LATE_SHOWN), start(TEXT.apk, TEXT.activity), start(WATCH.apk, WATCH.activity),
        wait("^atl: app 2 started: ", "^atl: app 3 started: ", "^text shown$", "^watch ready$"),
        *fills(2, ("headless-one",)), on(3, tap("net")), wait("^watch event 1 available$"), *late_ends(1, ("headless-one",)),
    ]),
    # started while the VM is made
    Scenario("tap-early", dataclasses.replace(TEXT, env={"DINE_HOLD_VM": "3"}), targets=("ios",), own_process=True, steps=[
        wait("nav: container shown text", "^text shown$"),
        # the VM's thread, the app's and UIKit's: before the VM is ready their lines have no order between them
        *(in_order(early, VM_READY, "^text shown$") for early in ("^atl vm held$", "^atl app start ", "nav: container shown text")),
        check(same_size), absent("nav: window size"),
        *fills(1, ("ios",)), *still_filled(1),
    ]),
    Scenario("two-early", dataclasses.replace(LATE, env={"DINE_HOLD_VM": "8"}), targets=("ios",), own_process=True, steps=[
        wait("nav: container shown dialogs"), minimize(), wait("nav: container dismissed home"),
        start(TEXT.apk, TEXT.activity), wait("nav: container shown text", "^text shown$"),
        in_order(r"^atl app start dialogs\.apk$", SECOND, VM_READY, "^text shown$"),
        *fills(2, ("ios",)), *home(2, ("ios",)), on(1, restore()), wait("nav: container shown dialogs", LATE_SHOWN), *late_ends(1, ("ios",)),
    ]),
    # the user closes the app while it waits for the VM; the hold outlasts the 4 s that Dine's first lines take to get here
    Scenario("closed-early", dataclasses.replace(ENDS, env={"DINE_HOLD_VM": "6", "ATL_HOLD_START": "prepare"}), targets=("ios",), own_process=True,
             forbid=("^atl: start held at prepare$",), steps=[
        wait("nav: container shown exits"), on(1, close()), wait("^nav: app ending exits$"), on(1, ends(0)), ends(0), in_order(CLOSED, VM_READY)]),
    Scenario("closed-early-next", dataclasses.replace(ENDS, env={"DINE_HOLD_VM": "6"}), targets=("ios",), own_process=True, forbid=("^ends ready$",), steps=[
        wait("nav: container shown exits"), on(1, close()), wait("^nav: app ending exits$", "nav: container dismissed exit"),
        start(WATCH.apk, WATCH.activity, "watch"), wait("^watch ready$"), in_order(CLOSED, VM_READY),
        on(1, ends(0)), on(2, tap("net")), wait("^watch event 1 available$"), on(2, tap("finish")), on(2, ends(0)), ends(0)]),
]
