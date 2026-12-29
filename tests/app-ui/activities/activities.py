# SPDX-License-Identifier: MIT
"""The activities APK (apks/activities/). The headless rows check the cli host's exact values; `main-ios`
Dine's on the phone (px at 3x, its container and apps list lines)."""

import re

from scenario import (Scenario, Start, absent, activate, apart, back, check, ends, expect, insets, logged, minimize, restore, size,
                      source, tap, touch, wait)
from shared import A_FRAME, INSETS

# when a window hears its insets and its size isn't an activity callback's business: rows that are about them wait for them
LINES = (re.compile(r"^nav: (?!\w (?:insets|edges|size) )"), "host: ", "dialog: ", "window: ")
# below an activity that finishes in its own start, F may or may not have stopped before it comes back: AOSP stops it when the main thread is idle
UNSTOPPED = (re.compile(r"^nav: (?!\w (?:insets|edges|size) |F on(?:Stop|Restart|Start)$)"), *LINES[1:])
# two of C: the lower one's stop comes among the upper one's lines
CHAIN = (re.compile(r"^nav: (?!\w (?:insets|edges|size) |C onStop$)"), *LINES[1:])
# N below K: a new intent restarts it before it hears of it, which `clear-top-below` is about
BELOW = (re.compile(r"^nav: (?!\w (?:insets|edges|size) |N on(?:Restart|Start|Stop)$)"), *LINES[1:])
I = " ".join(map(str, INSETS))
LIST = 'dialog: show title="Nav list" items="Close","Odd ��\U0001f600��" cancelable'
STARTS = ("onCreate", "onStart", "onResume")
A_TO_B = ("nav: A onCreate", "nav: A onStart", A_FRAME, "nav: A onResume", "nav: A onPause", "nav: A onStop",
          "nav: B onCreate", "nav: B onStart", "window: frame none", "nav: B onResume", "window: frame #ff2196f3 light")
ODD = "Odd ��\U0001f600��"   # the list's second item


def start(activity: str, **kw) -> Start:
    return Start(source("activities"), f"dev/dine/activities/{activity}", **kw)


def own(*lines: str):
    """The next lines, each activity's in its order and the host's in theirs. The order between two activities is `order`'s:
    a row that is about something else doesn't rest on it."""
    return apart(r"^nav: \w+|^\w+:", *lines)


def starts(x: str) -> tuple[str, ...]:
    return tuple(f"nav: {x} {step}" for step in STARTS)


def resumes(x: str) -> tuple[str, ...]:
    return (f"nav: {x} onRestart", f"nav: {x} onStart", f"nav: {x} onResume")


def opens(x: str) -> tuple[str, ...]:
    return (f"nav: {x} onCreate", f"nav: {x} onStart", A_FRAME, f"nav: {x} onResume")


def answered_once(ctx) -> str | None:
    """The list's one answer is the one given: none came before it."""
    got = [m.string for m in ctx.matches(r"nav: list \d")]
    return None if len(got) == 1 else f"the list's answers: {got}, want the one given"


def went(*wanted: str):
    """A's and B's callbacks from the last of the first one on are exactly these."""
    def look(ctx) -> str | None:
        got = [line for line in ctx.lines if re.search("^nav: [AB] on", line)]
        got = got[max(i for i, line in enumerate(got) if line == wanted[0]):]
        return None if got == list(wanted) else f"got {got}, want {list(wanted)}"
    return check(look)


def stays_below(ctx) -> str | None:
    """F hasn't come back since it last paused."""
    last = max(i for i, line in enumerate(ctx.lines) if line == "nav: F onPause")
    return "F came back" if "nav: F onResume" in ctx.lines[last:] else None


