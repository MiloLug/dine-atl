# SPDX-License-Identifier: MIT
"""The widgets APK's MainActivity (apks/widgets/), its rows found by their text in the first
layout's dump. A tap clicks and the selector follows the pressed state; a press on "share a" changes
only its own background, though "share b" loads the same selector resource; a hold long-clicks
without a click; the first Tab leaves touch mode and focuses the first row, the next ones move on, a
canceled Enter clicks nothing and Enter clicks "one"; Enter's character is \\n and DEL's none; a drag
from "one" scrolls (headless stands in for the toolkit's pan: the row's touch is canceled) and the "x"
row's gesture exclusion follows the scroll and then the translation T gives it; a drag far past the
end stops at Java's end, padding included; ESC is Back on the task root. Those rows check the cli
host's exact values, headless only; `fullscreen` is the phone's (Dine's frame lines). The `scroller` rows
run ScrollerActivity's two Scroller animations from computeScroll, one of a view that draws nothing.
`gravity` (gtk) checks where GravityActivity's XML `layout_gravity` puts each child."""

import re

from scenario import (Scenario, Start, at, check, dump, ends, expect, insets, key, minimize, shows, source, tap, touch,
                      tree, wait)

WIDGETS = source("widgets")
MAIN = Start(WIDGETS, "dev/dine/widgets/MainActivity", env={"ATL_DUMP_VIEWTREE": "1"})
LINES = (re.compile(r"^widgets (click|longclick|selector|shared|scroll|focus|key|keychar|cancel) "),
         re.compile(r"^host: (exclusion|task) "))
SCROLL = "dev.dine.widgets.MainActivity$2"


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


def scrolled_to_end(ctx) -> str | None:
    """Both Scroller animations ran from computeScroll to their 600 px, in steps."""
    for name in ("stepping", "quiet"):
        if not (m := ctx.matches(rf"scroller {name} at (-?\d+) after (\d+) steps")):
            return f'no "scroller {name}" line'
        if int(m[-1][1]) != 600 or int(m[-1][2]) < 2:
            return m[-1][0]
    return None


def press(code: int) -> list:
    return [key("down", code), key("up", code)]


def click(row: str) -> list:
    return [touch("down", 0, at(row, tree="first")), touch("up", 0, at(row, tree="first"))]


def drag_up(row: str, *by: int) -> list:
    """Down at the row's middle, up `by` px in moves, then up."""
    return [touch("down", 0, at(row, tree="first")), *(touch("move", 0, at(row, dy=-d, tree="first")) for d in by),
            touch("up", 0, at(row, dy=-by[-1], tree="first"))]


def placed(ctx) -> str | None:
    """Where layout_gravity puts each 50x20 child of its 300x100 group, the groups stacked from the
    window's top."""
    t = ctx.trees["first"]
    want = {"frame br": (250, 80), "frame c": (125, 40), "row b": (0, 180), "row c": (50, 140), "column r": (250, 200)}
    try:
        got = {name: (n.x, n.y) for name in want for n in [t.find(text=name)]}
    except LookupError as e:
        return str(e)
    return None if got == want else f"layout_gravity placed {got}"


SCENARIOS = [
    Scenario("gravity", Start(WIDGETS, "dev/dine/widgets/GravityActivity", env={"ATL_DUMP_VIEWTREE": "1"}),
             targets=("gtk",), steps=[tree(name="first", check=placed)]),
    Scenario("main", MAIN, lines=LINES, steps=[
        tree(name="first", check=rows),
        insets(20, 10, 20, 10, 0, 10, 0, 10, 0, 0, 0, 10),
        expect(exclusion(0)),
        *click("tap"),
        expect("widgets selector ff00c000", "widgets click tap", "widgets selector ff808080"),
        *click("share a"),
        expect("widgets shared a=ff00c000 b=ff808080", "widgets click share a", "widgets shared a=ff808080 b=ff808080"),
        touch("down", 0, at("hold", tree="first")),
        expect("widgets longclick hold"),
        touch("up", 0, at("hold", tree="first")),
        *press(61),   # Tab
        expect("widgets focus tap true"),
        *press(61),
        expect("widgets focus tap false", "widgets focus hold true"),
        *press(61),
        expect("widgets focus hold false", "widgets focus one true"),
        key("down", 66),
        key("cancel", 66),   # a press the system cancels clicks nothing
        # the character a key types follows Generic.kcm: Enter's is \n whatever the host sends, DEL has none
        key("down", 66, 0, 13),
        key("up", 66),
        expect("widgets keychar 66 0", "widgets keychar 66 10", "widgets click one"),
        key("down", 67, 0, 8),
        key("up", 67),
        expect("widgets keychar 67 0"),
        *drag_up("one", 50, 150),
        expect("widgets focus one false", "widgets cancel one", "widgets scroll 0 50", exclusion(-50),
               "widgets scroll 0 150", exclusion(-150)),
        dump(check=scrolled(150)),
        *press(48),   # T
        expect("widgets key 48", exclusion(-110)),
        touch("down", 0, at("x", dy=-150, tree="first")),
        touch("move", 0, at("x", dy=-5150, tree="first")),
        touch("up", 0, at("x", dy=-5150, tree="first")),
        expect(lambda ctx: f"widgets scroll 0 {end(ctx)}", "widgets scroll end", "host: exclusion left - right -"),
        dump(check=scrolled(end)),
        *press(111),   # Escape
        expect("host: task back app"),
    ]),
    # :=bug-tracker::ATL-186=:: scrolled by 150, "tap"'s middle is above the viewport: a touch there would reach the view
    # above it, so `tap` refuses it; "x" still shows
    Scenario("offscreen", MAIN, lines=("tap: ", "widgets scroll "), steps=[
        tree(name="first"),
        *drag_up("one", 50, 150),
        expect("widgets scroll 0 50", "widgets scroll 0 150"),
        tap("tap"),
        expect("tap: off screen tap"),
        tap("x"),
        expect("tap: x 480,195"),
    ]),
    # FLAG_FULLSCREEN, cleared after 5 s
    Scenario("fullscreen", Start(WIDGETS, "dev/dine/widgets/MainActivity"), targets=("ios",), steps=[
        wait("widgets shown", "nav: frame fullscreen true"),
        shows("widgets fullscreen"),
        wait("widgets fullscreen off", "nav: frame fullscreen false"),
        shows("widgets windowed"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
    Scenario("scroller", Start(WIDGETS, "dev/dine/widgets/ScrollerActivity"), serial=True, steps=[
        ends(0),
        check(scrolled_to_end),
    ]),
    Scenario("scroller-ios", Start(WIDGETS, "dev/dine/widgets/ScrollerActivity"), targets=("ios",), steps=[
        wait(r"scroller stepping at -?\d+", r"scroller quiet at -?\d+", "nav: container dismissed exit"),
        ends(0),
        check(scrolled_to_end),
    ]),
]
