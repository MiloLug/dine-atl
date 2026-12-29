# SPDX-License-Identifier: MIT
"""The window of an app and its dialogs in the screen APK (apks/screen/). Headless, under -c: a
window's brightness, keep-screen-on, exclusion rect and FLAG_FULLSCREEN reach the cli host while it
shows, not while the task is in the back or after Back closed it; a dialog's root takes the part of
the insets its frame overlaps (also at 480 dpi); dialogs and a popup placed in the bars and the
display; a dialog's views drawn. Each row's host lines of those kinds come in the order wanted."""

from scenario import Scenario, Start, back, dump, insets, minimize, restore, source, wait
from shared import HOST, want, windows

# system gestures 20 left and right, 15 at the top, 25 at the bottom, navigation bar 30 at the bottom
# (dp; px at 160 dpi): the dialog reaches the left strip only
STATE_INSETS = (20, 15, 20, 25, 0, 0, 0, 0, 0, 0, 0, 30)


def start(activity: str, **kw) -> Start:
    return Start(source("screen"), f"dev/dine/screen/{activity}", **kw)


def row(name: str, start_: Start, steps: list, **kw) -> Scenario:
    return Scenario(name, start_, lines=HOST, steps=steps, **kw)


def state_insets(px: str):
    def fn(ctx) -> str | None:
        got = ctx.matches(r"state insets .*")
        got = got[-1][0] if got else ""
        return None if got == f"state insets {px}" else f'the dialog at the left edge got "{got}", want "state insets {px}"'
    return dump(check=fn)


SCENARIOS = [
    row("main", start("MainActivity"), [
        *want("host: brightness 0.50"),
        minimize(),
        *want("host: brightness -1.00", "host: task back host",
              "screen brightness set while stopped"),   # no host line for it: the activity isn't shown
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
        wait("^host: keep screen on 0$", "^window: frame #ff1a1b20$", "^host: exclusion left - right -$", "^host: brightness -1.00$",
             "^host: task back host$"),
        restore(),
        *want("host: brightness 0.60",   # the activity first, then its dialog
              "host: keep screen on 1", "host: brightness 0.30", "window: frame #ff1a1b20 fullscreen",
              "host: exclusion left 100-200 right -", "host: task front host"),
        back(),   # the dialog takes it: the task stays in front
        *want("host: keep screen on 0", "host: brightness 0.60", "window: frame #ff1a1b20",
              "host: exclusion left - right -"),
    ]),
    # both windows go in one pass; an expected failure (:=bug-tracker::ATL-158=:)
    row("state-home", start("StateActivity"), [
        *want("host: brightness 0.60", "host: keep screen on 1", "host: brightness 0.30", "state dialog laid out"),
        minimize(),
        *want("host: keep screen on 0", "host: brightness -1.00", "host: task back host"),
    ]),
    # 480 dpi: the strips are 3 px a dp, the dialog's rect, px 100-200, comes back as dp
    row("state-480", start("StateActivity", dpi=480), [
        *want("host: brightness 0.60", "host: keep screen on 1", "host: brightness 0.30",
              "window: frame #ff1a1b20 fullscreen", "state dialog laid out"),
        insets(*STATE_INSETS),
        *want("host: exclusion left 33-67 right -"),
        state_insets("60 0 0 0"),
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
    # a dialog's keep-screen-on, its exclusion rect at the left edge and its share of the insets; its brightness
    # reaches Dine, which ignores it (:=general-todo::DINE-11=:)
    Scenario("state-ios", start("StateActivity"), targets=("ios",), steps=[
        wait("state dialog shown", "state dialog laid out", "nav: keep screen on true", "nav: exclusion left 1 right 0",
             r"state insets [1-9]\d* 0 0 0"),
        minimize(),
        wait("nav: keep screen on false"),
    ]),
]
