# SPDX-License-Identifier: MIT
"""The input APK's MainActivity (apks/input/), its rows found by their text in the first layout's
dump. A tap clicks and the selector follows the pressed state; a press on "share a" changes only its
own background, though "share b" loads the same selector resource; a hold long-clicks without a
click; the first Tab leaves touch mode and focuses the first row, the next ones move on, a canceled
Enter clicks nothing and Enter clicks "one"; Enter's character is \n and DEL's none; a drag from
"one" scrolls (headless stands in for the toolkit's pan: the row's touch is canceled) and the "x"
row's gesture exclusion follows the scroll and then the translation T gives it; a drag far past the
end stops at Java's end, padding included; ESC is Back on the task root. The cli host's exact
values: headless only. The `-ios` rows are what a finger does through UIKit: a click, a hold, a drag
off the view, and two fingers on PinchActivity."""

import re

from scenario import (Scenario, Start, at, check, drag, dump, expect, finger, insets, key, pinch, shows, source, tap,
                      touch, tree, wait)
from shared import want

MAIN = Start(source("input"), "dev/dine/input/MainActivity", env={"ATL_DUMP_VIEWTREE": "1"})
LINES = (re.compile(r"^input (click|longclick|selector|shared|scroll|focus|key|keychar|cancel) "),
         re.compile(r"^host: (exclusion|task) "))
SCROLL = "dev.dine.input.MainActivity$1"


def rows(ctx) -> str | None:
    t = ctx.trees["first"]
    for row in ("tap", "hold", "one", "x", "share a"):
        try:
            t.find(text=row)
        except LookupError as e:
            return str(e)
    i = t.nodes.index(t.find(cls=SCROLL))
    if i + 1 == len(t.nodes) or t.nodes[i + 1].depth != t.nodes[i].depth + 1:
        return "no ScrollView with a child in the dump"
    return None


def end(ctx) -> int:
    """Where a drag far past the end stops: the content's height and the APK's 16 dp bottom padding
    past the ScrollView's."""
    t = ctx.trees["first"]
    i = t.nodes.index(t.find(cls=SCROLL))
    return t.nodes[i + 1].h + 16 - t.nodes[i].h


def exclusion(offset: int):
    """"x" spans the shown part of its 40 dp on both edges' strips; dp = px at the default density."""
    def line(ctx):
        x = ctx.trees["first"].find(text="x")
        top, bottom = max(x.y + offset, ctx.trees["first"].find(cls=SCROLL).y), x.y + offset + x.h
        return f"host: exclusion left {top}-{bottom} right {top}-{bottom}"
    return line


def scrolled(by):
    """The scroll node's offset as the toolkit holds it."""
    def check(ctx):
        want = by(ctx) if callable(by) else by
        node = ctx.tree.find(cls=SCROLL)
        return None if node.scroll == (0, want) and not node.states else f"the toolkit's scroll isn't 0,{want}"
    return check


def press(code: int) -> list:
    return [key("down", code), key("up", code)]


def click(row: str) -> list:
    return [touch("down", 0, at(row, tree="first")), touch("up", 0, at(row, tree="first"))]


def drag_up(row: str, *by: int) -> list:
    """Down at the row's middle, up `by` px in moves, then up."""
    return [touch("down", 0, at(row, tree="first")), *(touch("move", 0, at(row, dy=-d, tree="first")) for d in by),
            touch("up", 0, at(row, dy=-by[-1], tree="first"))]


def zoomed(start: float, end: float):
    """A zoom about the fingers' middle by how far they went once past twice the touch slop, 16 dp
    (ScaleGestureDetector), and up to 24 dp to the move that showed it."""
    way = 1 if end > start else -1
    bounds = sorted((end / (start + way * 15) * 100, end / (start + way * 40) * 100))

    def zoom(ctx) -> str | None:
        got = [int(n) for n in ctx.matches(r"^pinch end (\d+) focus (\d+),(\d+)$")[-1].groups()]
        if bounds[0] <= got[0] <= bounds[1] and abs(got[1] - 195) <= 5 and abs(got[2] - 353) <= 5:
            return None
        return f"zoomed by {got[0]} at {got[1]},{got[2]}, want {bounds} at 195,353"
    return zoom


