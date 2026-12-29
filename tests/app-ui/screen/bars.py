# SPDX-License-Identifier: MIT
"""The status bar and the bars' insets, in the screen APK (apks/screen/): FLAG_FULLSCREEN on the
phone, the window of ImmersiveActivity under the status bar with the navigation bar hidden, and the edges
that EdgesActivity and its dialog keep from Dine's gestures."""

import re

from scenario import (Scenario, Start, absent, check, expect, insets, keep, minimize, pause, screen, shows, size, source, tap,
                      wait)
from shared import A_FRAME, INSETS, away_and_back, swipe

IN_WINDOW, IN_DIALOG, BELOW = 320, 550, 700   # points: heights in the areas that EdgesActivity and its dialog keep, and in none
DRAGGED = r"edges {} drag -[34]\d\d$"   # px, of the finger's 139 points


def start(activity: str) -> Start:
    return Start(source("screen"), f"dev/dine/screen/{activity}")


def place(label: str):
    """The middle of that element's height, in points; the last reply is an `ls`."""
    def middle(ctx) -> float:
        return next(f[1] + f[3] / 2 for (_, l), f in zip(ctx.reply["labels"], ctx.reply["frames"]) if l == label)
    return middle


def moved(ctx, label: str, by: float) -> str | None:
    down = place(label)(ctx) - ctx.kept["place"]
    return None if abs(down - by) <= 1 else f"{label!r} moved by {down} points, want {by}"


def status_bar(ctx) -> float:
    return int(ctx.matches(r"nav: I edges status 0 (\d+)")[0][1]) / 3


def surface_fits(ctx) -> str | None:
    """The last size Dine told ATL is the one UIKit laid the app's surface out at."""
    last = []
    for pattern in (r"nav: window size (\d+x\d+)", r"nav: surface (\d+x\d+)"):
        if not (got := ctx.matches(pattern)):
            return f"no {pattern!r} line"
        last.append(got[-1][1])
    return None if last[0] == last[1] else f"the app's window is {last[0]}, its surface {last[1]}"


SCENARIOS = [
    # the frame line has its flags and its views hear them; while the navigation bar hides, its inset
    # is 0; the status bar's reaches it, and the host's size lays it out again
    Scenario("immersive", start("ImmersiveActivity"), lines=(re.compile(r"^nav: (?!I (?:insets|edges|size) )"), "host: ", "dialog: ", "window: "), steps=[
        expect("nav: I onCreate", "nav: I onStart", f"{A_FRAME} cover-top hide-navigation immersive",
               "nav: I onResume", "nav: I ui 2"),   # HIDE_NAVIGATION, of what it asks: ViewRootImpl masks with SYSTEM_UI_CLEARABLE_FLAGS
        insets(*INSETS, 0, 24, 0, 0, 0, 0, 0, 0),
        wait("^nav: I insets 20 10 20 10 0 10 0 10 0 0 0 0$", "^nav: I edges status 0 24 0 0 ime 0 0 0 0 hidden$"),
        size(960, 600),
        wait("^nav: I size 960x600$"),
    ]),
    # below the cutout with or without the bar (DisplayPolicy.layoutWindowLw's cutout modes), so the content stays where it is
    Scenario("fullscreen-ios", start("FullscreenActivity"), targets=("ios",), steps=[
        shows("screen fullscreen"),
        keep("place", place("screen fullscreen")),
        screen(statusBar=False),
        tap("screen fullscreen"),
        screen(statusBar=True),
        shows("screen windowed"),
        check(lambda ctx: moved(ctx, "screen windowed", 0)),
        tap("screen windowed"),
        shows("screen fullscreen"),
        screen(statusBar=False),
    ]),
    # an app's window decides the status bar, never a toast's (DisplayPolicy.applyPostLayoutPolicyLw)
    Scenario("fullscreen-toast-ios", start("FullscreenToastActivity"), targets=("ios",), steps=[
        wait('^toast: shown "screen toast"$'),
        screen(statusBar=False),
        tap("screen fullscreen"),
        screen(statusBar=True),
        pause(0.2),
        absent("^toast: hidden$"),
        wait("^toast: hidden$"),
        tap("screen windowed"),
        screen(statusBar=False),
    ]),
    # the window grows under the status bar, the home indicator hides; the flags are the views' and outlive the way Home
    Scenario("immersive-ios", start("ImmersiveActivity"), targets=("ios",), steps=[
        wait("nav: I onResume", "nav: frame fullscreen false cover true hide navigation true immersive true",
             r"nav: window size \d+x\d+", r"nav: I edges status 0 [1-9]\d* 0 0 ime 0 0 0 0 hidden",
             r"nav: I size \d+x\d+"),
        shows("windowed"),
        keep("place", place("windowed")),
        *away_and_back("screen", minimize(), "home"),
        shows("windowed"),
        check(lambda ctx: moved(ctx, "windowed", 0)),
        tap("windowed"),
        wait("nav: frame fullscreen false cover false", r"nav: window size \d+x\d+", r"nav: surface \d+x\d+"),
        shows("windowed"),
        # the window begins lower by the status bar; how far its middle goes down hangs on :=bug-tracker::ATL-537=:
        check(lambda ctx: None if 1 < (down := place("windowed")(ctx) - ctx.kept["place"]) <= status_bar(ctx) / 2 + 1 else f"moved by {down} points"),
        check(surface_fits),
    ]),
    # a dialog takes every touch of the screen (WindowState.getEffectiveTouchableRegion), so the areas of the windows below it count
    # no more (DisplayContent.calculateSystemGestureExclusion). An expected failure (:=bug-tracker::ATL-533=:)
    Scenario("edges-under-dialog", start("EdgesActivity"), lines=("host: exclusion ",), steps=[
        insets(*INSETS),
        expect("host: exclusion left - right 200-350"),
        tap("dialog"),
        expect("host: exclusion left - right 430-530"),
    ]),
    Scenario("edges-ios", start("EdgesActivity"), targets=("ios",), steps=[
        wait(r"nav: E insets 60 0 60 \d+ 0 0 0 \d+ 0 0 0 \d+$", "nav: exclusion left 0 right 1"),   # the bottoms: :=bug-tracker::ATL-537=:
        shows("dialog"),
        swipe(IN_WINDOW),
        wait(DRAGGED.format("window")),
        tap("dialog"),
        wait(r"edges dialog insets 0 0 [1-9]\d* 0$"),
        pause(0.5),
        swipe(IN_DIALOG),
        wait(DRAGGED.format("dialog")),
        absent("nav: swipe"),
        swipe(BELOW),   # the dialog's Back
        wait("nav: swipe right inward commits", "edges dialog canceled"),
        pause(1),
        absent("nav: container dismissed"),
        *away_and_back("screen", swipe(IN_DIALOG), "back"),
        tap("free"),
        wait("nav: exclusion left 0 right 0"),
        swipe(IN_WINDOW),
        wait("nav: container dismissed back"),
    ]),
]
