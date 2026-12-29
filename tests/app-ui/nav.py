# SPDX-License-Identifier: MIT
"""The nav APK (apks/nav/). The headless rows check the cli host's exact values; the `-ios` rows
Dine's on the phone (px at 3x, its container and apps list lines)."""

from scenario import (Scenario, Start, absent, activate, back, check, ends, expect, insets, minimize, restore, size,
                      source, tap, touch, wait)

NAV = source("nav")
LINES = ("nav: ", "host: ", "dialog: ", "window: ")
A_FRAME = "window: frame #ff1a1b20"   # Theme.DeviceDefault's colorPrimaryDark
NONE = "0 0 0 0 0 0 0 0 0 0 0 0"
# dp = px at 160 dpi: 20 dp side strips, 10 dp top and bottom, mandatory top and bottom, a 10 dp
# navigation bar
INSETS = (20, 10, 20, 10, 0, 10, 0, 10, 0, 0, 0, 10)
I = " ".join(map(str, INSETS))
LIST = 'dialog: show title="Nav list" items="Close","Odd ��\U0001f600��" cancelable'
A_TO_B = ("nav: A onCreate", "nav: A onStart", A_FRAME, f"nav: A insets {NONE}", "nav: A onResume", "nav: A onPause",
          "nav: A onStop", "nav: B onCreate", "nav: B onStart", "window: frame none", f"nav: B insets {NONE}",
          "nav: B onResume", "window: frame #ff2196f3 light")
S_STARTS = ("nav: S onCreate", "nav: S onStart", f"nav: S insets {NONE}", "nav: S onResume")
STARTS = ("onCreate", "onStart", f"insets {NONE}", "onResume")
ODD = "Odd ��\U0001f600��"   # the list's second item


def start(activity: str, **kw) -> Start:
    return Start(NAV, f"dev/dine/nav/{activity}", **kw)


def resumes(x: str) -> tuple[str, ...]:
    return (f"nav: {x} onRestart", f"nav: {x} onStart", f"nav: {x} insets {NONE}", f"nav: {x} onResume")


def opens(x: str) -> tuple[str, ...]:
    return (f"nav: {x} onCreate", f"nav: {x} onStart", A_FRAME, f"nav: {x} insets {NONE}", f"nav: {x} onResume")


def answered_once(ctx) -> str | None:
    """The list's one answer is the one given: none came before it."""
    got = [m.string for m in ctx.matches(r"nav: list \d")]
    return None if len(got) == 1 else f"the list's answers: {got}, want the one given"


def insets_settle(ctx) -> str | None:
    """No dispatch in the last 500 ms: equal insets end androidx's re-requests."""
    if not (m := ctx.matches(r"nav: insets loop (\d+) then (\d+)")):
        return 'no "nav: insets loop" line'
    n1, n2 = int(m[-1][1]), int(m[-1][2])
    return None if n1 >= 1 and n2 == n1 else f"{n1} insets dispatches at 1000 ms, {n2} at 1500 ms"


def surface_fits(ctx) -> str | None:
    """The last size Dine told ATL is the one UIKit laid the app's surface out at."""
    last = []
    for pattern in (r"nav: window size (\d+x\d+)", r"nav: surface (\d+x\d+)"):
        if not (got := ctx.matches(pattern)):
            return f"no {pattern!r} line"
        last.append(got[-1][1])
    return None if last[0] == last[1] else f"the app's window is {last[0]}, its surface {last[1]}"


