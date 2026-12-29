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
Host lines are the cli host's exact values: headless only; the `-ios` rows open the phone's
keyboard with a finger and look where the field ends up. `ime-dialog` (gtk): KeyboardDialogActivity gives the on-screen
keyboard's dialog a title and cancel-on-touch-outside, on a private D-Bus."""

import re

from scenario import (Command, PRIVATE_BUS, Scenario, Start, absent, check, dump, ends, expect, field, insets, logged,
                      minimize, pause, poll, press, restore, shows, source, tap, wait)

LINES = ("keyboard: ",)
SCREEN_H, PX = 844, 3   # the phone's, in points and px a point
# dp = px at the default density; the window is 960x540
BAR = (0,) * 11 + (30,)
KEYBOARD = BAR + (0,) * 7 + (200,)
KEYBOARD_480 = (0,) * 11 + (10,) + (0,) * 7 + (60,)   # 480 dpi: 60 dp over a 10 dp bar


def start(activity: str, **kw) -> Start:
    return Start(source("keyboard"), f"dev/dine/keyboard/{activity}", **kw)


def want(*lines: str):
    return expect(*(f"keyboard: {line}" for line in lines))


def resized(name: str, rest: str):
    """The window's new size and its field; `resize-insets` alone has the insets (:=bug-tracker::ATL-532=:)."""
    return expect(re.compile(rf"keyboard: {name} ime \d+ nav \d+ {re.escape(rest)}"))


def placed(line: str):
    """The window in its new place, past the line with the insets of its old one (`dialogpan-at-once`)."""
    return wait(f"^keyboard: {re.escape(line)}$")


def on(hint: str):
    """The next keyboard line is the cli host's "on" for the field with that hint."""
    return expect(re.compile(rf'keyboard: on android\.widget\.EditText "{re.escape(hint)}" .*'))


def row(name: str, activity: str, steps: list, **kw) -> Scenario:
    return Scenario(name, start(activity, **kw), lines=LINES, steps=steps)


def opened_once(ctx) -> str | None:
    got = [m[1] for m in ctx.matches(r"focus ime (\d+)")]
    return None if len(got) >= 2 and got[-1] == "0" and "0" not in got[:-1] else f"the keyboard's heights: {got}, want it up once, then gone"


def lower(ctx) -> str | None:
    """The window lost the keyboard's height and no width."""
    sizes = [tuple(map(int, m.groups())) for m in ctx.matches(r"keyboard: resize ime \d+ nav \d+ size (\d+)x(\d+)")]
    (w, h), (w2, h2) = sizes[0], sizes[-1]
    return None if w2 == w and h2 < h - 300 else f"the window went from {w}x{h} to {w2}x{h2}"


def ends_at(reply: dict, label: str) -> float:
    return next((y + h for (_, l), (_, y, _, h) in zip(reply["labels"], reply["frames"]) if l == label), SCREEN_H)


