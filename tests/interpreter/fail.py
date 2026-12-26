# SPDX-License-Identifier: MIT
"""C after a failure, with CheckJNI on (src/shared/test_fail.h): the fail APK (apks/fail/) starts, goes to a
second activity and back, goes Home, finishes, lays out, takes input, shows a dialog and uses natives over
memory, once per method or constructor C calls on the way, and that call fails: it throws, or the app ends
in it. C goes on as if Java had returned, and the app ends in order."""

from scenario import (FAILS, Scenario, Start, Sweep, answer, back, check, ends, fail, insets, key, logged, minimize, night, restore, size,
                      source, tap, text, touch, wait)

FAIL = source("fail")
MAIN = Start(FAIL, "dev/dine/fail/MainActivity")
READY = [wait("^fail ready main$")]
A = 29

PATHS = {   # path: (the steps before it, None: it is the start; its own; the calls it makes at least)
    "start": (None, [], 60),
    "next": (READY, [tap("next")], 60),
    "home": (READY, [minimize(), restore()], 25),
    "back": ([*READY, tap("next"), wait("^fail ready next$")], [back()], 30),
    "finish": (READY, [back()], 12),
    "layout": (READY, [size(500, 400), insets(*[0] * 9, 24, 0, 0), night(True), tap("relayout")], 20),
    "input": (READY, [touch("down", 0, 20, 20), touch("move", 0, 30, 30), touch("up", 0, 30, 30), key("down", A), key("up", A),
                      touch("down", 0, 20, 90), touch("up", 0, 20, 90), text("commit", "hi"), text("action")], 25),
    "dialog": (READY, [tap("dialog"), answer("OK"), tap("panel"), answer("OK")], 80),
    "data": (READY, [tap("data")], 15),
}

SCENARIOS = [
    *(Sweep(f"{name}-{kind}", MAIN, kind, before, path, at_least)
      for name, (before, path, at_least) in PATHS.items() for kind in FAILS),
    # armed for a call that never comes: the app's own exception, reported once
    Scenario("message", Start(FAIL, "dev/dine/fail/MessageActivity", env={"ATL_FAIL": "1000000 throw"}),
             targets=("headless-one",), allow=(r"^\tat ", "^atl: app failed: A01 "), steps=[
        wait("^atl: app failed: A01 dev.dine.fail: "),
        fail("end"),
        ends(0),
        logged("^atl: app 1 ended: dev.dine.fail 0$"),
        check(lambda ctx: None if len(ctx.matches("^atl: app failed: ")) == 1 else "want one report"),
    ]),
]
