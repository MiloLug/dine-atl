# SPDX-License-Identifier: MIT
"""The threads APK (apks/threads/): it goes through the loop slot's paths and finishes, so ATL
exits 0 by itself; its timed and untimed waits last their 50 ms on next to no CPU time (a wait that
returns at once spins through them)."""

from scenario import Scenario, Start, check, ends, logged, source, wait

STEPS = ("worker idling", "worker woken", "worker timeout", "main woken", "worker quit", "laid out", "done")


def waits(ctx) -> str | None:
    for kind in ("timed", "untimed"):
        m = ctx.matches(rf"^looper {kind} wait (\d+) ms cpu (\d+) ms$")
        if not m:
            return f'no "looper {kind} wait" line'
        if not (int(m[-1][1]) >= 50 and int(m[-1][2]) < 10):
            return f"the wait spun or was cut short: {m[-1][0]}"
    return None


SCENARIOS = [
    Scenario("looper", Start(source("threads"), "dev/dine/threads/MainActivity"), steps=[
        ends(0),
        logged(*(f"^looper {s}$" for s in STEPS)),
        check(waits),
    ]),
    Scenario("looper-ios", Start(source("threads"), "dev/dine/threads/MainActivity"), targets=("ios",), steps=[
        wait("looper laid out", "looper done", "nav: container dismissed exit"),
        ends(0),
        check(waits),
    ]),
]
