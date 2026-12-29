# SPDX-License-Identifier: MIT
"""Keyboard avoidance: the keyboard APK's activities (apks/keyboard/) get a 200 dp IME
inset over a 30 dp navigation bar, then lose it; each logs what its content sees ("keyboard: <name>
ime nav size field"):
- PanActivity (adjustPan) keeps its size and insets, its root moves up until the focused field at
  the bottom shows above the keyboard; ResizeActivity (adjustResize) lays out above it and scrolls
  the field into the smaller room; UnspecifiedActivity (no mode, a ScrollView) resizes;
- PanScrollActivity, ResizePlainActivity: the manifest's mode against what the layout alone would
  give; UnspecifiedPlainActivity (no mode, no scroll container) pans; PanTopActivity: a field clear
  of the keyboard, no pan;
- floating dialogs, adjustPan or adjustResize, centred, at the bottom or as tall as the window, are
  placed in the room above the keyboard, and a popup below a field follows its pan;
- stateVisible opens the keyboard with an activity or a dialog; without a state, going into a field
  opens it when the window resizes for it or the screen is large (960x540 dp here, not at 480 dpi);
- Pan and Resize again at 480 dpi, where a dp is 3 px.
Host lines are the cli host's exact values: headless only; the `-ios` rows take the phone's keyboard
(uidrive's insert) and its sizes as patterns. `ime-dialog` (gtk): KeyboardDialogActivity gives the on-screen
keyboard's dialog a title and cancel-on-touch-outside, on a private D-Bus."""

import re

from scenario import (PRIVATE_BUS, Scenario, Start, absent, dump, ends, expect, insert, insets, logged, minimize,
                      restore, shows, source, tap, wait)

LINES = ("keyboard: ",)
# dp = px at the default density; the window is 960x540
BAR = (0,) * 11 + (30,)
KEYBOARD = BAR + (0,) * 7 + (200,)
KEYBOARD_480 = (0,) * 11 + (10,) + (0,) * 7 + (60,)   # 480 dpi: 60 dp over a 10 dp bar
DIALOG_UNDER_KEYBOARD = r"keyboard: dialogbottom ime [1-9]\d* .* above false"   # :=bug-tracker::ATL-160=:


def start(activity: str, **kw) -> Start:
    return Start(source("keyboard"), f"dev/dine/keyboard/{activity}", **kw)


def want(*lines: str):
    return expect(*(f"keyboard: {line}" for line in lines))


def on(hint: str):
    """The next keyboard line is the cli host's "on" for the field with that hint."""
    return expect(re.compile(rf'keyboard: on android\.widget\.EditText "{re.escape(hint)}" .*'))


def row(name: str, activity: str, steps: list, **kw) -> Scenario:
    return Scenario(name, start(activity, **kw), lines=LINES, steps=steps)