SCENARIOS = [
    Scenario("main", MAIN, lines=LINES, steps=[
        tree(name="first", check=rows),
        insets(20, 10, 20, 10, 0, 10, 0, 10, 0, 0, 0, 10),
        expect(exclusion(0)),
        *click("tap"),
        expect("input selector ff00c000", "input click tap", "input selector ff808080"),
        *click("share a"),
        expect("input shared a=ff00c000 b=ff808080", "input click share a", "input shared a=ff808080 b=ff808080"),
        touch("down", 0, at("hold", tree="first")),
        expect("input longclick hold"),
        touch("up", 0, at("hold", tree="first")),
        *press(61),   # Tab
        expect("input focus tap true"),
        *press(61),
        expect("input focus tap false", "input focus hold true"),
        *press(61),
        expect("input focus hold false", "input focus one true"),
        key("down", 66),
        key("cancel", 66),   # a press the system cancels clicks nothing
        # the character a key types follows Generic.kcm: Enter's is \n whatever the host sends, DEL has none
        key("down", 66, 0, 13),
        key("up", 66),
        expect("input keychar 66 0", "input keychar 66 10", "input click one"),
        key("down", 67, 0, 8),
        key("up", 67),
        expect("input keychar 67 0"),
        *drag_up("one", 50, 150),
        expect("input focus one false", "input cancel one", "input scroll 0 50", exclusion(-50),
               "input scroll 0 150", exclusion(-150)),
        dump(check=scrolled(150)),
        *press(48),   # T
        expect("input key 48", exclusion(-110)),
        touch("down", 0, at("x", dy=-150, tree="first")),
        touch("move", 0, at("x", dy=-5150, tree="first")),
        touch("up", 0, at("x", dy=-5150, tree="first")),
        expect(lambda ctx: f"input scroll 0 {end(ctx)}", "input scroll end", "host: exclusion left - right -"),
        dump(check=scrolled(end)),
        *press(111),   # Escape
        expect("host: task back app"),
    ]),
    # :=bug-tracker::ATL-186=:: scrolled by 150, "tap"'s middle is above the viewport: a touch there would reach the view
    # above it, so `tap` refuses it; "x" still shows
    Scenario("offscreen", MAIN, lines=("tap: ", "input scroll "), steps=[
        tree(name="first"),
        *drag_up("one", 50, 150),
        expect("input scroll 0 50", "input scroll 0 150"),
        tap("tap"),
        expect("tap: off screen tap"),
        tap("x"),
        expect("tap: x 480,195"),
    ]),
    # View.onTouchEvent: a click on the lift, a long click after a hold and then no click, neither once the finger left the view
    Scenario("press-ios", MAIN, targets=("ios",), lines=(re.compile(r"^input (click|longclick) "),), steps=[
        wait("viewtree: end"),
        shows("share a"),
        tap("tap"),
        expect("input click tap"),
        finger(at("hold"), ms=900),
        expect("input longclick hold"),
        drag(at("share a"), at("share b"), 600),   # off it well before the long press's 500 ms
        tap("tap"),
        expect("input click tap"),
    ]),
    Scenario("pinch-ios", Start(source("input"), "dev/dine/input/PinchActivity"), targets=("ios",), lines=("pinch ",), steps=[
        wait("viewtree: end"),
        shows("map"),
        pinch(195, 400, 180, 330, 900),   # slow: a frame lost before it begins costs few dp
        expect(re.compile("pinch end .*")),
        check(zoomed(180, 330)),
        pinch(195, 400, 330, 180, 900),
        expect(re.compile("pinch end .*")),
        check(zoomed(330, 180)),
    ]),
]
