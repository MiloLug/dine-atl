# SPDX-License-Identifier: MIT
"""The isolation APK (apks/isolation/): the build's process_mode as Java reads it, and what C does with it:
a native thread that attaches without a thread group has the app in the per-process mode only."""

from scenario import Scenario, Start, ends, logged, only, source, wait

START = Start(source("isolation"), "dev/dine/isolation/MainActivity")

SCENARIOS = [
    # one_process: the row is about the other mode; one-process below is that build's
    Scenario("per-process", START, targets=("headless", "gtk"), one_process=False, steps=[
        ends(0),
        logged("^process one-process false$", r"^process attached thread: dev\.dine\.isolation$"),
    ]),
    Scenario("one-process", START, targets=("headless-one", "ios"), steps=[
        wait("^process one-process true$", "^process attached thread: no app$"),
        only("ios", wait("nav: container dismissed exit")),
        ends(0),
    ]),
]
