# SPDX-License-Identifier: MIT
"""The media APK (apks/media/): MainActivity asks for the microphone, uses each part of the media slot once and finishes. headless:
the none backend logs each call, and the question has its words and buttons; gtk's host refuses the microphone after Allow
(ATL_UGLY_ENABLE_MICROPHONE unset). FocusActivity's app ends with an entry in the focus stack, WaitingActivity's with a read under
way, and AwayActivity's players live through Dine's time behind another app. What no test can show, a tone heard, `ByHandActivity`
(the "media by hand" tile) shows a person."""

import re

from scenario import Scenario, Start, absent, away, check, ends, logged, on, only, source, tap, wait

START = Start(source("media"), "dev/dine/media/MainActivity", env={"ATL_DIALOG_ANSWERS": "Allow"})

FOCUS = ("^media: focus request a 1$", "^media: focus request b 1$", "^media: focus a heard -3 on-main true$",
         "^media: focus abandon b 1$", "^media: focus a heard 1 on-main true$", "^media: focus done$")
FOCUS_DROPPED = r"removeFocusStackEntryOnDeath\(\): removing entry for "


def stood(ctx) -> str | None:
    """Both players stopped as Dine left the screen, before iOS put its process to sleep."""
    for name in ("m4a", "ogg"):
        m = ctx.matches(rf"^media: away {name} stood for (\d+) ms$")
        if len(m) != 1:
            return f'{name}: not one "stood for N ms" line'
        if int(m[0][1]) < 150:
            return f"{name}: moved until {m[0][1]} ms before the process slept"
    return None


SCENARIOS = [
    Scenario("main", START, targets=("headless", "gtk"), serial=True, steps=[
        ends(0),
        only("headless", logged(
            "^" + re.escape('dialog: show title="Allow media to record audio?" positive="Allow" negative="Deny"') + "$",
            "^media: microphone result 0$",
            "^media: none in open$",
            *(f"^media: none out {what}$" for what in ("open", "frames", "write", "wait", "played", "start", "timestamp", "pause", "stop",
                                                       "flush", "gain", "close", "rate", "frames_per_buffer")),
            "^media: none volume get$",
            *(f"^media: none {what}$" for what in ("sound load", "voice play", "voice stop", "sound unload", "player open", "codec types",
                                                   "extractor open", "metadata open")),
        )),
        only("gtk", logged("^media: microphone result -1$")),
    ]),
    Scenario("focus", Start(START.apk, "dev/dine/media/FocusActivity"), targets=("headless",), serial=True, steps=[
        ends(0),
        # the app's end drops a's entry; gtk's ends with the process
        logged(*FOCUS, FOCUS_DROPPED, "^media: none session set$"),
    ]),
    Scenario("focus-beside", (Start(START.apk, "dev/dine/media/FocusActivity"), Start(source("bystander"), "dev/dine/bystander/MainActivity")),
             targets=("headless-one",), serial=True, steps=[
        wait(FOCUS_DROPPED, "^watch ready$"), on(1, ends(0)), logged(*FOCUS, "^media: none session set$"), on(2, tap("finish")), on(2, ends(0)), ends(0),
    ]),
    Scenario("focus-gtk", Start(START.apk, "dev/dine/media/FocusActivity"), targets=("gtk",), serial=True, steps=[
        ends(0),
        logged(*FOCUS),
    ]),
    # no reader opens again: only the release and the app's end stop the reads
    Scenario("extractor-waits-ios", Start(START.apk, "dev/dine/media/WaitingActivity", env={"ATL_TEST_EXTRACTOR_INTERRUPTS": "1"}), targets=("ios",), steps=[
        wait("media: waiting done", "nav: container dismissed exit"),
        ends(0),
        logged("^media: waiting released read -1$", r"^media: waiting release took \d{1,3} ms$"),
        absent("Dine is away for too long"),  # a read that gave up by itself, after a minute
    ]),
    # Dine behind another app for 12 s, longer than a wait for data may take here: players keep their place and play on, and the
    # http one's wait starts anew
    Scenario("away-ios", Start(START.apk, "dev/dine/media/AwayActivity", env={"ATL_TEST_PLAYER_STALL_MS": "8000"}), targets=("ios",), steps=[
        wait("media: away playing"),
        away(12),
        wait("media: away done", "nav: container dismissed exit"),
        ends(0),
        check(stood),
        logged("^media: away m4a played on true$", "^media: away ogg played on true$", "^media: away http prepared$"),
    ]),
]