SCENARIOS = [
    row("pan", "PanActivity", [
        want("pan ime 0 nav 0 size 960x540 field 523"),
        on("pan field"),
        insets(*KEYBOARD),
        want("pan ime 200 nav 30 size 960x540 field 323"),
        dump(golden="keyboard-pan.viewtree"),
        insets(*BAR),
        want("pan ime 0 nav 30 size 960x540 field 523"),
    ]),
    row("resize", "ResizeActivity", [
        want("resize ime 0 nav 0 size 960x540 field 400"),
        on("resize field"),   # the window resizes for the keyboard: going forward into a field opens it
        insets(*KEYBOARD),
        want("resize ime 0 nav 0 size 960x340 field 323"),
        dump(golden="keyboard-resize.viewtree"),
        insets(*BAR),
        want("resize ime 0 nav 30 size 960x540 field 400"),
    ]),
    row("unspecified", "UnspecifiedActivity", [
        want("unspecified ime 0 nav 0 size 960x540 field 400"),
        on("unspecified field"),   # a scroll container: it resizes
        insets(*KEYBOARD),
        want("unspecified ime 0 nav 0 size 960x340 field 323"),
    ]),
    # the field's bottom, 417, comes up to the keyboard's top, 340: 77 of the keyboard's 200
    row("panscroll", "PanScrollActivity", [
        want("panscroll ime 0 nav 0 size 960x540 field 400"),
        on("panscroll field"),
        insets(*KEYBOARD),
        want("panscroll ime 200 nav 30 size 960x540 field 323"),
    ]),
    row("resizeplain", "ResizePlainActivity", [
        want("resizeplain ime 0 nav 0 size 960x540 field 523"),
        on("resizeplain field"),
        insets(*KEYBOARD),
        want("resizeplain ime 0 nav 0 size 960x340 field 323"),
    ]),
    row("unspecifiedplain", "UnspecifiedPlainActivity", [
        want("plain ime 0 nav 0 size 960x540 field 523"),
        on("plain field"),
        insets(*KEYBOARD),
        want("plain ime 200 nav 30 size 960x540 field 323"),
    ]),
    # the mode of a shown window changes with the keyboard up: its size, its pan and its insets follow at once
    row("modes", "ModesActivity", [
        want("modes ime 0 nav 0 size 960x540 field 523"),
        on("modes field"),
        insets(*KEYBOARD),
        want("modes ime 200 nav 30 size 960x540 field 323"),
        tap("container"),
        want("modes ime 0 nav 0 size 960x340 field 323"),
        tap("pan"),
        want("modes ime 200 nav 30 size 960x540 field 323"),
        tap("nothing"),
        want("modes ime 200 nav 30 size 960x540 field 523"),
        tap("resize"),
        want("modes ime 0 nav 0 size 960x340 field 323"),
        tap("nothing"),
        want("modes ime 200 nav 30 size 960x540 field 523"),
        tap("attributes"),
        want("modes ime 200 nav 30 size 960x540 field 323"),
    ]),
    row("dialogmodes", "DialogModesActivity", [
        want("dialogmodes ime 0 size 400x400 top 70 field 383 above true"),
        on("dialogmodes field"),
        insets(*KEYBOARD),
        want("dialogmodes ime 130 size 400x400 top -130 field 253 above true",
             "dialogmodes ime 60 size 400x400 top -60 field 323 above true"),
        tap("resize"),   # the insets follow the new place, as above
        want("dialogmodes ime 60 size 400x340 top 0 field 323 above true",
             "dialogmodes ime 0 size 400x340 top 0 field 323 above true"),
        tap("nothing"),
        want("dialogmodes ime 0 size 400x400 top 0 field 383 above false",
             "dialogmodes ime 60 size 400x400 top 0 field 383 above false"),
        tap("pan"),
        want("dialogmodes ime 60 size 400x400 top -60 field 323 above true"),
        tap("state"),
        tap("container"),   # the dialog theme's adjustPan was explicit: a scroll container changes nothing
        tap("nothing"),
        want("dialogmodes ime 60 size 400x400 top 0 field 383 above false"),
    ]),
    row("pantop", "PanTopActivity", [
        want("pantop ime 0 nav 0 size 960x540 field 0"),
        on("pantop field"),
        insets(*KEYBOARD),
        want("pantop ime 200 nav 30 size 960x540 field 0"),
    ]),
    # a floating dialog (400x300, field at the bottom) is placed in the content frame, inside the
    # navigation bar (510 px high: 105 down, not 120) and above the keyboard (340 to 540: 20 down),
    # adjustPan or not; the keyboard covers none of it, so it pans nowhere. :=bug-tracker::ATL-165=:: the first line
    # after the keyboard's insets is in its new place, with the pan and insets of the old frame
    row("dialogpan", "DialogPanActivity", [
        want("dialogpan ime 0 size 400x300 top 120 field 283 above true"),
        on("dialogpan field"),
        insets(*BAR),
        want("dialogpan ime 0 size 400x300 top 105 field 283 above true"),
        insets(*KEYBOARD),
        want("dialogpan ime 65 size 400x300 top -45 field 218 above true",
             "dialogpan ime 0 size 400x300 top 20 field 283 above true"),
        dump(golden="keyboard-dialog-pan.viewtree"),
        insets(*BAR),
        want("dialogpan ime 0 size 400x300 top 105 field 283 above true"),
    ]),
    # at the bottom of the content frame (210 to 510): the room above the keyboard ends at 340
    row("dialogbottom", "DialogBottomActivity", [
        want("dialogbottom ime 0 size 400x300 top 240 field 283 above true"),
        on("dialogbottom field"),   # stateVisible
        insets(*BAR),
        want("dialogbottom ime 0 size 400x300 top 210 field 283 above true"),
        insets(*KEYBOARD),
        want("dialogbottom ime 170 size 400x300 top -130 field 113 above true",
             "dialogbottom ime 0 size 400x300 top 40 field 283 above true"),
        dump(golden="keyboard-dialog-bottom.viewtree"),
        insets(*BAR),
        want("dialogbottom ime 0 size 400x300 top 210 field 283 above true"),
    ]),
    # as tall as the content frame (510 px): the room above the keyboard is 340, the window takes it
    row("dialogtall", "DialogTallActivity", [
        want("dialogtall ime 0 size 400x540 top 0 field 523 above true"),
        on("dialogtall field"),
        insets(*BAR),
        want("dialogtall ime 0 size 400x510 top 0 field 493 above true"),
        insets(*KEYBOARD),
        want("dialogtall ime 170 size 400x340 top -170 field 153 above true",
             "dialogtall ime 0 size 400x340 top 0 field 323 above true"),
        dump(golden="keyboard-dialog-tall.viewtree"),
        insets(*BAR),
        want("dialogtall ime 0 size 400x510 top 0 field 493 above true"),
    ]),
    # WRAP_CONTENT and 400 px high in a room of 340: DisplayPolicy centres it in the cut content
    # frame and Gravity.applyDisplay moves it into the display frame, which the keyboard doesn't cut
    # for adjustPan: shifted down to the top, not shrunk, and its field, covered by 60 px, panned up
    # as far as it needs
    row("dialogover", "DialogOverActivity", [
        want("dialogover ime 0 size 400x400 top 70 field 383 above true"),
        on("dialogover field"),
        insets(*BAR),
        want("dialogover ime 0 size 400x400 top 55 field 383 above true"),
        insets(*KEYBOARD),
        want("dialogover ime 115 size 400x400 top -115 field 268 above true",
             "dialogover ime 60 size 400x400 top -60 field 323 above true"),
        dump(golden="keyboard-dialog-over.viewtree"),
        insets(*BAR),
        want("dialogover ime 0 size 400x400 top 55 field 383 above true"),
    ]),
    # adjustResize: the dialog is placed again in the room above the keyboard (540 - 200 = 340)
    row("dialogresize", "DialogResizeActivity", [
        want("dialogresize ime 0 size 400x300 top 120 field 283 above true"),
        on("dialogresize field"),
        insets(*BAR),
        want("dialogresize ime 0 size 400x300 top 105 field 283 above true"),
        insets(*KEYBOARD),
        want("dialogresize ime 65 size 400x300 top 20 field 283 above true",
             "dialogresize ime 0 size 400x300 top 20 field 283 above true"),
        dump(golden="keyboard-dialog-resize.viewtree"),
        insets(*BAR),
        want("dialogresize ime 0 size 400x300 top 105 field 283 above true"),
        dump(golden="keyboard-dialog-resize-off.viewtree"),   # back in the content frame
    ]),
    # the state half of the soft input mode: stateVisible opens the keyboard with the window, no tap
    row("visible", "VisibleActivity", [on("visible field")]),
    row("dialogvisible", "DialogVisibleActivity", [
        want("dialogvisible ime 0 size 400x300 top 120 field 283 above true"),
        on("dialogvisible field"),
    ]),
    # a ListPopupWindow below the field at 400: its window follows the field's pan
    row("popupkeyboard", "PopupKeyboardActivity", [
        want("popuppan ime 0 size 960x540 top 0 field 400 above true"),
        on("popuppan field"),
        tap("open"),
        want("popup shown"),
        dump(golden="keyboard-popup.viewtree"),
        insets(*KEYBOARD),
        want("popuppan ime 200 size 960x540 top -77 field 323 above true"),
        dump(golden="keyboard-popup-pan.viewtree"),
        insets(*BAR),
        want("popuppan ime 0 size 960x540 top 0 field 400 above true"),
    ]),
    # a line of text is 51 px; the window keeps its 960x540 px
    row("pan-480", "PanActivity", dpi=480, steps=[
        want("pan ime 0 nav 0 size 960x540 field 489"),
        insets(*KEYBOARD_480),
        want("pan ime 180 nav 30 size 960x540 field 309"),
    ]),
    row("resize-480", "ResizeActivity", dpi=480, steps=[
        want("resize ime 0 nav 0 size 960x540 field 400"),
        on("resize field"),
        insets(*KEYBOARD_480),
        want("resize ime 0 nav 0 size 960x360 field 309"),
    ]),
    # adjustResize: with the keyboard up the window lays out above it, so its bottom insets go; a window below the
    # status bar keeps the size Dine started it with: no resize on the show
    Scenario("resize-ios", start("ResizeActivity"), targets=("ios",), steps=[
        wait(r"keyboard: resize ime 0 nav [1-9]\d* size"),
        shows("resize field"),
        absent("nav: window size"),   # the start doesn't resize the window
        insert("resize field", "a"),
        wait(r"keyboard: resize ime 0 nav 0 size"),
        # the keyboard's inset stays behind with the front: back in front, the bottom inset is the bar's again
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
        restore(),
        wait("nav: apps list shown", "nav: container shown keyboard"),   # past the minimize's lines
        wait(r"keyboard: resize ime 0 nav [1-9]\d* size"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
    # stateVisible: the keyboard comes with the dialog, which is placed above it. The first wanted line matches the
    # first layout's too; the placed window's carry ime 0 (:=bug-tracker::ATL-165=:), and a field left under the keyboard is forbidden
    Scenario("dialogbottom-ios", start("DialogBottomActivity"), targets=("ios",),
             forbid=(DIALOG_UNDER_KEYBOARD,), steps=[
        wait(r"keyboard: dialogbottom ime [1-9]\d* ", r"keyboard: dialogbottom ime 0 .* above true"),
        shows("dialogbottom field"),
        absent("nav: window size"),   # the start doesn't resize the window
        insert("dialogbottom field", "a"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
    # the keyboard's natives own the D-Bus name sm.puri.OSK0: a private bus keeps it off the user's
    # session bus, and one without activation (a default config's starts services that take over its
    # sockets in XDG_RUNTIME_DIR)
    Scenario("ime-dialog", Start(source("keyboard"), "dev/dine/keyboard/KeyboardDialogActivity", wrap=(
        "dbus-run-session", f"--config-file={PRIVATE_BUS}", "--")), targets=("gtk",), steps=[
        ends(0),
        logged("keyboard dialog configured"),
    ]),
]
