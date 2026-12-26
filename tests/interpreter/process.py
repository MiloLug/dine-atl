# SPDX-License-Identifier: MIT
"""The process APK (apks/process/): the build's process_mode as Java reads it, and what C does with it:
a native thread that attaches without a thread group has the app in the per-process mode only."""

from scenario import Scenario, Start, ends, logged, source, wait

START = Start(source("process"), "dev/dine/process/MainActivity")

SCENARIOS = [
    Scenario("per-process", START, targets=("headless", "gtk"), steps=[
        ends(0),
        logged("^process one-process false$", r"^process attached thread: dev\.dine\.process$"),
    ]),
    Scenario("one-process", START, targets=("ios",), steps=[
        wait("^process one-process true$", "^process attached thread: no app$", "nav: container dismissed exit"),
        ends(0),
    ]),
]
