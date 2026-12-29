# SPDX-License-Identifier: MIT
"""An app without Java (apks/nativeapp/): android.app.NativeActivity loads its library, which logs its
callbacks, reads assets and asks for another window format, which gives it a new window. gtk only: no
other build loads an APK's libraries. The agent's touches don't reach a native input queue
(tests/libandroid/input_test.c covers that)."""

from scenario import Scenario, Start, check, ends, source

LIFE = """\
create sdk 29 saved 0 files 1
asset 19 read 8 "an asset" left 11
asset from 3 "asset of the app" then 0
asset buffer nested
asset missing 0
asset dir nested.txt
start
resume
queue created events 0
window 1 created sized 1
window 1 redraw
window 1 destroyed
window 2 created sized 1
window 2 redraw
finish in libandroid 1
pause
window 2 destroyed
stop
queue destroyed
destroy""".splitlines()


def life(ctx) -> str | None:
    got = [m[1] for m in ctx.matches(r"^nativeapp: (.*)$")]
    return None if got == LIFE else f"the library logged {got}"


SCENARIOS = [
    Scenario("native-life", Start(source("nativeapp"), "android/app/NativeActivity"), targets=("gtk",), steps=[
        ends(0),
        check(life),
    ]),
]