SCENARIOS = [
    # Android's guide, "Coordinate activities": the one below stops once the one above has resumed; Back likewise.
    # An expected failure (:=bug-tracker::ATL-83=:)
    Scenario("order", start("MainActivity"), targets=("headless", "gtk", "ios"), steps=[
        wait("^nav: B onResume$", "^nav: A onStop$"),
        went("nav: A onCreate", "nav: A onStart", "nav: A onResume", "nav: A onPause",
             "nav: B onCreate", "nav: B onStart", "nav: B onResume", "nav: A onStop"),
        back(),
        wait("^nav: B onDestroy$"),
        went("nav: B onPause", *resumes("A"), "nav: B onStop", "nav: B onDestroy"),
    ]),
    # Back finishes B; Back on the task root A moves the task to the back, where Back does nothing;
    # restore and minimize move it again. A's list, shown while the task is in the back, appears only
    # on restore, closes and comes back with the task; Back cancels it. B's exclusion rect reaches the
    # host once the insets give the right edge a gesture strip (B's rects merge to 200-540, cut to 530
    # by the bottom strip and to the bottom-most 200 dp); A, which has none, clears it.
    Scenario("main", start("MainActivity"), lines=LINES, steps=[
        own(*A_TO_B),
        insets(*INSETS),
        own("host: exclusion left - right 330-530"),
        logged(f"^nav: B insets {I}$"),
        back(),
        own("nav: B onPause", "nav: B onStop", "nav: A onRestart", "nav: A onStart", A_FRAME,
               "host: exclusion left - right -", "nav: A onResume", "nav: B onDestroy"),
        back(),
        own("nav: A onPause", "nav: A onStop", "host: task back app"),
        back(),   # nothing while in the back
        restore(),
        own("nav: A onRestart", "nav: A onStart", "nav: A onResume", "host: task front host"),
        restore(),   # nothing while in front
        minimize(),   # A shows its list in onStop
        own("nav: A onPause", "nav: A onStop", "host: task back host"),
        restore(),
        own("nav: A onRestart", "nav: A onStart", "nav: A onResume", LIST,
               "host: task front host"),
        minimize(),
        own("nav: A onPause", "dialog: close", "nav: A onStop", "host: task back host"),
        restore(),
        own("nav: A onRestart", "nav: A onStart", "nav: A onResume", LIST,
               "host: task front host"),
        back(),   # the list takes it: its removal, then the cancel listener, as AOSP's cancel() sends it after dismiss
        expect("dialog: close", "nav: list canceled"),
        # the status bars and the IME, a 24 dp bar and a 200 dp keyboard; then the window's own size
        insets(*INSETS, 0, 24, 0, 0, 0, 0, 0, 200),
        wait(f"^nav: A insets {I}$", "^nav: A edges status 0 24 0 0 ime 0 0 0 200 shown$"),
        size(200, 300),
        wait("^nav: A size 200x300$"),
    ]),
    # 480 dpi: the insets reach B as 3 px a dp; B's rects, px, end at the 30 px bottom strip (200-510)
    # and come back as dp; the size's dp lay the window out in px, its right edge left of B's rects
    Scenario("main-480", start("MainActivity", dpi=480), lines=LINES, steps=[
        own(*A_TO_B),
        insets(*INSETS),
        own("host: exclusion left - right 67-170"),
        logged("^nav: B insets 60 30 60 30 0 30 0 30 0 0 0 30$"),
        size(200, 100),
        own("host: exclusion left - right -"),
        wait("^nav: B size 600x300$"),
    ]),
    # R starts S for a result from a tap. S sets a result twice and finishes: R gets the last one
    # once, as Android 10 hands it over, while still stopped. Back in S gives RESULT_CANCELED.
    Scenario("result", start("ResultActivity"), lines=LINES, steps=[
        own(*opens("R")),
        tap("ask"),
        own("nav: R onPause", "nav: R onStop", *starts("S")),
        tap("answer"),
        own("nav: S onPause", "nav: S onStop", "nav: R result 7 -1 yes", *resumes("R"), "nav: S onDestroy"),
        tap("ask"),
        own("nav: R onPause", "nav: R onStop", *starts("S")),
        back(),
        own("nav: S onPause", "nav: S onStop", "nav: R result 7 0 null", *resumes("R"), "nav: S onDestroy"),
    ]),
    # L asks from its own onCreate: its start goes on to onResume before S's begins
    Scenario("login", start("LoginActivity"), lines=LINES, steps=[
        own(*opens("L"), "nav: L onPause", "nav: L onStop", *starts("S")),
        tap("answer"),
        own("nav: S onPause", "nav: S onStop", "nav: L result 7 -1 yes", *resumes("L"), "nav: S onDestroy"),
    ]),
    # X finishes inside onCreate, then onStart, then onResume: it gets the callbacks that pair with the
    # ones it had, and F comes back each time
    Scenario("finish-root", start("FinishRootActivity"), lines=UNSTOPPED, steps=[
        own("nav: F onCreate", A_FRAME, "nav: F onResume"),
        tap("next"),
        own("nav: F onPause", "nav: X onCreate", "nav: X onDestroy", "nav: F onResume"),
        tap("next"),
        own("nav: F onPause", "nav: X onCreate", "nav: X onStart", "nav: X onStop", "nav: F onResume",
               "nav: X onDestroy"),
        tap("next"),
        own("nav: F onPause", "nav: X onCreate", "nav: X onStart",
               "nav: X onResume", "nav: X onPause", "nav: X onStop", "nav: F onResume", "nav: X onDestroy"),
        # a recreate inside onCreate: F stays below
        tap("next"),
        wait("^nav: X onDestroy$"),
        wait("^nav: X onCreate$"),
        wait("^nav: X onResume$"),
        check(stays_below),
        # a finish inside onNewIntent: no resume follows
        tap("again"),
        own("dialog: show title=\"X's\" cancelable", "nav: X onPause", "nav: X onNewIntent", "dialog: close",
               "nav: X onStop", "nav: F onResume", "nav: X onDestroy"),
        # Y starts E and finishes, both inside its onCreate: F stays stopped
        tap("next"),
        own("nav: F onPause", "nav: Y onCreate", "nav: Y onDestroy", "nav: E onCreate",
               "nav: E onStart", "nav: E onResume"),
        back(),
        own("nav: E onPause", "nav: E onStop", "nav: F onResume", "nav: E onDestroy"),
        # the same with its finish before the start
        tap("next"),
        own("nav: F onPause", "nav: Y onCreate", "nav: Y onDestroy", "nav: E onCreate",
               "nav: E onStart", "nav: E onResume"),
        back(),
        own("nav: E onPause", "nav: E onStop", "nav: F onResume", "nav: E onDestroy"),
        # a start and a finish while the views are attached; X's own callbacks: `finish-at-attach`
        tap("next"),
        wait("^nav: E onResume$"),
        check(stays_below),
        back(),
        wait("^nav: F onResume$"),
        # a recreate with a finish inside onDestroy; X's own callbacks: `finish-at-destroy`
        tap("next"),
        wait("^nav: X onResume$"),
        tap("again"),
        wait("^nav: F onResume$"),
    ]),
    # the decor is added after onResume, and its views attach in the first layout pass (ActivityThread.handleResumeActivity, 4296).
    # An expected failure (:=bug-tracker::ATL-529=:)
    Scenario("finish-at-attach", start("LeavingActivity"), lines=(re.compile("^nav: [XE] on"),), steps=[
        wait("^nav: W onResume$"),
        tap("to an attach"),
        own(*starts("X"), "nav: X onPause", "nav: X onStop", "nav: X onDestroy", *starts("E")),
    ]),
    # the relaunch goes on past a finish inside onDestroy (ActivityThread.handleRelaunchActivityInner, 5255): the new X starts, then
    # finishes. An expected failure (:=bug-tracker::ATL-524=:)
    Scenario("finish-at-destroy", start("LeavingActivity"), lines=(re.compile("^nav: X on"),), steps=[
        wait("^nav: W onResume$"),
        tap("to a destroy"),
        expect(*starts("X")),
        tap("again"),
        expect("nav: X onPause", "nav: X onStop", "nav: X onDestroy", *starts("X"), "nav: X onPause", "nav: X onStop", "nav: X onDestroy"),
    ]),
    # the second C starts Y and finishes, Y starts E and finishes: the first C, below, stays stopped until E goes
    Scenario("chain", start("ChainActivity"), lines=CHAIN, steps=[
        own(*opens("C")),
        tap("go"),
        own("nav: C onPause", "nav: C onCreate", "nav: C onStart",
               "nav: C onResume"),
        tap("go"),
        own("nav: C onPause", "nav: Y onCreate", "nav: Y onDestroy", "nav: C onDestroy",
               "nav: E onCreate", "nav: E onStart", "nav: E onResume"),
        back(),
        own("nav: E onPause", "nav: E onStop", *resumes("C"), "nav: E onDestroy"),
    ]),
    # the root W and then Y finish, each with a start of the next: the app goes on while a start waits
    Scenario("leave-finish-first", start("LeavingActivity"), lines=LINES, steps=[
        own(*opens("W")),
        tap("finish, start"),
        own("nav: W onPause", "nav: W onStop", "nav: W onDestroy", "nav: Y onCreate", "nav: Y onDestroy",
               "nav: E onCreate", "nav: E onStart",
               "nav: E onResume"),
    ]),
    Scenario("leave-start-first", start("LeavingActivity"), lines=LINES, steps=[
        own(*opens("W")),
        tap("start, finish"),
        own("nav: W onPause", "nav: W onStop", "nav: Y onCreate", "nav: Y onDestroy", "nav: W onDestroy",
               "nav: Y onCreate", "nav: Y onDestroy",
               "nav: E onCreate", "nav: E onStart",
               "nav: E onResume"),
    ]),
    # X recreates itself inside its onCreate: its relaunch waits as a start does
    Scenario("leave-recreate", start("LeavingActivity"), steps=[
        wait("^nav: W onResume$"),
        tap("to a recreate"),
        wait("^nav: X onDestroy$"),
        wait("^nav: X onCreate$"),
        wait("^nav: X onResume$"),
    ]),
    # Activity.recreate posts, and the start is one message: the first X comes to its onResume. An expected failure (:=bug-tracker::ATL-524=:)
    Scenario("recreate-in-create", start("LeavingActivity"), lines=(re.compile("^nav: X on"),), steps=[
        wait("^nav: W onResume$"),
        tap("to a recreate"),
        expect(*starts("X"), "nav: X onPause", "nav: X onStop", "nav: X onDestroy", *starts("X")),
    ]),
    # the chain's last one finishes too: the app ends
    Scenario("leave-to-nothing", start("LeavingActivity"), lines=LINES, steps=[
        own(*opens("W")),
        tap("to nothing"),
        own("nav: W onPause", "nav: W onStop", "nav: W onDestroy", "nav: Y onCreate", "nav: Y onDestroy",
               "nav: Z onCreate", "nav: Z onDestroy"),
        ends(0),
    ]),
    # W and E both keep the screen on: the host hears of no change between them
    Scenario("leave-keep-on", start("LeavingActivity"), lines=LINES, steps=[
        own(*opens("W")),
        tap("keep on"),
        own("host: keep screen on 1", "nav: W onPause", "nav: W onStop", "nav: W onDestroy", "nav: E onCreate", "nav: E onStart",
               "nav: E onResume"),
        back(),
        own("nav: E onPause", "nav: E onStop", "host: keep screen on 0", "host: task back app"),
    ]),
    # W, N, K: K brings N a new intent. N finishes on it: W comes back, but not when N started E before
    Scenario("clear-top", start("LeavingActivity"), lines=BELOW, steps=[
        own(*opens("W")),
        tap("route"),
        own("nav: W onPause", "nav: W onStop", "nav: N onCreate", "nav: N onResume"),
        tap("on"),
        own("nav: N onPause", *starts("K")),
        tap("return"),
        own("nav: K onPause", "nav: K onStop", "nav: N onNewIntent", *resumes("W"), "nav: K onDestroy",
               "nav: N onDestroy"),
        tap("route"),
        own("nav: W onPause", "nav: W onStop", "nav: N onCreate", "nav: N onResume"),
        tap("on"),
        own("nav: N onPause", *starts("K")),
        tap("return and start"),
        own("nav: K onPause", "nav: K onStop", "nav: N onNewIntent", "nav: K onDestroy",
               *starts("E"), "nav: N onDestroy"),
        back(),
        own("nav: E onPause", "nav: E onStop", *resumes("W"), "nav: E onDestroy"),
    ]),
    # N is stopped: it restarts, hears the intent, and finishes in it (NewIntentItem's ON_RESUME, TransactionExecutorHelper, 132).
    # An expected failure (:=bug-tracker::ATL-130=:)
    Scenario("clear-top-below", start("LeavingActivity"), lines=(re.compile("^nav: N on"),), steps=[
        wait("^nav: W onResume$"),
        tap("route"),
        expect(*starts("N")),
        tap("on"),
        expect("nav: N onPause", "nav: N onStop"),
        tap("return"),
        expect("nav: N onRestart", "nav: N onStart", "nav: N onNewIntent", "nav: N onStop", "nav: N onDestroy"),
    ]),
    # without FLAG_ACTIVITY_SINGLE_TOP a new N takes the place of the old one (Intent.FLAG_ACTIVITY_CLEAR_TOP). An expected failure
    # (:=bug-tracker::ATL-130=:)
    Scenario("clear-top-anew", start("LeavingActivity"), steps=[
        wait("^nav: W onResume$"),
        tap("route"),
        wait("^nav: N onResume$"),
        tap("on"),
        wait("^nav: K onResume$"),
        tap("return anew"),
        wait("^nav: N onCreate$"),
        wait("^nav: N onResume$"),
        absent("^nav: N onNewIntent$"),
    ]),
    # the app's first activity finishes inside its onCreate: the one it started runs on; without one the app ends
    Scenario("hop", start("HopActivity"), lines=LINES, steps=[
        own("nav: Y onCreate", "nav: Y onDestroy", *opens("E")),
        back(),
        own("nav: E onPause", "nav: E onStop", "host: task back app"),
    ]),
    Scenario("gone", start("GoneActivity"), lines=LINES, steps=[
        own("nav: Z onCreate", "nav: Z onDestroy"),
        ends(0),
    ]),
    # its process goes on without an activity; an expected failure (:=bug-tracker::ATL-487=:)
    Scenario("goes-on", start("GoesOnActivity"), targets=("headless", "gtk", "ios"), lines=(re.compile("^nav: G goes"),), steps=[
        expect("nav: G goes on"),
        ends(3),
    ]),
    # H, the only activity, finishes and then starts E: the app goes on although the stack was empty
    Scenario("handover", start("HandoverActivity"), lines=LINES, steps=[
        own(*opens("H")),
        tap("go"),
        own("nav: H onPause", "nav: H onStop", "nav: H onDestroy", "nav: E onCreate", "nav: E onStart", "nav: E onResume"),
    ]),
    # in the back, T starts E, which is only created until the task comes to the front; then E
    # finishes there, and the restore brings T back
    Scenario("back-start", start("BackStartActivity"), lines=LINES, steps=[
        own(*opens("T")),
        tap("arm"),
        own("nav: T armed"),
        minimize(),
        own("nav: T onPause", "nav: T onStop", "host: task back host", "nav: E onCreate"),
        restore(),
        own("nav: E onStart", "nav: E onResume", "host: task front host"),
        tap("arm"),
        own("nav: E armed"),
        minimize(),
        own("nav: E onPause", "nav: E onStop", "host: task back host", "nav: E onDestroy"),
        restore(),
        own(*resumes("T"), "host: task front host"),
    ]),
    # minimize before the start (-b): the first activity is only created until the task comes to the front
    Scenario("back-start-b", start("BackStartActivity", back=True), lines=LINES, steps=[
        own("host: task back host", "nav: T onCreate"),
        restore(),
        own("nav: T onStart", A_FRAME, "nav: T onResume", "host: task front host"),
        minimize(),
        own("nav: T onPause", "nav: T onStop", "host: task back host"),
    ]),
    # A gesture belongs to the window its DOWN went to, and no other window gets a part of it. P
    # starts Q from its DOWN: P is hidden, and a hidden window gets no input (AOSP's InputMonitor
    # skips it), so its gesture is canceled, and the MOVE and the UP that follow reach neither window.
    Scenario("touch-start", start("TouchStartActivity"), lines=LINES, steps=[
        own(*opens("P")),
        touch("down", 0, 100, 100),
        own("nav: P touch ACTION_DOWN", "nav: P onPause", "nav: P onStop", "nav: Q onCreate", "nav: Q onStart", "nav: Q onResume"),
        touch("move", 0, 100, 120),
        touch("up", 0, 100, 120),
        own("nav: P touch ACTION_CANCEL 100,100 1"),   # posted when Q showed, ahead of the MOVE, where the DOWN was
    ]),
    # V starts Q when a second finger lifts: V's CANCEL lists only the finger still down
    Scenario("touch-pointers", start("TouchPointersActivity"), lines=LINES, steps=[
        own(*opens("V")),
        touch("down", 0, 100, 100),
        touch("down", 1, 200, 100),
        touch("up", 1, 200, 100),
        own("nav: V touch ACTION_DOWN", "nav: V touch ACTION_POINTER_DOWN(1)", "nav: V touch ACTION_POINTER_UP(1)",
               "nav: V onPause", "nav: V onStop", "nav: Q onCreate", "nav: Q onStart",
               "nav: Q onResume"),
        touch("up", 0, 100, 100),
        own("nav: V touch ACTION_CANCEL 100,100 1"),
    ]),
    # U starts Q, which finishes on its DOWN: U comes back in front and gets nothing of that gesture,
    # and Q, whose decor is detached before its onDestroy, gets no CANCEL after it
    Scenario("touch-tap", start("TouchTapActivity"), lines=LINES, steps=[
        own(*opens("U")),
        tap("go"),
        own("nav: U touch ACTION_DOWN", "nav: U touch ACTION_UP", "nav: U onPause", "nav: U onStop", "nav: Q onCreate",
               "nav: Q onStart", "nav: Q onResume"),
        touch("down", 0, 100, 100),
        own("nav: Q touch ACTION_DOWN", "nav: Q onPause", "nav: Q onStop", *resumes("U"), "nav: Q onDestroy"),
        touch("up", 0, 100, 100),   # Q's window was hidden, then went: its posted CANCEL finds the decor detached
    ]),
    # px at 3x: 20 pt side strips, the home indicator at the bottom; B's two rects at its right edge make one span.
    # forbid: a cancel nobody gave
    Scenario("main-ios", start("MainActivity"), targets=("ios",), forbid=("nav: list canceled",), steps=[
        wait("nav: B onResume", "nav: container shown activities",
             r"nav: B insets 60 0 60 [1-9]\d* 0 0 0 [1-9]\d* 0 0 0 [1-9]\d*", "nav: exclusion left 0 right 1"),
        absent("nav: window size"),   # the start doesn't resize the window
        back(),
        wait("nav: B onDestroy", "nav: A onResume", "nav: exclusion left 0 right 0"),
        back(),   # on the task root
        wait("nav: A onStop", "nav: container dismissed back"),
        restore(),
        wait("nav: apps list shown", "nav: A onRestart", "nav: A onResume", "nav: container shown activities"),
        minimize(),
        wait("nav: A onStop"),
        # A showed its list in that onStop, while in the back: it waits for the front
        restore(),
        wait("nav: apps list shown", "nav: container shown activities", "dialog: presented"),
        minimize(),
        wait("nav: container dismissed home", "nav: A onStop"),
        restore(),
        wait("nav: apps list shown", "nav: container shown activities", "dialog: presented"),
        activate(ODD),
        wait("dialog: closed", "nav: list 1"),
        check(answered_once),
        # from the app: it goes to the back, the list shows in its place
        restore(),
        wait("nav: A onStop", "nav: container dismissed list", "nav: apps list shown", "nav: A onRestart",
             "nav: container shown activities"),
        minimize(),
        wait("nav: A onStop"),
    ]),
]
