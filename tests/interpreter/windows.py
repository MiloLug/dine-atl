# SPDX-License-Identifier: MIT
"""The windows APK (apks/windows/).

Headless, under -c: a window's brightness, keep-screen-on, exclusion rect and FLAG_FULLSCREEN reach
the cli host while it shows, not while the task is in the back or after Back closed it; a dialog's
root takes the part of the insets its frame overlaps (also at 480 dpi); WindowManager windows in the
registry's order (a panel above its dialog, a toast above every dialog, an overlay above the toast);
dialogs and a popup placed in the bars and the display; a dialog's views drawn; a PopupWindow, an
AutoCompleteTextView's drop-down, a PopupMenu answered from ATL_DIALOG_ANSWERS or closed by Back; text
and setView toasts for their durations, one hidden by minimize, one made in the back that never
shows. Each row's host lines of those kinds come in the order wanted.

gtk: SelfActivity drives itself through a popup below its anchor, a menu answered from
ATL_DIALOG_ANSWERS and a toast, in that order; KeyboardDialogActivity gives the on-screen keyboard's
dialog a title and cancel-on-touch-outside, on a private D-Bus."""

import re
from pathlib import Path

from scenario import (Scenario, Start, absent, activate, back, check, dump, ends, expect, insert, insets,
                      logged, minimize, restore, seek, shows, source, tap, text, touch, wait)

WINDOWS = source("windows")
BUS_CONFIG = Path(__file__).with_name("private-bus.conf")
HOST = (re.compile(r"^host: (keep screen on|brightness|exclusion|task)"),)
# system gestures 20 left and right, 15 at the top, 25 at the bottom, navigation bar 30 at the bottom
# (dp; px at 160 dpi): the dialog reaches the left strip only
STATE_INSETS = (20, 15, 20, 25, 0, 0, 0, 0, 0, 0, 0, 30)


def start(activity: str, answers: str | None = None, **kw) -> Start:
    return Start(WINDOWS, f"dev/dine/windows/{activity}", env={"ATL_DIALOG_ANSWERS": answers} if answers else {}, **kw)


def row(name: str, start_: Start, steps: list, **kw) -> Scenario:
    return Scenario(name, start_, lines=HOST, steps=steps, **kw)


def want(*lines: str) -> list:
    """Each line in turn; a host line of the classes on the way fails."""
    return [seek(f"^{re.escape(line)}$") for line in lines]


def state_insets(px: str):
    def fn(ctx) -> str | None:
        got = ctx.matches(r"state insets .*")
        got = got[-1][0] if got else ""
        return None if got == f"state insets {px}" else f'the dialog at the left edge got "{got}", want "state insets {px}"'
    return dump(check=fn)


def windows(*want_: str):
    """The dump's window lines, bottom first, each matching its regex."""
    def fn(ctx) -> str | None:
        got = [w.line.removeprefix("viewtree: window ") for w in ctx.tree.windows]
        if len(got) != len(want_) or not all(re.fullmatch(w, g) for w, g in zip(want_, got)):
            return f"windows {got}, want {list(want_)}"
        return None
    return dump(check=fn)


def up(start_: str, least: int, most: int):
    """From the last line matching start_ to the last line read, in ms. The runner's reads time it, so
    the bounds are loose."""
    def fn(ctx) -> str | None:
        lines, times = ctx.lines, ctx.times
        i = max(i for i, line in enumerate(lines[:-1]) if re.search(start_, line))
        ms = (times[-1] - times[i]) * 1000
        return None if least <= ms <= most else f"the toast was up for {ms:.0f} ms, want {least} to {most}"
    return check(fn)


def dismissed_once(ctx) -> str | None:
    """popup's Back closed the menu, not the container: the app's exit is its one dismissal."""
    got = [m.string for m in ctx.matches("nav: container dismissed")]
    return None if len(got) == 1 else f"the container's dismissals: {got}, want the exit's alone"


SELF = ("self popup at 20,60", "menu: presented 2", "self menu item Copy", "self menu dismissed",
        'toast: shown "self toast"', "self done")

