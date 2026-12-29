# SPDX-License-Identifier: MIT
"""The package suite's driver app: in Dine a session install confirmed from its Application context, and with several
apps in one process installs of an APK whose signature is forged or that was changed after it was signed."""

from scenario import Scenario, Start, activate, ends, package_fixture, shows, wait

SCENARIOS = [
    # forbid: an install that failed
    Scenario("app-context", Start(package_fixture("driver"), "dev/dine/pkg/driver/Main",
                                  env={"DINE_TEST_SCENARIO": "session-app-context:ext"}), targets=("ios",), own_process=True,
             forbid=("scenario: failed", r"scenario: status [1-9]"), steps=[
        wait("scenario: status -1 dev.dine.pkg.ext", "dialog: presented"),
        *map(shows, ("Install", "Cancel")),
        activate("Install"),
        wait("scenario: status 0 dev.dine.pkg.ext", "scenario: installer dev.dine.pkg.driver",
             "nav: container dismissed exit"),
        ends(0),
    ]),
    # The app in one process with others changes its providers or brings a charset, and has the installer check such an APK.
    *(Scenario(f"forged-{trick}", Start(package_fixture("driver"), "dev/dine/pkg/driver/Main", env={
                   "DINE_TEST_SCENARIO": f"session-forged:{trick},ext", "ATL_DIALOG_ANSWERS": "Install"}),
               targets=("headless-one",), beside=(package_fixture("ext"),),
               forbid=("scenario: failed", r"scenario: status [1-9]", r"scenario: signers [1-9]"), steps=[
        wait("scenario: status -1 dev.dine.pkg.ext", "scenario: status 0 dev.dine.pkg.ext", "scenario: signers 0"),
        ends(0),
    ]) for trick in ("alias", "verification", "providers", "charset")),
]
