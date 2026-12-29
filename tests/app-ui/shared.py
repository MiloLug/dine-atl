# SPDX-License-Identifier: MIT
"""What rows of several areas share: two apps in one process, the windows of a dump, the insets of a
bare window."""

import re

from scenario import (NO_APP, Command, Poll, Start, activate, answer, back, drag, dump, ends, on, only, restore, seek, shows, source,
                      start, tap, wait)

LATE = Start(source("dialogs"), "dev/dine/dialogs/LateActivity")   # its alert's "No" keeps it open, Back ends the app
TEXT = Start(source("text"), "dev/dine/text/TextActivity")
ENDS = Start(source("exits"), "dev/dine/exits/MainActivity")
WATCH = Start(source("bystander"), "dev/dine/bystander/MainActivity")   # goes on beside a failing app
LATE_SHOWN = 'dialog: (show title=|presented )"Late test"'
BOTH = ("headless-one", "ios")
VM_READY = "^atl vm ready$"
STAYS = r"^atl: the thread .* is left over$"
HOST = (re.compile(r"^host: (keep screen on|brightness|exclusion|task)"),)
A_FRAME = "window: frame #ff1a1b20"   # Theme.DeviceDefault's colorPrimaryDark
NONE = "0 0 0 0 0 0 0 0 0 0 0 0"
# dp = px at 160 dpi: 20 dp side strips, 10 dp top and bottom, mandatory top and bottom, a 10 dp
# navigation bar
INSETS = (20, 10, 20, 10, 0, 10, 0, 10, 0, 0, 0, 10)


def late_ends(app: int, targets: tuple[str, ...] = BOTH) -> list:
    """The dialog app takes a click of its own, then Back ends it."""
    # dump waits for due messages: the alert's onShow gives "No" its listener
    clicks = {"headless-one": [on(app, dump()), on(app, answer("No")), wait("late no kept")],
              # UIKit replaces the alert once "Later" is hidden
              "ios": [on(app, shows("No")), on(app, activate("No")), wait("late no kept", LATE_SHOWN)]}
    return [*(only(t, step) for t in targets for step in clicks[t]), on(app, back()), wait("late done"), on(app, ends(0))]


def then(activity: Start, *steps) -> list:
    """On ios, the row's second run: `activity` once the first app has ended, and its steps, whose verbs and polls go to it."""
    return [on(1, ends(0)), start(activity.apk, activity.activity),
            *(on(2, s) if isinstance(s, Poll) or isinstance(s, Command) and s.verb not in NO_APP else s for s in steps)]


def fills(app: int, targets: tuple[str, ...] = BOTH) -> list:
    steps = [only("ios", on(app, shows("fill"))), only(targets, on(app, tap("fill"))),
             only(targets, wait("^text fill$"))]
    return steps if "ios" in targets else steps[1:]


def still_filled(app: int) -> list:
    """The text app goes on: it answers with the text only it was given."""
    return [only("ios", on(app, shows("show"))), on(app, tap("show")), wait('^text show "filled" ')]


def want(*lines: str) -> list:
    """Each line in turn; a host line of the classes on the way fails."""
    return [seek(f"^{re.escape(line)}$") for line in lines]


SWIPE = 200   # ms


def swipe(y: int) -> Command:
    """A finger from the right edge inward at that height, points: the Back gesture, unless the app keeps the edge there."""
    return drag((389, y), (250, y), SWIPE)


def away_and_back(name: str, by: Command, how: str, *then: str) -> list:
    """The app leaves the screen by `by`, "nav: container dismissed <how>", and the apps list brings it back, with the lines `then`."""
    return [by, wait(f"nav: container dismissed {how}", "- onStop - yay!"), restore(),
            wait("nav: apps list shown", f"nav: container shown {name}", *then)]


def windows(*want_: str):
    """The dump's window lines, bottom first, each matching its regex."""
    def fn(ctx) -> str | None:
        got = [w.line.removeprefix("viewtree: window ") for w in ctx.tree.windows]
        if len(got) != len(want_) or not all(re.fullmatch(w, g) for w, g in zip(want_, got)):
            return f"windows {got}, want {list(want_)}"
        return None
    return dump(check=fn)