def over_keyboard(label: str, name: str):
    """The window has its size still, and the field ends above the keyboard on the screen."""
    def look(ctx) -> str | None:
        lines = [tuple(map(int, m.groups())) for m in ctx.matches(rf"keyboard: {name} ime (\d+) nav \d+ size (\d+)x(\d+)")]
        if lines[0][1:] != lines[-1][1:]:
            return f"the window's size changed: {lines}"
        ends, top = ends_at(ctx.reply, label), SCREEN_H - lines[-1][0] / PX
        return None if ends <= top + 1 else f"the field ends at {ends}, the keyboard begins at {top}"
    return look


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
        resized("resize", "size 960x340 field 323"),
        dump(golden="keyboard-resize.viewtree"),
        insets(*BAR),
        want("resize ime 0 nav 30 size 960x540 field 400"),
    ]),
    # the root insets have the keyboard, whatever the layout makes of it (ViewRootImpl.getWindowInsets); an expected failure
    # (:=bug-tracker::ATL-532=:)
    row("resize-insets", "ResizeActivity", [
        want("resize ime 0 nav 0 size 960x540 field 400"),
        on("resize field"),
        insets(*KEYBOARD),
        want("resize ime 200 nav 30 size 960x340 field 323"),
    ]),
    row("unspecified", "UnspecifiedActivity", [
        want("unspecified ime 0 nav 0 size 960x540 field 400"),
        on("unspecified field"),   # a scroll container: it resizes
        insets(*KEYBOARD),
        resized("unspecified", "size 960x340 field 323"),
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
        resized("resizeplain", "size 960x340 field 323"),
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
        resized("modes", "size 960x340 field 323"),
        tap("pan"),
        want("modes ime 200 nav 30 size 960x540 field 323"),
        tap("nothing"),
        want("modes ime 200 nav 30 size 960x540 field 523"),
        tap("resize"),
        resized("modes", "size 960x340 field 323"),
        tap("nothing"),
        want("modes ime 200 nav 30 size 960x540 field 523"),
        tap("attributes"),
        want("modes ime 200 nav 30 size 960x540 field 323"),
    ]),
    row("dialogmodes", "DialogModesActivity", [
        want("dialogmodes ime 0 size 400x400 top 70 field 383 above true"),
        on("dialogmodes field"),
        insets(*KEYBOARD),
        placed("dialogmodes ime 60 size 400x400 top -60 field 323 above true"),
        tap("resize"),
        placed("dialogmodes ime 0 size 400x340 top 0 field 323 above true"),
        tap("nothing"),
        placed("dialogmodes ime 60 size 400x400 top 0 field 383 above false"),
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
    # adjustPan or not; the keyboard covers none of it, so it pans nowhere
    row("dialogpan", "DialogPanActivity", [
        want("dialogpan ime 0 size 400x300 top 120 field 283 above true"),
        on("dialogpan field"),
        insets(*BAR),
        want("dialogpan ime 0 size 400x300 top 105 field 283 above true"),
        insets(*KEYBOARD),
        placed("dialogpan ime 0 size 400x300 top 20 field 283 above true"),
        dump(golden="keyboard-dialog-pan.viewtree"),
        insets(*BAR),
        want("dialogpan ime 0 size 400x300 top 105 field 283 above true"),
    ]),
    # insets and frame come as a pair (WindowManagerService.relayoutWindow); an expected failure (:=bug-tracker::ATL-165=:)
    row("dialogpan-at-once", "DialogPanActivity", [
        want("dialogpan ime 0 size 400x300 top 120 field 283 above true"),
        on("dialogpan field"),
        insets(*KEYBOARD),
        want("dialogpan ime 0 size 400x300 top 20 field 283 above true"),
    ]),
    # at the bottom of the content frame (210 to 510): the room above the keyboard ends at 340
    row("dialogbottom", "DialogBottomActivity", [
        want("dialogbottom ime 0 size 400x300 top 240 field 283 above true"),
        on("dialogbottom field"),   # stateVisible
        insets(*BAR),
        want("dialogbottom ime 0 size 400x300 top 210 field 283 above true"),
        insets(*KEYBOARD),
        placed("dialogbottom ime 0 size 400x300 top 40 field 283 above true"),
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
        placed("dialogtall ime 0 size 400x340 top 0 field 323 above true"),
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
        placed("dialogover ime 60 size 400x400 top -60 field 323 above true"),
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
        placed("dialogresize ime 0 size 400x300 top 20 field 283 above true"),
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
        resized("resize", "size 960x360 field 309"),
    ]),
    # the keyboard's natives own the D-Bus name sm.puri.OSK0: a private bus keeps it off the user's
    # session bus, and one without activation (a default config's starts services that take over its
    # sockets in XDG_RUNTIME_DIR)
    Scenario("ime-dialog", Start(source("keyboard"), "dev/dine/keyboard/KeyboardDialogActivity", wrap=(
        "dbus-run-session", f"--config-file={PRIVATE_BUS}", "--")), targets=("gtk",), steps=[
        ends(0),
        logged("keyboard dialog configured"),
    ]),
    Scenario("open-close-ios", start("FocusActivity"), targets=("ios",), steps=[
        shows("notes"),
        tap("name"),
        wait("focus name true", r"focus ime [1-9]\d*"),
        tap("notes"),
        wait("focus notes true"),
        tap("swap"),
        wait("focus name true"),
        absent("focus ime 0"),   # it stayed all the time
        tap("hide"),
        wait("focus hide true", "focus ime 0"),
        tap("calc"),
        wait("focus calc true"),
        press("7"),
        field("calc", "7"),
        tap("hide"),
        wait("focus hide false"),   # TextView.onTouchEvent opens none for setShowSoftInputOnFocus(false)
        check(opened_once),
    ]),
    Scenario("room-ios", start("ResizeActivity"), targets=("ios",), steps=[
        wait(r"keyboard: resize ime 0 nav [1-9]\d* size"),
        shows("resize field"),
        # InputMethodManagerService opens the keyboard by itself for a focused field in a window that can resize
        wait(r"keyboard: resize ime \d+ nav \d+ size"),
        absent("nav: window size"),   # the start doesn't resize the window
        poll(Command("ls"), lambda reply: ends_at(reply, "resize field") < SCREEN_H * 0.62, 10, "the field isn't above the keyboard"),
        check(lower),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
        restore(),
        wait("nav: apps list shown", "nav: container shown keyboard"),
        wait(r"keyboard: resize ime 0 nav [1-9]\d* size"),
        # in front again it opens again: a task that comes to the front navigates forward (DisplayContent)
        poll(Command("ls"), lambda reply: ends_at(reply, "resize field") < SCREEN_H * 0.62, 10, "the keyboard didn't come back"),
    ]),
    Scenario("pan-ios", start("PanActivity"), targets=("ios",), steps=[
        shows("pan field"),
        tap("pan field"),
        wait(r"keyboard: pan ime [1-9]\d* "),
        shows("pan field"),
        check(over_keyboard("pan field", "pan")),
    ]),
    # stateVisible: the keyboard comes with the dialog. Its first lines may have the old frame with the new inset
    # (:=bug-tracker::ATL-165=:); where the field stands in the end counts
    Scenario("dialog-ios", start("DialogBottomActivity"), targets=("ios",), steps=[
        shows("dialogbottom field"),
        poll(Command("ls"), lambda reply: ends_at(reply, "dialogbottom field") < SCREEN_H * 0.62, 10, "the field isn't above the keyboard"),
        pause(0.5),
        absent("nav: window size"),
        tap("dialogbottom field"),
        press("1"),
        field("dialogbottom field", "1"),
    ]),
]
