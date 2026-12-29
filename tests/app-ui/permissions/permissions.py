# SPDX-License-Identifier: MIT
"""The permissions-legacy APK (apks/permissions-legacy/, targetSdk 22): Android 10's review of an app built before runtime
permissions. Its own requestPermissions gets empty arrays and no question."""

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
        wait(QUESTION),
        answer(ALLOW),
        tap("Check"),
        wait("^legacy: check fine granted coarse granted$"),
        tap("Again"),
        wait("^legacy: create 2 fine granted coarse granted$"),
        tap("Done"),
        ends(0),
        logged("^legacy: create 1 ", r"^legacy: own-request 1 \[\] \[\]$"),
        check(questions(1)),
    ]),
    # ActivityStarter shows the review before any code of the app runs; an expected failure (:=bug-tracker::ATL-520=:)
    Scenario("legacy-review-first", Start(LEGACY, "dev/dine/permissionslegacy/Main"), steps=[
        wait(QUESTION),
        absent("^legacy: "),
        answer(ALLOW),
        wait("^legacy: create 1 fine granted coarse granted$"),
        tap("Done"),
        ends(0),
    ]),
    # a stored grant whose host request ended unanswered: the next resume asks the host again, with no question
    Scenario("legacy-host-again", Start(LEGACY, "dev/dine/permissionslegacy/Again"), steps=[
        wait("^legacy: again created ", "^legacy: again host asked 1$"),
        wait("^legacy: again host asked 2$"),
        ends(0),
        check(questions(0)),
    ]),
    Scenario("legacy-location", Start(LEGACY, "dev/dine/permissionslegacy/Locate"), steps=[
        wait(QUESTION),
        answer(ALLOW),
        tap("Fix"),
        wait(r"^legacy: locate sent 2 fine granted coarse granted \[start 0 1000\]$", "^legacy: locate fix 2.0$"),
        logged("^legacy: locate sent 1$"),
        tap("Done"),
        ends(0),
    ]),
    # the app ends while its grant waits for the test host: the wait is let go, no fault
    Scenario("end-while-waiting", Start(LEGACY, "dev/dine/permissionslegacy/Wait"), steps=[
        wait(QUESTION),
        answer(ALLOW),
        wait("^legacy: wait host asked$"),
        logged("^legacy: wait created$"),
        ends(0),
    ]),
]
