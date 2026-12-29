# SPDX-License-Identifier: MIT
"""The popups APK (apks/popups/).

Headless, under -c: WindowManager windows in the registry's order (a panel above its dialog, a toast
above every dialog, an overlay above the toast); a PopupWindow, an AutoCompleteTextView's drop-down,
a PopupMenu answered from ATL_DIALOG_ANSWERS or closed by Back; text and setView toasts for their
durations. Each row's host lines come in the order wanted.

gtk: SelfActivity drives itself through a popup below its anchor, a menu answered from
ATL_DIALOG_ANSWERS and a toast, in that order.

ios: a finger on each kind of popup, in it and beside it."""

import re

from scenario import (Scenario, Start, absent, back, check, drag, ends, expect, gone, insert, minimize, pause, press,
                      restore, shows, source, tap, text, touch, wait)
from shared import HOST, want, windows


def start(activity: str, answers: str | None = None, **kw) -> Start:
    return Start(source("popups"), f"dev/dine/popups/{activity}", env={"ATL_DIALOG_ANSWERS": answers} if answers else {}, **kw)


def row(name: str, start_: Start, steps: list, **kw) -> Scenario:
    return Scenario(name, start_, lines=HOST, steps=steps, **kw)


def up(start_: str, least: int, most: int):
    """From the last line matching start_ to the last line read, in ms. The runner's reads time it, so
    the bounds are loose."""
    def fn(ctx) -> str | None:
        lines, times = ctx.lines, ctx.times
        i = max(i for i, line in enumerate(lines[:-1]) if re.search(start_, line))
        ms = (times[-1] - times[i]) * 1000
        return None if least <= ms <= most else f"the toast was up for {ms:.0f} ms, want {least} to {most}"
    return check(fn)


SELF = ("self popup at 20,60", "menu: presented 2", "self menu item Copy", "self menu dismissed",
        'toast: shown "self toast"', "self done")


