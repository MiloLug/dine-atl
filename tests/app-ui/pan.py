# SPDX-License-Identifier: MIT
"""The widgets APK's PanActivity (apks/widgets/): a gesture that starts on a scroll node and
passes the touch slop (8 px) along its axis is taken as the toolkit's pan is, as Android's ScrollView
and HorizontalScrollView take it: not when a child asked its parent not to intercept on its DOWN, not
by a ScrollView whose content fits, by a HorizontalScrollView whose content fits, and by a node with
content to scroll, which scrolls by the drag."""

from scenario import Scenario, Start, dump, expect, source, touch


def drag(dx: int, dy: int, top: int) -> list:
    """Down 60 px right of the node's left edge and 30 below its top, moved by a fifth, then all of
    (dx, dy), then up."""
    x, y = 60, top + 30
    return [touch("down", 0, x, y), touch("move", 0, x + int(dx / 5), y + int(dy / 5)),
            touch("move", 0, x + dx, y + dy), touch("up", 0, x + dx, y + dy)]


SCENARIOS = [
    Scenario("main", Start(source("widgets"), "dev/dine/widgets/PanActivity"), lines=("pan ",), steps=[
        expect("pan shown"),
        dump(),   # the first layout is done by the time it comes
        *drag(0, -50, 20),
        expect("pan claim ACTION_DOWN", "pan claim ACTION_MOVE", "pan claim ACTION_MOVE", "pan claim ACTION_UP"),
        *drag(0, -50, 140),
        expect("pan fits ACTION_DOWN", "pan fits ACTION_MOVE", "pan fits ACTION_MOVE", "pan fits ACTION_UP"),
        *drag(-50, 0, 260),
        expect("pan wide ACTION_DOWN", "pan wide ACTION_CANCEL"),
        *drag(0, -50, 380),
        expect("pan plain ACTION_DOWN", "pan plain ACTION_CANCEL", "pan scroll plain 10", "pan scroll plain 50"),
    ]),
]
