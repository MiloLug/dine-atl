# SPDX-License-Identifier: MIT
"""The permissions-legacy APK (apks/permissions-legacy/, targetSdk 22): Android 10's review of an app built before runtime
permissions. It reads DENIED until the review's question, shown after its first resume, is
answered; its own requestPermissions gets empty arrays and no question."""

import re

from scenario import Scenario, Start, absent, answer, check, ends, logged, source, tap, wait

LEGACY = source("permissions-legacy")
ALLOW = "Allow only while using the app"
QUESTION = re.escape('dialog: show title="Allow permissions-legacy to access this device\'s location?" '
                     f'positive="{ALLOW}" negative="Deny"')


def questions(count: int):
    def counted(ctx) -> str | None:
        n = len(ctx.matches(f"^{QUESTION}$"))
        return None if n == count else f"{n} questions, wanted {count}"
    return counted


SCENARIOS = [
    # a second launch asks nothing
    Scenario("legacy-review", Start(LEGACY, "dev/dine/permissionslegacy/Main"), steps=[
        wait("^legacy: create 1 fine denied coarse denied$", QUESTION),
        answer(ALLOW),
        tap("Check"),
        wait("^legacy: check fine granted coarse granted$"),
        tap("Again"),
        wait("^legacy: create 2 fine granted coarse granted$"),
        tap("Done"),
        ends(0),
        logged(r"^legacy: own-request 1 \[\] \[\]$"),
        check(questions(1)),
    ]),
    # the first activity finishes under the question: the next one's resume asks again
    Scenario("legacy-splash", Start(LEGACY, "dev/dine/permissionslegacy/Splash"), steps=[
        wait("^legacy: splash resumed$", QUESTION),
        wait("^legacy: create 1 fine denied coarse denied$", QUESTION),
        answer(ALLOW),
        tap("Check"),
        wait("^legacy: check fine granted coarse granted$"),
        tap("Done"),
        ends(0),
        check(questions(2)),
    ]),
    # a stored grant whose host request ended unanswered: the next resume asks the host again, with no question
    Scenario("legacy-host-again", Start(LEGACY, "dev/dine/permissionslegacy/Again"), steps=[
        wait("^legacy: again created fine denied coarse denied$", "^legacy: again host asked 1$"),
        wait("^legacy: again host asked 2$"),
        ends(0),
        check(questions(0)),
    ]),
    # gps updates asked before the review's answer: withheld until the grant, which lets the next fix through
    Scenario("legacy-location", Start(LEGACY, "dev/dine/permissionslegacy/Locate"), steps=[
        wait(r"^legacy: locate registered fine denied coarse denied \[\]$", "^legacy: locate sent 1$", QUESTION),
        answer(ALLOW),
        tap("Fix"),
        wait(r"^legacy: locate sent 2 fine granted coarse granted \[start 0 1000\]$", "^legacy: locate fix 2.0$"),
        tap("Done"),
        ends(0),
        absent("^legacy: locate fix 1"),
    ]),
    # the app ends while its grant waits for the test host: the wait is let go, no fault
    Scenario("end-while-waiting", Start(LEGACY, "dev/dine/permissionslegacy/Wait"), steps=[
        wait("^legacy: wait created$", QUESTION),
        answer(ALLOW),
        wait("^legacy: wait host asked$"),
        ends(0),
    ]),
]