SCENARIOS = [
    # the layers: the activity's panel, the dialogs with the panel attached to A, the toast, the overlay
    row("overlay", start("OverlayActivity"), [
        *want("overlay shown"),
        windows("panel 400,300 100x50", "dialog 0,0 300x100", "panel 10,10 100x50", "dialog 200,50 300x100",
                "toast 600,0 100x50", "overlay 700,400 100x50"),
        # AOSP's hide and show of a dialog switch its decor's visibility: the window stays where it was added
        tap("raise"),
        *want("overlay raised"),
        windows("panel 400,300 100x50", "dialog 0,0 300x100", "panel 10,10 100x50", "dialog 200,50 300x100",
                "toast 600,0 100x50", "overlay 700,400 100x50"),
        tap("close"),
        *want("overlay closed"),
        windows("panel 400,300 100x50", "dialog 200,50 300x100", "toast 600,0 100x50", "overlay 700,400 100x50"),
        # shown again: a new add, on top of the dialogs' layer, and its panel went with its first window
        tap("reshow"),
        *want("overlay reshown"),
        windows("panel 400,300 100x50", "dialog 200,50 300x100", "dialog 0,0 300x100", "toast 600,0 100x50",
                "overlay 700,400 100x50"),
    ]),
    row("popup", start("PopupActivity"), [
        *want("popup activity created"),
        tap("anchor"),
        *want("popup shown"),
        windows("panel 20,60 200x100"),
        tap("one"),
        *want("popup row one"),
        tap("elsewhere"),
        *want("popup dismissed", "popup elsewhere"),
        windows(),
        # the field, 200x40 at 300,20: a tap focuses it, then two letters bring the drop-down below it
        touch("down", 0, 400, 40),
        touch("up", 0, 400, 40),
        text("commit", "ap"),
        *want("actv dropdown shown"),
        windows("panel 300,54 200x128"),   # its background's padding moves it up from the field's bottom, 60
        back(),
        *want("actv dropdown dismissed"),
        windows(),
        text("commit", "p"),
        *want("actv dropdown shown"),
        tap("apple"),
        *want("actv text apple"),
        windows(),
    ]),
    row("menu-answers", start("MenuActivity", "Copy;!cancel"), [
        *want("menu activity created"),
        tap("menu"),
        *want("menu: show 5", 'menu: item 0 "Copy"', 'menu: item 1 "Paste" disabled',
              'menu: item 2 "Bold" checkable checked', 'menu: item 3 "More" submenu', 'menu: item 4 "Deep" in 3',
              "menu: answer 0", "menu item Copy", "menu dismissed"),
        tap("menu"),
        *want("menu: answer -1", "menu dismissed"),
    ]),
    row("menu-back", start("MenuActivity"), [
        *want("menu activity created"),
        tap("menu"),
        *want("menu shown"),
        back(),
        *want("menu: close", "menu dismissed"),
        tap("menu"),   # the activity is still there
        *want("menu shown"),
    ]),
    row("toast", start("ToastActivity"), serial=True, steps=[
        *want("toast activity created"),
        *(s for t in ("hello", "world") for s in (
            *want(f'toast: show "{t}" gravity=0x51 x=0 y=48', "toast: hide"),
            up(f'^toast: show "{t}"', 1500, 3000))),   # LENGTH_SHORT, 2 s
        *want("toast custom attached",
              "host: keep screen on 1"),   # the toast's window keeps the screen on, as AOSP's TN asks
        windows("toast 454,475 51x17"),   # its 51x17 text, centred, 48 above the bottom
        *want("toast custom detached"),
        up("^toast custom attached$", 3000, 4500),   # LENGTH_LONG, 3.5 s
        *want("host: keep screen on 0", 'toast: show "last" gravity=0x51 x=0 y=48'),
        minimize(),   # within its 3.5 s
        wait("^toast: hide$", "^host: task back host$", "toast background done$"),
        restore(),
        *want("host: task front host"),
    ]),
    # a toast's window is the system's: it shows over Home. An expected failure (:=bug-tracker::ATL-93=:)
    row("toast-at-home", start("ToastActivity"), serial=True, steps=[
        wait('^toast: show "last"'),
        minimize(),
        wait('^toast: show "background"'),
    ]),
    Scenario("self", start("SelfActivity", "Copy"), targets=("gtk",),
             lines=tuple(re.compile(re.escape(line)) for line in SELF), steps=[
        expect(*(re.compile(f".*{re.escape(line)}.*") for line in SELF)),
        ends(0),
    ]),
    Scenario("window-ios", start("PopupActivity"), targets=("ios",), steps=[
        shows("anchor"),
        tap("anchor"),
        wait("popup shown"),
        *map(shows, ("one", "two")),
        tap("two"),
        wait("popup row two"),
        tap("elsewhere"),   # outside: PopupWindow gets ACTION_OUTSIDE, the view below its own touch
        wait("popup dismissed", "popup elsewhere"),
        gone("two"),
    ]),
    Scenario("menu-ios", start("PopupActivity"), targets=("ios",), steps=[
        shows("menu"),
        tap("menu"),
        wait("menu: presented"),
        *map(shows, ("Copy", "Paste", "Bold", "More")),
        drag((389, 500), (250, 500), 200),   # the Back gesture closes the menu and no more
        wait("menu dismissed"),
        pause(1),
        absent("nav: container dismissed"),
        tap("menu"),
        wait("menu: presented"),
        tap("elsewhere"),   # outside: closes the menu and goes no further, it is modal
        tap("menu"),   # at once
        wait("menu dismissed"),
        shows("Copy"),
        absent("popup elsewhere"),
        tap("Copy"),
        wait("menu item Copy", "menu dismissed"),
        tap("menu"),   # while the picked one fades
        wait("menu: presented"),
        tap("Copy"),
        wait("menu item Copy", "menu dismissed"),
    ]),
    # the drop-down takes no keys: the field keeps the keyboard while it shows
    Scenario("suggest-ios", start("PopupActivity"), targets=("ios",), steps=[
        shows("fruit"),
        insert("fruit", "ap"),   # its letters: a key types by the phone's layout
        wait("actv dropdown shown"),
        *map(shows, ("apple", "apricot")),
        press("backspace"),
        wait("actv text a$", "actv dropdown dismissed"),
        gone("apricot"),
        insert("fruit", "p"),
        wait("actv dropdown shown"),
        tap("apple"),
        wait("actv text apple"),
        gone("apricot"),
    ]),
    Scenario("toast-ios", start("PopupActivity"), targets=("ios",), steps=[
        shows("toast"),
        tap("toast"),
        wait('toast: shown "toasted"'),
        wait("toast: hidden"),
        up("^toast: shown", 1500, 3500),   # LENGTH_SHORT is 2 s
    ]),
]
