"""The device APK (apks/device/): it logs `device done` and its only activity finishes, so ATL exits
0 by itself."""

from scenario import Scenario, Start, ends, logged, source, wait

START = Start(source("device"), "dev/dine/device/MainActivity")

SCENARIOS = [
    Scenario("main", START, targets=("headless", "gtk"), steps=[
        ends(0),
        logged("^device done$"),
    ]),
    Scenario("main-ios", START, targets=("ios",), steps=[
        wait("device done", "nav: container dismissed exit"),
        ends(0),
    ]),
]
