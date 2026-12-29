# SPDX-License-Identifier: MIT
"""The graphics APK's PassesActivity (apks/graphics/) on the records ui backend: the display lists show that a frame an
OnPreDrawListener cancels draws nothing, three times at the first frame and once at an invalidate's; the order of the rest is
app-code's graphics/passes. FramesActivity moves a text on the phone."""

import re

from scenario import (Command, Scenario, Start, check, ends, expect, finger, keep, kept, pause, poll, shows, source, tap, wait)

DRAWN = "displaylist: dev.dine.graphics.PassesActivity$Drawing 960x540"
LINES = (re.compile(r"^passes (invalidate )?predraw \d+ (cancel|go)"), re.compile(r"^displaylist: .*PassesActivity\$Drawing 960x540"))

HALF = 195   # points of the phone's 390


def frame(reply: dict) -> list[float]:
    return next((f for (_, label), f in zip(reply["labels"], reply["frames"]) if label == "target text"), [0, 0, 0, 0])


def middle(ctx) -> tuple[float, float]:
    x, y, w, h = frame(ctx.reply)
    return x + w / 2, y + h / 2


def on_the_right(reply: dict) -> bool:
    return HALF <= frame(reply)[0] < HALF + 5


def taps(n: int):
    def count(ctx) -> str | None:
        got = len(ctx.matches("frames tapped"))
        return None if got == n else f"the text heard {got} taps, want {n}"
    return count


SCENARIOS = [
    Scenario("frames", Start(source("graphics"), "dev/dine/graphics/PassesActivity", env={"ATL_DUMP_DISPLAYLIST": "1"}),
             lines=LINES, serial=True, steps=[
        expect("passes predraw 1 cancel", "passes predraw 2 cancel", "passes predraw 3 cancel", "passes predraw 4 go",
               DRAWN, "passes invalidate predraw 1 cancel", "passes invalidate predraw 2 go", DRAWN),
        ends(0),
    ]),
    # the view's drawing and its touches are where View.offsetLeftAndRight put it, without a layout
    Scenario("moved-ios", Start(source("graphics"), "dev/dine/graphics/FramesActivity"), targets=("ios",), steps=[
        shows("target text"),
        keep("old", middle),
        tap("target text"),
        wait("frames tapped"),
        tap("move"),
        wait("frames moved"),
        poll(Command("ls"), on_the_right, 5, "the text isn't half a screen further right"),
        keep("new", middle),
        finger(kept("old")),
        pause(0.5),
        check(taps(1)),
        finger(kept("new")),
        wait("frames tapped"),
    ]),
]
