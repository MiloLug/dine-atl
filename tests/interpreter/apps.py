# SPDX-License-Identifier: MIT
"""Two apps in Dine's one VM: each gets its own answers, a night change reaches both, one's end leaves the other."""

from scenario import (Scenario, Start, absent, activate, appearance, back, check, declined, gone, minimize, restore,
                      shows, source, start, wait)

DIALOG, WIDGETS = source("dialog"), source("widgets")
SECOND = "^atl app start$"   # artbridge's, for an app after the first


def once(*patterns: str):
    """Each pattern matches one line read so far."""
    def fn(ctx) -> str | None:
        for p in patterns:
            if len(got := [m.string for m in ctx.matches(p)]) != 1:
                return f"lines matching {p!r}: {got}, want one"
        return None
    return check(fn)


SCENARIOS = [
    # forbid: the second's Close reaching the first's alert, which has no click listener left after "No"
    Scenario("two-apps", Start(DIALOG, "dev/dine/dialog/LateActivity"), targets=("ios",),
             forbid=("late onClick",), steps=[
        wait("nav: container shown dialog", 'dialog: presented "Late test"'),
        *map(shows, ("Yes", "No", "Later")),
        activate("No"),
        wait("late no kept", 'dialog: presented "Late test"'),
        gone("Later"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
        start(WIDGETS, "dev/dine/widgets/TextActivity", "text"),
        wait(SECOND, "nav: container shown text", "text shown"),
        *map(shows, ("name", "fill")),
        absent("runs already"),   # the second is a new app, not the first brought back
        activate("long alert"),
        *map(shows, ("Long", "Close")),
        activate("Close"),
        wait("text long closed"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
        restore(DIALOG),
        wait("nav: dialog runs already: front", "nav: container shown dialog", 'dialog: presented "Late test"'),
        *map(shows, ("Yes", "No")),
        gone("fill"),
        declined("Yes"),
        appearance("light"),   # from light, whatever the phone's own: a dark switch is then a change
        appearance("dark"),
        wait("late night 32", "text night 32"),
        appearance("light"),
        wait("late night 16", "text night 16"),
        appearance("system"),
        back(),
        wait("late done", "nav: container dismissed exit", "atl main returned 0"),
        restore(WIDGETS),
        wait("nav: text runs already: front", "nav: container shown text"),
        *map(shows, ("name", "fill")),
        activate("show"),
        wait('text show ""'),
        # the second starts and its alert closes once, and the first ends once: the restores, the declined Yes and
        # the second's Close repeat none of them
        once(SECOND, "text long closed", "late done"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
]
