# SPDX-License-Identifier: MIT
"""The status bar and the bars' insets, in the screen APK (apks/screen/): FLAG_FULLSCREEN on the
phone (Dine's frame lines), the window of ImmersiveActivity under the status bar with the navigation
bar hidden, and InsetsLoopActivity, which ends by itself."""

from scenario import (Scenario, Start, activate, check, ends, expect, insets, minimize, restore, shows, size, source,
                      wait)
from shared import A_FRAME, INSETS, NONE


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
    # FLAG_FULLSCREEN, cleared after 5 s
    Scenario("fullscreen", Start(source("screen"), "dev/dine/screen/FullscreenActivity"), targets=("ios",), steps=[
        wait("screen shown", "nav: frame fullscreen true"),
        shows("screen fullscreen"),
        wait("screen fullscreen off", "nav: frame fullscreen false"),
        shows("screen windowed"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
    # the frame line has its flags and its views hear them; while the navigation bar hides, its inset
    # is 0; the status bar's reaches it, and the host's size lays it out again
    Scenario("immersive", Start(source("screen"), "dev/dine/screen/ImmersiveActivity"), lines=("nav: ", "host: ", "dialog: ", "window: "), steps=[
        expect("nav: I onCreate", "nav: I onStart", f"{A_FRAME} cover-top hide-navigation immersive",
               f"nav: I insets {NONE}", "nav: I onResume",
               "nav: I ui 5122"),   # LAYOUT_FULLSCREEN | HIDE_NAVIGATION | IMMERSIVE_STICKY
        insets(*INSETS, 0, 24, 0, 0, 0, 0, 0, 0),
        expect("nav: I insets 20 10 20 10 0 10 0 10 0 0 0 0", "nav: I edges status 0 24 0 0 ime 0 0 0 0 hidden"),
        size(960, 600),
        expect("nav: I insets 20 10 20 10 0 10 0 10 0 0 0 0", "nav: I edges status 0 24 0 0 ime 0 0 0 0 hidden",
               "nav: I size 960x600"),
    ]),
    # ImmersiveActivity: the window grows under the status bar, the home indicator hides
    Scenario("immersive-ios", Start(source("screen"), "dev/dine/screen/ImmersiveActivity"), targets=("ios",), steps=[
        wait("nav: I onResume", "nav: frame fullscreen false cover true hide navigation true immersive true",
             r"nav: window size \d+x\d+", r"nav: I edges status 0 [1-9]\d* 0 0 ime 0 0 0 0 hidden",
             r"nav: I size \d+x\d+"),
        minimize(),
        wait("nav: I onStop"),
        # in its second container the window moves back below the status bar: a new size
        restore(),
        wait("nav: apps list shown", "nav: I onResume", "nav: container shown screen"),
        activate("windowed"),
        wait("nav: frame fullscreen false cover false", r"nav: window size \d+x\d+"),
        minimize(),
        wait("nav: I onStop"),
        check(surface_fits),
    ]),
    Scenario("insets-loop", Start(source("screen"), "dev/dine/screen/InsetsLoopActivity"), steps=[
        ends(0),
        check(insets_settle),
    ]),
    Scenario("insets-loop-ios", Start(source("screen"), "dev/dine/screen/InsetsLoopActivity"), targets=("ios",), steps=[
        wait(r"nav: insets loop \d+ then \d+", "nav: container dismissed exit"),
        ends(0),
        check(insets_settle),
    ]),
]
