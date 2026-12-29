# SPDX-License-Identifier: MIT
"""The graphics APK's PassesActivity (apks/graphics/) on the records ui backend: the display lists show that a frame an
OnPreDrawListener cancels draws nothing, three times at the first frame and once at an invalidate's; the order of the rest is
app-code's graphics/passes. FramesActivity moves a text on the phone."""

import re

from scenario import Scenario, Start, activate, ends, expect, gone, minimize, shows, source, wait

DRAWN = "displaylist: dev.dine.graphics.PassesActivity$Drawing 960x540"
LINES = (re.compile(r"^passes (invalidate )?predraw \d+ (cancel|go)"), re.compile(r"^displaylist: .*PassesActivity\$Drawing 960x540"))

SCENARIOS = [
    Scenario("frames", Start(source("graphics"), "dev/dine/graphics/PassesActivity", env={"ATL_DUMP_DISPLAYLIST": "1"}),
             lines=LINES, serial=True, steps=[
        expect("passes predraw 1 cancel", "passes predraw 2 cancel", "passes predraw 3 cancel", "passes predraw 4 go",
               DRAWN, "passes invalidate predraw 1 cancel", "passes invalidate predraw 2 go", DRAWN),
        ends(0),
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
]
