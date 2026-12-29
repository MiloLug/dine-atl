# SPDX-License-Identifier: MIT
"""The input APK's ListsActivity (apks/input/): a ListView scrolled by 600 px shows row 11
first of 12 (headless text metrics are fixed, so the scroll has one right answer), and ATL stays up
15 s after."""

from scenario import Scenario, Start, drag, gone, minimize, pause, shows, source, wait

LISTS = Start(source("input"), "dev/dine/input/ListsActivity")
SHOWN = r"lists first [1-9]\d* of \d+ shown"

SCENARIOS = [
    Scenario("lists", Start(source("input"), "dev/dine/input/ListsActivity"), steps=[
        wait(r"^lists first 11 of 12 shown$"),
        pause(15),
    ]),
    Scenario("lists-ios", LISTS, [wait(SHOWN), minimize(), wait("nav: container dismissed home", "- onStop - yay!")],
             targets=("ios",)),
    # items 4-20 show before the drag, 18-34 after
    Scenario("lists-scroll", LISTS, [
        wait(SHOWN),
        shows("item 10"),
        drag((195, 650), (195, 250), 300),
        shows("item 30"),
        gone("item 10"),
    ], targets=("ios",)),
]
