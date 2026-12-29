# SPDX-License-Identifier: MIT
"""The graphics APK's PassesActivity (apks/graphics/) on the records ui backend: the frames of
AOSP's ViewRootImpl. An OnPreDrawListener that cancels three frames holds the view's draw back until
its fourth call says go, one that cancels an invalidate's draw-only pass does the same, a layout asked
for from a global layout call is done before the next frame's callbacks run; a listener that asks for
another layout in every call gets passes at the frame rate (about 100 in 500 ms: two layouts a frame)
and a main loop that still runs the message posted for the end of it. It finishes: ATL exits 0."""

import re

from scenario import Scenario, Start, activate, check, ends, expect, gone, logged, minimize, only, shows, source, wait

DRAWN = "displaylist: dev.dine.graphics.PassesActivity$Drawing 960x540"
LINES = (re.compile(r"^passes (invalidate )?predraw \d+ (cancel|go)"), re.compile(r"^passes round [12]"),
         re.compile(r"passes frame$"), re.compile(r"^displaylist: .*PassesActivity\$Drawing 960x540"))


def rate(ctx) -> str | None:
    m = ctx.matches(r"passes layouts (\d+) in (\d+) ms")
    if not m:
        return 'no "passes layouts" line'
    passes, ms = int(m[-1][1]), int(m[-1][2])
    if not 20 <= passes <= 400:
        return f"{passes} layout passes in 500 ms: not the frame rate ({m[-1][0]})"
    if ms >= 700:
        return f"the message posted for 500 ms came after {ms} ms ({m[-1][0]})"
    return None


SCENARIOS = [
    Scenario("frames", Start(source("graphics"), "dev/dine/graphics/PassesActivity", env={"ATL_DUMP_DISPLAYLIST": "1"}),
             lines=LINES, serial=True, steps=[
        # three cancels, then the go, then the draw; an invalidate's cancel, go and draw; the second
        # round before the frame's callbacks
        expect("passes predraw 1 cancel", "passes predraw 2 cancel", "passes predraw 3 cancel", "passes predraw 4 go",
               DRAWN, "passes invalidate predraw 1 cancel", "passes invalidate predraw 2 go", DRAWN, "passes round 1",
               "passes round 2", "passes frame"),
        ends(0),
        logged(r"passes drawn after 4 calls$", r"passes invalidate drawn after 2 calls$"),
        check(rate),
    ]),
    # FramesActivity moves a text that draws nothing a screen to the right: UIKit has the new frame once uidrive's
    # walk, which lists only what is on screen, no longer finds it
    Scenario("frames-move", Start(source("graphics"), "dev/dine/graphics/FramesActivity"), targets=("ios",), steps=[
        wait("frames shown"),
        *map(shows, ("target text", "move")),
        activate("move"),
        wait("frames moved"),
        gone("target text"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
    # the frame rate's layouts: 20 to 399 in the 500 ms of a message that must still run. forbid: a draw after fewer calls
    Scenario("frames-ios", Start(source("graphics"), "dev/dine/graphics/PassesActivity"), targets=("ios",),
             forbid=(r"passes drawn after [0-3] calls", r"passes invalidate drawn after [01] calls"), steps=[
        wait("passes drawn after 4 calls", "passes invalidate drawn after 2 calls", "passes round 2", "passes frame",
             r"passes layouts ([2-9]\d|[1-3]\d\d) in [56]\d\d ms", "nav: container dismissed exit"),
        ends(0),
    ]),
    # PlainActivity: nothing in its window draws. GTK's frame clock decides how many passes there are
    Scenario("frames-plain", Start(source("graphics"), "dev/dine/graphics/PlainActivity"), targets=("headless", "gtk", "ios"),
             forbid=("plain (invalidated|resized): no pass",), steps=[
        wait("plain invalidated: ", "plain resized: "), only("ios", wait("nav: container dismissed exit")), ends(0),
        *(only(t, logged("plain invalidated: one pass$", "plain resized: one pass$")) for t in ("headless", "ios")),
    ]),
]
