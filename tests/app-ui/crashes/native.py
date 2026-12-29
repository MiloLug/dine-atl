# SPDX-License-Identifier: MIT
"""C after a failure, with CheckJNI on (src/shared/test_fail.h): the crashes-native APK (apks/crashes-native/) starts, goes to a
second activity and back, goes Home, finishes, lays out, takes input, shows a dialog and uses natives over
memory, once per method or constructor C calls on the way, and that call fails: it throws, or the app ends
in it. C goes on as if Java had returned, and the app ends in order.

Then the ends themselves (EndsActivity), with the bystander APK beside it: whatever ends the app, a crash on one
of its threads or its device thread, an error of a native, a full heap, one report comes, all its threads
go, and the other app gets its network events before and after."""

from scenario import (FAILS, Ends, Scenario, Start, Sweep, absent, answer, back, check, close_window, ends, fails, insets, key, logged, minimize, night, on, restore,
                      size, source, tap, text, touch, wait, window)
from shared import WATCH

FAIL = source("crashes-native")
MAIN = Start(FAIL, "dev/dine/crashesnative/MainActivity")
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

ENDS = Start(FAIL, "dev/dine/crashesnative/EndsActivity")
FAILED = "^atl: app failed: "
JNI_ERROR = "JNI DETECTED ERROR IN APPLICATION: "
ISE = r"java\.lang\.IllegalStateException: "


DELIVERY = fails("A01", f"{ISE}in a delivery", "atl-device")
ON_MAIN = fails("A01", f"{ISE}on main", "main")
A_JNI_ERROR = fails("A04", f"{JNI_ERROR}GetStringUTFChars received NULL jstring")


def event(n: int) -> list:
    """The watch app gets the n-th change of the network."""
    return [on(2, tap("net")), wait(f"^watch event {n} {'available' if n % 2 else 'lost'}$")]


def beside(name: str, label: str, end: Ends, steps: list = (), then: list = (), events: int = 1, allow: tuple = (),
           start: Start = ENDS, before: list = ()) -> Scenario:
    """The button with this label, then steps, end the fail app; the watch app had this many network events by then."""
    return Scenario(f"native-{name}", (start, WATCH), targets=("headless-one",), allow=allow, steps=[
        wait("^fail ready ends$", "^watch ready$"), *event(1), *before, on(1, tap(label)), *steps, on(1, end),
        *event(events + 1), on(2, tap("left")), wait("^watch left none$"), *then, on(2, tap("finish")), on(2, ends(0)), ends(end.status)])


SCENARIOS = [
    *(Sweep(f"native-{name}-{kind}", MAIN, kind, before, path, at_least)
      for name, (before, path, at_least) in PATHS.items() for kind in FAILS),
    # what the report asks the exception for fails too
    Scenario("native-message", Start(FAIL, "dev/dine/crashesnative/MessageActivity"), steps=[fails("A01", r"dev\.dine\.crashesnative\.MessageActivity\$1")]),
    beside("device", "device", DELIVERY),
    Scenario("native-device-ios", (WATCH, ENDS), targets=("ios",), steps=[
        wait("^fail ready ends$"), logged("^watch ready$"), on(2, tap("device")), window("A01"), on(2, DELIVERY), *close_window(), on(1, restore()),
        wait("nav: container shown bystander"), on(1, tap("net")), wait("^watch event 1 available$"), on(1, tap("left")), wait("^watch left none$"),
        on(1, tap("finish")), on(1, ends(0)), ends(10),
    ]),
    beside("device-handler", "device handler", fails("A01", f"{ISE}in a delivery"), then=[
        logged("^fail handled on atl-device of the app true: in a delivery$"),
        check(lambda ctx: None if len(ctx.matches("^fail handled ")) == 1 else "want one call of the handler")]),
    # its device thread waits for the queue's lock for good
    beside("device-hung", "device hung", ON_MAIN, [wait("^fail holds the queue$"), *event(2), *event(3), on(1, tap("crash"))], events=3),
    # the end isn't recorded before the app's handler has decided
    beside("device-hung-handler", "hung handler", fails("A01", f"{ISE}on main"), [wait("^fail handler hangs$"), on(1, tap("crash"))]),
    # no app's end: what it allows is its own
    Scenario("native-outside", (ENDS, WATCH), targets=("headless-one",),
             allow=(r"^\tat ", "^FATAL EXCEPTION: ", f"{FAILED}D02 -: ", rf"^atl: D02 again, [248] times: {ISE}in a delivery$"), steps=[
        wait("^fail ready ends$", "^watch ready$"), *event(1), on(1, tap("outside")),
        wait("^atl: D02 again, 8 times: "), logged(f"{FAILED}D02 -: {ISE}in a delivery$"),
        check(lambda ctx: None if len(ctx.matches(FAILED)) == 1 else "want one report"),
        logged("^atl: D02 again, 2 times: ", "^atl: D02 again, 4 times: "),
        *event(2), on(1, tap("alive")), wait("^fail alive$"),
    ]),
    # C calls Java in a block that the stop waits for
    beside("held", "held", fails("A01", f"{ISE}beside a held lock", "fail-crasher"),
           then=[logged("^fail held call from C$", "^fail held block's end$"), absent("^fail held on$")]),
    beside("jni-error", "jni error", A_JNI_ERROR),
    beside("null-name", "null name", fails("A01", r"java\.lang\.NullPointerException: fileName", "main")),
    beside("references", "references", fails("A05", "JNI global reference table: more than 51200 entries of one app")),
    # it is told while the exception's text is made: the handler's own lines come after the report
    beside("jni-error-in-text", "error in text", A_JNI_ERROR, allow=(r"^\tat ", "^FATAL EXCEPTION: main$")),
    # only the thread that fills it holds the heap: the watch app has memory again once that has stopped, not
    # what the ended app's classes hold (:=multi-app::MA4=:)
    beside("full-heap", "full heap", fails("A02", r"java\.lang\.OutOfMemoryError: .*"), [wait("^watch memory again$")],
           before=[on(2, tap("memory"))], start=Start(FAIL, "dev/dine/crashesnative/EndsActivity", vm_args=("-Xmx64m",))),
    beside("loopers", "loopers", fails("A01", f"{ISE}beside loopers", "main"), then=[absent("^fail went on after its loop$")]),
    beside("finish-thread", "finish thread", ends(0)),
]
