"""Night changes (the cli host's `night 0|1`; uiMode's night bits, 32 dark and 16 light) through the
windows APK (../headless/windows/):
- ConfigActivity covers uiMode in its manifest: the Application, the activity and its view hear each
  change, then the views of its two dialogs, one hidden; its tint resolves to the values-night color
  and back, and the drawables it holds load again in the new color;
- PlainConfigActivity doesn't: only the Application hears it, and ATL logs that the activity keeps its
  configuration.
The screen's size in dp is the window's at each density."""

import re

from scenario import Scenario, Start, expect, night, source

WINDOWS = source("windows")
LINES = (re.compile(r"config: "), re.compile(r"keeps its configuration$"), "screen: ")
NIGHT, DAY = 32, 16   # Configuration.UI_MODE_NIGHT_YES, _NO
KEEPS = "dev.dine.windows.PlainConfigActivity doesn't handle uiMode; keeps its configuration"


def start(activity: str, **kw) -> Start:
    return Start(WINDOWS, f"dev/dine/windows/{activity}", **kw)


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
    Scenario("plain", start("PlainConfigActivity"), lines=LINES, forbid=("Exception",), steps=[
        expect("config: plain created"),
        night(True),
        expect(f"config: application night {NIGHT}", KEEPS),
        night(False),   # the activity's own "config: plain night" for the first change would come before these
        expect(f"config: application night {DAY}", KEEPS),
    ]),
]
