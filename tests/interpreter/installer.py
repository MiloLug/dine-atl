# SPDX-License-Identifier: MIT
"""The package suite's driver app in Dine: a session install confirmed from its Application context."""

from scenario import Scenario, Start, activate, ends, package_fixture, shows, wait

SCENARIOS = [
    # forbid: an install that failed
    Scenario("app-context", Start(package_fixture("driver"), "dev/dine/pkg/driver/Main",
                                  env={"DINE_TEST_SCENARIO": "session-app-context:ext"}), targets=("ios",),
             forbid=("scenario: failed", r"scenario: status [1-9]"), steps=[
        wait("scenario: status -1 dev.dine.pkg.ext", "dialog: presented"),
        *map(shows, ("Install", "Cancel")),
        activate("Install"),
        wait("scenario: status 0 dev.dine.pkg.ext", "scenario: installer dev.dine.pkg.driver",
             "nav: container dismissed exit"),
        ends(0),
    ]),
]
