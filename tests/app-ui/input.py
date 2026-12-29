# SPDX-License-Identifier: MIT
"""Pointer and key events fed through the gtk agent's touch and key, which reach the functions GTK's own
events do, into APK activities that log what Java gets (gtk only): a dialog dismissed from its own UP
leaves the next gesture working and two pointers get ids 0 and 1; a touch outside a PopupWindow that
watches outside touches closes it and reaches the activity; an activity hidden under its gesture gets
a CANCEL and nothing more, one that finishes under it gets nothing after its DOWN; a tap clicks a
Button and checks a CheckBox; Tab moves Java's focus and Return clicks, a release with no press goes
nowhere, and a key's code is its key's whatever the modifiers."""

import re

from scenario import (Scenario, Start, activate, at, expect, gdkkey, keep, kept, replied, seek, source, tag, touch,
                      wait)

DIALOG, NAV, WIDGETS, WINDOWS = (source(name) for name in ("dialog", "nav", "widgets", "windows"))
# GDK keyval and hardware keycode
TAB = (0xFF09, 23)
RETURN = (0xFF0D, 36)
T = (0x74, 28)
# the US keymap's key 1, with Shift and without; Shift_L; the keypad's 1 without NumLock
EXCLAM = (0x21, 10)
ONE = (0x31, 10)
SHIFT_L = (0xFFE1, 50)
KP_END = (0xFF9C, 87)
SHIFT_MASK = 1
OUTSIDE = 300   # px left of the dialog's text: outside the dialog
NAV_TOUCH = re.compile(r"^nav: \S+ touch ")


def gtk(name: str, start: Start, steps: list, lines: tuple = ()) -> Scenario:
    return Scenario(name, start, lines=lines, targets=("gtk",), steps=steps)


def press(k: tuple[int, int]) -> list:
    return [gdkkey("down", *k), gdkkey("up", *k)]


def tap_at(point) -> list:
    return [touch("down", 0, point), touch("up", 0, point)]


def touched(who: str, action: str) -> re.Pattern:
    return re.compile(rf"nav: {who} touch {action}(?: \d+,\d+ \d+)?")


SCENARIOS = [
    gtk("outside-touch", Start(DIALOG, "dev/dine/dialog/OutsideActivity"), lines=(tag("dialog"),), steps=[
        wait("outside shown"),
        keep("text", at("outside text")),
        *tap_at(kept("text", dx=-OUTSIDE)),
        wait("outside dismissed"),
        *tap_at(kept("text", dx=-OUTSIDE)),
        expect("outside behind ACTION_DOWN ids 0", "outside behind ACTION_UP ids 0"),
        # two fingers, the mouse's NULL handle and a made-up sequence: the ids are 0 and 1
        touch("down", 0, kept("text", dx=-OUTSIDE)),
        touch("down", 7, kept("text", dx=-OUTSIDE + 20)),
        touch("move", 7, kept("text", dx=-OUTSIDE + 30)),
        touch("up", 0, kept("text", dx=-OUTSIDE)),
        touch("up", 7, kept("text", dx=-OUTSIDE + 30)),
        expect("outside behind ACTION_DOWN ids 0", "outside behind ACTION_POINTER_DOWN(1) ids 0,1",
               "outside behind ACTION_MOVE ids 0,1", "outside behind ACTION_POINTER_UP(0) ids 0,1",
               "outside behind ACTION_UP ids 1"),
    ]),
    gtk("popup-outside", Start(WINDOWS, "dev/dine/windows/PopupActivity"), steps=[
        wait("popup activity created"),
        activate("anchor"),
        wait("popup shown"),
        keep("elsewhere", at("elsewhere")),
        *tap_at(kept("elsewhere")),
        wait("popup dismissed"),
        wait("popup elsewhere"),
    ]),
    gtk("hidden-activity", Start(NAV, "dev/dine/nav/TouchStartActivity"), lines=(NAV_TOUCH,), steps=[
        wait("nav: P onResume"),
        touch("down", 0, 100, 100),   # P starts Q
        expect(touched("P", "ACTION_DOWN")),
        seek("nav: Q onResume"),
        expect(touched("P", "ACTION_CANCEL")),
        touch("move", 0, 100, 120),
        touch("up", 0, 100, 120),
    ]),
    gtk("outlives-activity", Start(NAV, "dev/dine/nav/TouchTapActivity"), lines=(NAV_TOUCH,), steps=[
        wait("nav: U onResume"),
        keep("go", at("go")),
        activate("go"),   # U starts Q, which finishes on its DOWN
        wait("nav: Q onResume"),
        touch("down", 0, kept("go")),
        expect("nav: Q touch ACTION_DOWN"),
        seek("nav: Q onDestroy"),
        touch("up", 0, kept("go")),
    ]),
    gtk("keys", Start(WIDGETS, "dev/dine/widgets/MainActivity"), lines=(re.compile(r"^widgets (?!keycode )"),), steps=[
        wait("widgets shown"),
        *press(TAB), *press(TAB), *press(TAB),
        expect("widgets focus tap true", "widgets focus tap false", "widgets focus hold true",
               "widgets focus hold false", "widgets focus one true"),
        *press(RETURN),
        expect("widgets keychar 66 10", "widgets click one"),
        gdkkey("up", *T),   # no press before it: dropped
        gdkkey("down", *T),
        replied(handled=True),
        gdkkey("up", *T),
        expect("widgets key 48", "widgets keyup 48"),
    ]),
    gtk("controls-touch", Start(WIDGETS, "dev/dine/widgets/ControlsActivity"),
        lines=(re.compile(r"^controls (click|checked) "),), steps=[
        wait("controls shown"),
        *tap_at(at("PUSH")),
        expect("controls click push"),
        *tap_at(at("check")),
        expect("controls checked check true"),
    ]),
    # Shift+1 goes down as '!' and up as '1', both KEYCODE_1; Shift is SHIFT_LEFT; the keypad's 1
    # without NumLock is NUMPAD_1
    gtk("key-codes", Start(WIDGETS, "dev/dine/widgets/MainActivity"), lines=(re.compile(r"^widgets keycode "),), steps=[
        wait("widgets shown"),
        gdkkey("down", *SHIFT_L),
        gdkkey("down", *EXCLAM, SHIFT_MASK),
        gdkkey("up", *SHIFT_L, SHIFT_MASK),
        gdkkey("up", *ONE),
        *press(KP_END),
        expect("widgets keycode down 59 0", "widgets keycode down 8 33", "widgets keycode up 59 0",
               "widgets keycode up 8 49", "widgets keycode down 145 0", "widgets keycode up 145 0"),
    ]),
]