SCENARIOS = [
    row("main", start("MainActivity"), [
        *want("host: brightness 0.50"),
        minimize(),
        *want("host: brightness -1.00", "host: task back host",
              "windows brightness set while stopped"),   # no host line for it: the activity isn't shown
        restore(),
        *want("host: brightness 0.70", "host: task front host"),
        back(),   # the task root: the task moves to the back
        *want("host: brightness -1.00", "host: task back app"),
    ]),
    row("state", start("StateActivity"), [
        *want("host: brightness 0.60",   # the activity's own, before its dialog shows
              "host: keep screen on 1",
              "host: brightness 0.30",   # the topmost window's brightness over the activity's
              "window: frame #ff1a1b20 fullscreen",   # the dialog's FLAG_FULLSCREEN reaches the frame
              "state dialog laid out"),
        insets(*STATE_INSETS),
        *want("host: exclusion left 100-200 right -"),
        state_insets("20 0 0 0"),
        minimize(),
        *want("host: keep screen on 0",
              "host: brightness 0.60",   # for a moment: the activity's own, before the task's end resets it (:=bug-tracker::ATL-158=:)
              "window: frame #ff1a1b20", "host: exclusion left - right -", "host: brightness -1.00",
              "host: task back host"),
        restore(),
        *want("host: brightness 0.60",   # the activity first, then its dialog
              "host: keep screen on 1", "host: brightness 0.30", "window: frame #ff1a1b20 fullscreen",
              "host: exclusion left 100-200 right -", "host: task front host"),
        back(),   # the dialog takes it: the task stays in front
        *want("host: keep screen on 0", "host: brightness 0.60", "window: frame #ff1a1b20",
              "host: exclusion left - right -"),
    ]),
    # 480 dpi: the strips are 3 px a dp, the dialog's rect, px 100-200, comes back as dp
    row("state-480", start("StateActivity", dpi=480), [
        *want("host: brightness 0.60", "host: keep screen on 1", "host: brightness 0.30",
              "window: frame #ff1a1b20 fullscreen", "state dialog laid out"),
        insets(*STATE_INSETS),
        *want("host: exclusion left 33-67 right -"),
        state_insets("60 0 0 0"),
    ]),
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
    # a floating dialog in the content frame, inside the bars; any window moved inside its display
    # frame unless FLAG_LAYOUT_NO_LIMITS; a window of a non-floating theme in the whole window
    row("place", start("PlaceActivity"), [
        *want("place shown", "place probe 300x540", "place popup"),
        windows("panel 760,440 200x100", "dialog 330,440 300x100", "dialog 330,0 300x100", "dialog 0,0 960x540",
                "dialog -50,-20 300x100", "dialog 0,0 300x100", "dialog 660,0 300x50"),
        insets(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 30, 0, 24, 0, 0, 0, 0, 0, 0),   # navigation bar 30 px, status bar 24 px
        # the windows are placed again in a pass after the insets, which may run before a dump's lines
        *want("place probe 300x486"),   # the screen less the bars (540 - 24 - 30): ViewRootImpl's screenHeightDp
        windows("panel 760,440 200x100", "dialog 330,410 300x100", "dialog 330,24 300x100", "dialog 0,0 960x540",
                "dialog -50,4 300x100", "dialog 0,24 300x100", "dialog 660,24 300x50"),
    ]),
    # the records draw a window over the activity as they draw the activity's own
    row("draw", start("DrawActivity"), want("draw activity", "draw dialog")),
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
        *want("toast: hide", "host: task back host", "toast background done"),
        restore(),
        *want("host: task front host"),
        absent('^toast: show "background"'),
    ]),

    Scenario("self", start("SelfActivity", "Copy"), targets=("gtk",),
             lines=tuple(re.compile(re.escape(line)) for line in SELF), steps=[
        expect(*(re.compile(f".*{re.escape(line)}.*") for line in SELF)),
        ends(0),
    ]),
    # the keyboard's natives own the D-Bus name sm.puri.OSK0: a private bus keeps it off the user's
    # session bus, and one without activation (a default config's starts services that take over its
    # sockets in XDG_RUNTIME_DIR)
    Scenario("keyboard-dialog", Start(WINDOWS, "dev/dine/windows/KeyboardDialogActivity", wrap=(
        "dbus-run-session", f"--config-file={BUS_CONFIG}", "--")), targets=("gtk",), steps=[
        ends(0),
        logged("keyboard dialog configured"),
    ]),

    # a dialog's keep-screen-on, its exclusion rect at the left edge and its share of the insets; its brightness
    # reaches Dine, which ignores it (:=general-todo::DINE-11=:)
    Scenario("state-ios", start("StateActivity"), targets=("ios",), steps=[
        wait("state dialog shown", "state dialog laid out", "nav: keep screen on true", "nav: exclusion left 1 right 0",
             r"state insets [1-9]\d* 0 0 0"),
        minimize(),
        wait("nav: keep screen on false"),
    ]),
    Scenario("popup-ios", start("PopupActivity"), targets=("ios",), steps=[
        wait("popup activity created"),
        # onCreate logs before UIKit has the activity's views
        shows("anchor"),
        activate("anchor"),
        wait("popup shown"),
        *map(shows, ("one", "two")),
        activate("one"),
        wait("popup row one"),
        # outside the popup: it closes (ACTION_OUTSIDE) and the activation's tap still reaches the activity
        activate("elsewhere"),
        wait("popup dismissed", "popup elsewhere"),
        # PopupMenu as iOS's own menu; no step picks its items (a hand check), Back closes it
        activate("menu"),
        wait("menu: presented"),
        *map(shows, ("Copy", "Paste", "Bold", "More")),
        back(),
        wait("menu dismissed"),
        activate("toast"),
        wait('toast: shown "toasted"'),
        # the drop-down doesn't take the keys: the field keeps the keyboard while it shows
        insert("fruit", "ap"),
        wait("actv dropdown shown"),
        *map(shows, ("apple", "apricot")),
        activate("apple"),
        wait("actv text apple"),
        # the app ends (its last activity finishes) while its toast shows: the toast goes with its window
        activate("bye"),
        wait("toast: gone with its window", "nav: container dismissed exit"),
        ends(0),
        check(dismissed_once),
    ]),
]
