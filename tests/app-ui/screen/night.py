# SPDX-License-Identifier: MIT
"""Night changes (the cli host's `night 0|1`; uiMode's night bits, 32 dark and 16 light) through the
screen APK (apks/screen/):
- ConfigActivity covers uiMode in its manifest: the Application, the activity and its view hear each
  change, then the views of its two dialogs, one hidden; its tint resolves to the values-night color
  and back, and the drawables it holds load again in the new color;
- PlainConfigActivity doesn't: the Application hears it, and the activity starts again.
The screen's size in dp is the window's at each density."""

import re

from scenario import Scenario, Start, absent, appearance, expect, minimize, night, source, wait

SCREEN = source("screen")
LINES = (re.compile(r"config: "), "screen: ")
NIGHT, DAY = 32, 16   # Configuration.UI_MODE_NIGHT_YES, _NO


def start(activity: str, **kw) -> Start:
    return Start(SCREEN, f"dev/dine/screen/{activity}", **kw)


def heard(mode: int, color: str) -> tuple[str, ...]:
    return (f"config: application night {mode}", f"config: activity night {mode} color {color}",
            f"config: drawables box {color} tint {color}", f"config: view night {mode}", f"config: dialog night {mode}",
            f"config: hidden night {mode}")


SCENARIOS = [
    Scenario("night-480", start("ConfigActivity", dpi=480), lines=LINES, forbid=("Exception",), steps=[
        expect("screen: 320x180 dp, 48 dp 144 px", "config: activity created color #ff112233"),
    ]),
    Scenario("night", start("ConfigActivity"), lines=LINES, forbid=("Exception",), steps=[
        expect("screen: 960x540 dp, 48 dp 48 px", "config: activity created color #ff112233"),
        night(True),
        expect(*heard(NIGHT, "#ffaabbcc")),
        night(False),
        expect(*heard(DAY, "#ff112233")),
    ]),
    Scenario("night-plain", start("PlainConfigActivity"), lines=LINES, forbid=("Exception",), steps=[
        expect("config: plain created"),
        night(True),
        wait(f"^config: application night {NIGHT}$"),
        night(False),
        wait(f"^config: application night {DAY}$"),
        absent("^config: plain night"),
    ]),
    # ActivityRecord.shouldRelaunchLocked; an expected failure (:=bug-tracker::ATL-523=:)
    Scenario("night-relaunch", start("PlainConfigActivity"), lines=LINES, steps=[
        expect("config: plain created"),
        night(True),
        expect(f"config: application night {NIGHT}", "config: plain created"),
        night(False),
        expect(f"config: application night {DAY}", "config: plain created"),
    ]),
    # from light, whatever the phone's own: a dark switch is then a change
    Scenario("appearance", start("ConfigActivity"), targets=("ios",), steps=[
        wait("config: activity created color"),
        appearance("light"),
        appearance("dark"),
        wait("config: application night 32", "config: activity night 32 color #ffaabbcc", "config: view night 32"),
        appearance("light"),
        wait("config: application night 16", "config: activity night 16 color #ff112233"),
        appearance("system"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
]