SCENARIOS = [
    # Back finishes B; Back on the task root A moves the task to the back, where Back does nothing;
    # restore and minimize move it again. A's list, shown while the task is in the back, appears only
    # on restore, closes and comes back with the task; Back cancels it. B's exclusion rect reaches the
    # host once the insets give the right edge a gesture strip (B's rects merge to 200-540, cut to 530
    # by the bottom strip and to the bottom-most 200 dp); A, which has none, clears it.
    Scenario("main", start("MainActivity"), lines=LINES, steps=[
        expect(*A_TO_B),
        insets(*INSETS),
        expect(f"nav: B insets {I}", "host: exclusion left - right 330-530"),
        back(),
        expect("nav: B onPause", "nav: B onStop", "nav: A onRestart", "nav: A onStart", A_FRAME,
               "host: exclusion left - right -", f"nav: A insets {I}", "nav: A onResume", "nav: B onDestroy"),
        back(),
        expect("nav: A onPause", "nav: A onStop", "host: task back app"),
        back(),   # nothing while in the back
        restore(),
        expect("nav: A onRestart", "nav: A onStart", f"nav: A insets {I}", "nav: A onResume", "host: task front host"),
        restore(),   # nothing while in front
        minimize(),   # A shows its list in onStop
        expect("nav: A onPause", "nav: A onStop", "host: task back host"),
        restore(),   # an activity's windows show once it's resumed, and hide once it's paused
        expect("nav: A onRestart", "nav: A onStart", f"nav: A insets {I}", "nav: A onResume", LIST,
               "host: task front host"),
        minimize(),
        expect("nav: A onPause", "dialog: close", "nav: A onStop", "host: task back host"),
        restore(),
        expect("nav: A onRestart", "nav: A onStart", f"nav: A insets {I}", "nav: A onResume", LIST,
               "host: task front host"),
        back(),   # the list takes it: its removal, then the cancel listener, as AOSP's cancel() sends it after dismiss
        expect("dialog: close", "nav: list canceled"),
        # the status bars and the IME, a 24 dp bar and a 200 dp keyboard; then the window's own size
        insets(*INSETS, 0, 24, 0, 0, 0, 0, 0, 200),
        expect(f"nav: A insets {I}", "nav: A edges status 0 24 0 0 ime 0 0 0 200 shown"),
        size(200, 300),
        expect(f"nav: A insets {I}", "nav: A edges status 0 24 0 0 ime 0 0 0 200 shown", "nav: A size 200x300"),
    ]),
    # the frame line has its flags and its views hear them; while the navigation bar hides, its inset
    # is 0; the status bar's reaches it, and the host's size lays it out again
    Scenario("immersive", start("ImmersiveActivity"), lines=LINES, steps=[
        expect("nav: I onCreate", "nav: I onStart", f"{A_FRAME} cover-top hide-navigation immersive",
               f"nav: I insets {NONE}", "nav: I onResume",
               "nav: I ui 5122"),   # LAYOUT_FULLSCREEN | HIDE_NAVIGATION | IMMERSIVE_STICKY
        insets(*INSETS, 0, 24, 0, 0, 0, 0, 0, 0),
        expect("nav: I insets 20 10 20 10 0 10 0 10 0 0 0 0", "nav: I edges status 0 24 0 0 ime 0 0 0 0 hidden"),
        size(960, 600),
        expect("nav: I insets 20 10 20 10 0 10 0 10 0 0 0 0", "nav: I edges status 0 24 0 0 ime 0 0 0 0 hidden",
               "nav: I size 960x600"),
    ]),
    # 480 dpi: the insets reach B as 3 px a dp; B's rects, px, end at the 30 px bottom strip (200-510)
    # and come back as dp; the size's dp lay the window out in px, its right edge left of B's rects
    Scenario("main-480", start("MainActivity", dpi=480), lines=LINES, steps=[
        expect(*A_TO_B),
        insets(*INSETS),
        expect("nav: B insets 60 30 60 30 0 30 0 30 0 0 0 30", "host: exclusion left - right 67-170"),
        size(200, 100),
        expect("nav: B insets 60 30 60 30 0 30 0 30 0 0 0 30", "host: exclusion left - right -", "nav: B size 600x300"),
    ]),
    # R starts S for a result from a tap. S sets a result twice and finishes: R gets the last one
    # once, as Android 10 hands it over, while still stopped. Back in S gives RESULT_CANCELED.
    Scenario("result", start("ResultActivity"), lines=LINES, steps=[
        expect(*opens("R")),
        tap("ask"),
        expect("nav: R onPause", "nav: R onStop", *S_STARTS),
        tap("answer"),
        expect("nav: S onPause", "nav: S onStop", "nav: R result 7 -1 yes", *resumes("R"), "nav: S onDestroy"),
        tap("ask"),
        expect("nav: R onPause", "nav: R onStop", *S_STARTS),
        back(),
        expect("nav: S onPause", "nav: S onStop", "nav: R result 7 0 null", *resumes("R"), "nav: S onDestroy"),
    ]),
    # L asks from its own onCreate: its start goes on to onResume before S's begins
    Scenario("login", start("LoginActivity"), lines=LINES, steps=[
        expect(*opens("L"), "nav: L onPause", "nav: L onStop", *S_STARTS),
        tap("answer"),
        expect("nav: S onPause", "nav: S onStop", "nav: L result 7 -1 yes", *resumes("L"), "nav: S onDestroy"),
    ]),
    # X finishes inside onCreate, then onStart, then onResume: it gets the callbacks that pair with the
    # ones it had, and F comes back each time
    Scenario("finish-root", start("FinishRootActivity"), lines=LINES, steps=[
        expect(*opens("F")),
        tap("next"),
        expect("nav: F onPause", "nav: F onStop", "nav: X onCreate", "nav: X onDestroy", *resumes("F")),
        tap("next"),
        expect("nav: F onPause", "nav: F onStop", "nav: X onCreate", "nav: X onStart", "nav: X onStop", *resumes("F"),
               "nav: X onDestroy"),
        tap("next"),
        expect("nav: F onPause", "nav: F onStop", "nav: X onCreate", "nav: X onStart", f"nav: X insets {NONE}",
               "nav: X onResume", "nav: X onPause", "nav: X onStop", *resumes("F"), "nav: X onDestroy"),
        # a recreate inside onCreate: F stays below
        tap("next"),
        expect("nav: F onPause", "nav: F onStop", "nav: X onCreate", "nav: X onDestroy", "nav: X onCreate",
               "nav: X onStart", f"nav: X insets {NONE}", "nav: X onResume"),
        # a finish inside onNewIntent: no resume follows, and X's dialog hides before its stop
        tap("again"),
        expect("dialog: show title=\"X's\" cancelable", "nav: X onPause", "nav: X onNewIntent", "dialog: close",
               "nav: X onStop", *resumes("F"), "nav: X onDestroy"),
        # a start and a finish while the views are attached: F stays stopped
        tap("next"),
        expect("nav: F onPause", "nav: F onStop", "nav: X onCreate", "nav: E onCreate", "nav: E onStart",
               f"nav: E insets {NONE}", "nav: E onResume", "nav: X onDestroy"),
        back(),
        expect("nav: E onPause", "nav: E onStop", *resumes("F"), "nav: E onDestroy"),
        # a recreate that a finish inside onDestroy ends: no new X starts
        tap("next"),
        expect("nav: F onPause", "nav: F onStop", "nav: X onCreate", "nav: X onStart", f"nav: X insets {NONE}",
               "nav: X onResume"),
        tap("again"),
        expect("nav: X onPause", "nav: X onStop", "nav: X onDestroy", *resumes("F")),
        # Y starts E and finishes, both inside its onCreate: F stays stopped
        tap("next"),
        expect("nav: F onPause", "nav: F onStop", "nav: Y onCreate", "nav: Y onDestroy", "nav: E onCreate",
               "nav: E onStart", f"nav: E insets {NONE}", "nav: E onResume"),
        back(),
        expect("nav: E onPause", "nav: E onStop", *resumes("F"), "nav: E onDestroy"),
        # the same with its finish before the start
        tap("next"),
        expect("nav: F onPause", "nav: F onStop", "nav: Y onCreate", "nav: Y onDestroy", "nav: E onCreate",
               "nav: E onStart", f"nav: E insets {NONE}", "nav: E onResume"),
        back(),
        expect("nav: E onPause", "nav: E onStop", *resumes("F"), "nav: E onDestroy"),
    ]),
    # the second C starts Y and finishes, Y starts E and finishes: the first C, below, stays stopped until E goes
    Scenario("chain", start("ChainActivity"), lines=LINES, steps=[
        expect(*opens("C")),
        tap("go"),
        expect("nav: C onPause", "nav: C onStop", "nav: C onCreate", "nav: C onStart", f"nav: C insets {NONE}",
               "nav: C onResume"),
        tap("go"),
        expect("nav: C onPause", "nav: C onStop", "nav: Y onCreate", "nav: Y onDestroy", "nav: C onDestroy",
               "nav: E onCreate", "nav: E onStart", f"nav: E insets {NONE}", "nav: E onResume"),
        back(),
        expect("nav: E onPause", "nav: E onStop", *resumes("C"), "nav: E onDestroy"),
    ]),
    # the root W and then Y finish, each with a start of the next: the app goes on while a start waits
    Scenario("leave-finish-first", start("LeavingActivity"), lines=LINES, steps=[
        expect(*opens("W")),
        tap("finish, start"),
        expect("nav: W onPause", "nav: W onStop", "nav: W onDestroy", "nav: Y onCreate", "nav: Y onDestroy",
               "nav: E onCreate", "nav: E onStart", f"nav: E insets {NONE}",
               "nav: E onResume"),
    ]),
    Scenario("leave-start-first", start("LeavingActivity"), lines=LINES, steps=[
        expect(*opens("W")),
        tap("start, finish"),
        expect("nav: W onPause", "nav: W onStop", "nav: Y onCreate", "nav: Y onDestroy", "nav: W onDestroy",
               "nav: Y onCreate", "nav: Y onDestroy",
               "nav: E onCreate", "nav: E onStart", f"nav: E insets {NONE}",
               "nav: E onResume"),
    ]),
    # X recreates itself inside its onCreate: its relaunch waits as a start does
    Scenario("leave-recreate", start("LeavingActivity"), lines=LINES, steps=[
        expect(*opens("W")),
        tap("to a recreate"),
        expect("nav: W onPause", "nav: W onStop", "nav: W onDestroy", "nav: X onCreate", "nav: X onDestroy",
               *(f"nav: X {x}" for x in STARTS)),
    ]),
    # the chain's last one finishes too: the app ends
    Scenario("leave-to-nothing", start("LeavingActivity"), lines=LINES, steps=[
        expect(*opens("W")),
        tap("to nothing"),
        expect("nav: W onPause", "nav: W onStop", "nav: W onDestroy", "nav: Y onCreate", "nav: Y onDestroy",
               "nav: Z onCreate", "nav: Z onDestroy"),
        ends(0),
    ]),
    # W and E both keep the screen on: the host hears of no change between them
    Scenario("leave-keep-on", start("LeavingActivity"), lines=LINES, steps=[
        expect(*opens("W")),
        tap("keep on"),
        expect("host: keep screen on 1", "nav: W onPause", "nav: W onStop", "nav: W onDestroy", "nav: E onCreate", "nav: E onStart", f"nav: E insets {NONE}",
               "nav: E onResume"),
        back(),
        expect("nav: E onPause", "nav: E onStop", "host: keep screen on 0", "host: task back app"),
    ]),
    # W, N, K: K brings N a new intent. N finishes on it: W comes back, but not when N started E before
    Scenario("clear-top", start("LeavingActivity"), lines=LINES, steps=[
        expect(*opens("W")),
        tap("route"),
        expect("nav: W onPause", "nav: W onStop", *(f"nav: N {x}" for x in STARTS)),
        tap("on"),
        expect("nav: N onPause", "nav: N onStop", *(f"nav: K {x}" for x in STARTS)),
        tap("return"),
        expect("nav: K onPause", "nav: K onStop", "nav: N onNewIntent", *resumes("W"), "nav: K onDestroy",
               "nav: N onDestroy"),
        tap("route"),
        expect("nav: W onPause", "nav: W onStop", *(f"nav: N {x}" for x in STARTS)),
        tap("on"),
        expect("nav: N onPause", "nav: N onStop", *(f"nav: K {x}" for x in STARTS)),
        tap("return and start"),
        expect("nav: K onPause", "nav: K onStop", "nav: N onNewIntent", "nav: K onDestroy",
               *(f"nav: E {x}" for x in STARTS), "nav: N onDestroy"),
        back(),
        expect("nav: E onPause", "nav: E onStop", *resumes("W"), "nav: E onDestroy"),
    ]),
    # the app's first activity finishes inside its onCreate: the one it started runs on; without one the app ends
    Scenario("hop", start("HopActivity"), lines=LINES, steps=[
        expect("nav: Y onCreate", "nav: Y onDestroy", *opens("E")),
        back(),
        expect("nav: E onPause", "nav: E onStop", "host: task back app"),
    ]),
    Scenario("gone", start("GoneActivity"), lines=LINES, steps=[
        expect("nav: Z onCreate", "nav: Z onDestroy"),
        ends(0),
    ]),
    # H, the only activity, finishes and then starts E: the app goes on although the stack was empty
    Scenario("handover", start("HandoverActivity"), lines=LINES, steps=[
        expect(*opens("H")),
        tap("go"),
        expect("nav: H onPause", "nav: H onStop", "nav: H onDestroy", "nav: E onCreate", "nav: E onStart",
               f"nav: E insets {NONE}", "nav: E onResume"),
    ]),
    # in the back, T starts E, which is only created until the task comes to the front; then E
    # finishes there, and the restore brings T back
    Scenario("back-start", start("BackStartActivity"), lines=LINES, steps=[
        expect(*opens("T")),
        tap("arm"),
        expect("nav: T armed"),
        minimize(),
        expect("nav: T onPause", "nav: T onStop", "host: task back host", "nav: E onCreate"),
        restore(),
        expect("nav: E onStart", f"nav: E insets {NONE}", "nav: E onResume", "host: task front host"),
        tap("arm"),
        expect("nav: E armed"),
        minimize(),
        expect("nav: E onPause", "nav: E onStop", "host: task back host", "nav: E onDestroy"),
        restore(),
        expect(*resumes("T"), "host: task front host"),
    ]),
    # minimize before the start (-b): the first activity is only created until the task comes to the front
    Scenario("back-start-b", start("BackStartActivity", back=True), lines=LINES, steps=[
        expect("host: task back host", "nav: T onCreate"),
        restore(),
        expect("nav: T onStart", A_FRAME, f"nav: T insets {NONE}", "nav: T onResume", "host: task front host"),
        minimize(),
        expect("nav: T onPause", "nav: T onStop", "host: task back host"),
    ]),
    # A gesture belongs to the window its DOWN went to, and no other window gets a part of it. P
    # starts Q from its DOWN: P is hidden, and a hidden window gets no input (AOSP's InputMonitor
    # skips it), so its gesture is canceled, and the MOVE and the UP that follow reach neither window.
    Scenario("touch-start", start("TouchStartActivity"), lines=LINES, steps=[
        expect(*opens("P")),
        touch("down", 0, 100, 100),
        expect("nav: P touch ACTION_DOWN", "nav: P onPause", "nav: P onStop", "nav: Q onCreate", "nav: Q onStart",
               f"nav: Q insets {NONE}", "nav: Q onResume"),
        touch("move", 0, 100, 120),
        touch("up", 0, 100, 120),
        expect("nav: P touch ACTION_CANCEL 100,100 1"),   # posted when Q showed, ahead of the MOVE, where the DOWN was
    ]),
    # V starts Q when a second finger lifts: V's CANCEL lists only the finger still down
    Scenario("touch-pointers", start("TouchPointersActivity"), lines=LINES, steps=[
        expect(*opens("V")),
        touch("down", 0, 100, 100),
        touch("down", 1, 200, 100),
        touch("up", 1, 200, 100),
        expect("nav: V touch ACTION_DOWN", "nav: V touch ACTION_POINTER_DOWN(1)", "nav: V touch ACTION_POINTER_UP(1)",
               "nav: V onPause", "nav: V onStop", "nav: Q onCreate", "nav: Q onStart", f"nav: Q insets {NONE}",
               "nav: Q onResume"),
        touch("up", 0, 100, 100),
        expect("nav: V touch ACTION_CANCEL 100,100 1"),
    ]),
    # U starts Q, which finishes on its DOWN: U comes back in front and gets nothing of that gesture,
    # and Q, whose decor is detached before its onDestroy, gets no CANCEL after it
    Scenario("touch-tap", start("TouchTapActivity"), lines=LINES, steps=[
        expect(*opens("U")),
        tap("go"),
        expect("nav: U touch ACTION_DOWN", "nav: U touch ACTION_UP", "nav: U onPause", "nav: U onStop", "nav: Q onCreate",
               "nav: Q onStart", f"nav: Q insets {NONE}", "nav: Q onResume"),
        touch("down", 0, 100, 100),
        expect("nav: Q touch ACTION_DOWN", "nav: Q onPause", "nav: Q onStop", *resumes("U"), "nav: Q onDestroy"),
        touch("up", 0, 100, 100),   # Q's window was hidden, then went: its posted CANCEL finds the decor detached
    ]),
    Scenario("insets-loop", start("InsetsLoopActivity"), steps=[
        ends(0),
        check(insets_settle),
    ]),

    # px at 3x: 20 pt side strips, the home indicator at the bottom; B's two rects at its right edge make one span.
    # forbid: a cancel nobody gave
    Scenario("main-ios", start("MainActivity"), targets=("ios",), forbid=("nav: list canceled",), steps=[
        wait("nav: B onResume", "nav: container shown nav",
             r"nav: B insets 60 0 60 [1-9]\d* 0 0 0 [1-9]\d* 0 0 0 [1-9]\d*", "nav: exclusion left 0 right 1"),
        absent("nav: window size"),   # the start doesn't resize the window
        back(),
        wait("nav: B onDestroy", "nav: A onResume", "nav: exclusion left 0 right 0"),
        back(),   # on the task root
        wait("nav: A onStop", "nav: container dismissed back"),
        restore(),
        wait("nav: apps list shown", "nav: A onRestart", "nav: A onResume", "nav: container shown nav"),
        minimize(),
        wait("nav: A onStop"),
        # A showed its list in that onStop, while in the back: it waits for the front
        restore(),
        wait("nav: apps list shown", "nav: container shown nav", "dialog: presented"),
        minimize(),
        wait("nav: container dismissed home", "nav: A onStop"),
        restore(),
        wait("nav: apps list shown", "nav: container shown nav", "dialog: presented"),
        activate(ODD),
        wait("dialog: closed", "nav: list 1"),
        check(answered_once),
        # from the app: it goes to the back, the list shows in its place
        restore(),
        wait("nav: A onStop", "nav: container dismissed list", "nav: apps list shown", "nav: A onRestart",
             "nav: container shown nav"),
        minimize(),
        wait("nav: A onStop"),
    ]),
    # ImmersiveActivity: the window grows under the status bar, the home indicator hides
    Scenario("immersive-ios", start("ImmersiveActivity"), targets=("ios",), steps=[
        wait("nav: I onResume", "nav: frame fullscreen false cover true hide navigation true immersive true",
             r"nav: window size \d+x\d+", r"nav: I edges status 0 [1-9]\d* 0 0 ime 0 0 0 0 hidden",
             r"nav: I size \d+x\d+"),
        minimize(),
        wait("nav: I onStop"),
        # in its second container the window moves back below the status bar: a new size
        restore(),
        wait("nav: apps list shown", "nav: I onResume", "nav: container shown nav"),
        activate("windowed"),
        wait("nav: frame fullscreen false cover false", r"nav: window size \d+x\d+"),
        minimize(),
        wait("nav: I onStop"),
        check(surface_fits),
    ]),
    Scenario("insets-loop-ios", start("InsetsLoopActivity"), targets=("ios",), steps=[
        wait(r"nav: insets loop \d+ then \d+", "nav: container dismissed exit"),
        ends(0),
        check(insets_settle),
    ]),
]
