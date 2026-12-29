# SPDX-License-Identifier: MIT
"""The input APK's ListsActivity (apks/input/): a ListView scrolled by 600 px shows row 11
first of 12 (headless text metrics are fixed, so the scroll has one right answer), and ATL stays up
15 s after. On the phone a finger scrolls it, and NestedActivity has scrollers in each other."""

from scenario import Command, Scenario, Start, check, drag, expect, gone, pause, poll, shows, source, tap, wait

LISTS = Start(source("input"), "dev/dine/input/ListsActivity")
START_ROW = 4   # the first one the phone shows after the 600 px
SHOWN = r"lists first [1-9]\d* of \d+ shown"

NESTED = Start(source("input"), "dev/dine/input/NestedActivity")
NESTED_LINES = ("nested ",)
KEEP_TOP = 147   # below the status bar's 47 and the row's 100


def rows(reply: dict, kind: str = "item ", axis: int = 1) -> dict[int, float]:
    """The list's rows on the screen: number and top."""
    return {int(label.removeprefix(kind)): frame[axis] for (_, label), frame in zip(reply["labels"], reply["frames"])
            if label and label.startswith(kind)}


def still(kind: str = "item ", axis: int = 1):
    """The rows stand still: two looks see them at the same place."""
    seen = [None]

    def same(reply: dict) -> bool:
        before, seen[0] = seen[0], rows(reply, kind, axis)
        return before == seen[0]
    return poll(Command("ls"), same, 10, "the list doesn't come to rest")


def moved(least: int, most: int):
    """By so many rows since the last look."""
    def look(ctx) -> str | None:
        first = min(rows(ctx.reply))
        by, ctx.kept["first"] = first - ctx.kept.get("first", START_ROW), first
        return None if least <= by <= most else f"the list moved by {by} rows, want {least} to {most}"
    return look


def middle_item(ctx) -> str:
    """The row nearest the screen's middle."""
    return "item %d" % min(rows(ctx.reply).items(), key=lambda row: abs(row[1] - 420))[0]


def flung(reply: dict) -> bool:
    """The page went on after the lift: well past the finger's 60 dp, by Android's friction about 250 dp in all, by UIKit's more."""
    tops = [y for (_, label), (_, y, _, _) in zip(reply["labels"], reply["frames"]) if label == "keep"]
    return not tops or tops[0] < KEEP_TOP - 170


SCENARIOS = [
    Scenario("lists", Start(source("input"), "dev/dine/input/ListsActivity"), steps=[
        wait(r"^lists first 11 of 12 shown$"),
        pause(15),
    ]),
    # AbsListView: a slow drag moves the rows with the finger, a quick one goes on after the lift; a tap then hits what shows there
    Scenario("scroll-ios", LISTS, targets=("ios",), lines=("lists click ",), steps=[
        wait(SHOWN),
        shows("item 10"),
        drag((195, 600), (195, 300), 1500),
        still(),
        check(moved(4, 8)),
        drag((195, 600), (195, 300), 120),
        still(),
        check(moved(9, 60)),
        tap(middle_item),
        expect(lambda ctx: f"lists click {middle_item(ctx).removeprefix('item ')}"),
    ]),
    Scenario("nested-ios", NESTED, targets=("ios",), lines=NESTED_LINES, steps=[
        wait("viewtree: end"),
        shows("tile 1"),
        drag((300, 97), (100, 97), 300),
        expect("nested inner scrolled"),
        gone("tile 0"),
        still("tile ", 0),   # a touch would stop the row and keep its drag, as on Android
        drag((195, 120), (195, 60), 60),
        expect("nested outer scrolled"),
        poll(Command("ls"), flung, 5, "the page stopped with the finger"),
    ]),
    # ViewGroup.requestDisallowInterceptTouchEvent; an expected failure (:=bug-tracker::ATL-142=:)
    Scenario("keep-drag-ios", NESTED, targets=("ios",), lines=NESTED_LINES, steps=[
        wait("viewtree: end"),
        shows("keep"),
        drag((195, 450), (195, 250), 300),
        expect("nested keep up 200"),
    ]),
]
