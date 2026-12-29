# SPDX-License-Identifier: MIT
"""The device APK (apks/device/): MainActivity asks for the sensors, the vibrator, the network and the location permission once
each and finishes. headless: the none backend logs each call, and the question has its words and buttons; gtk's host refuses the
location after Allow (ATL_UGLY_ENABLE_LOCATION unset). What no test can show (the heading frame, the field's axes, a turn's and a
tilt's signs) `ByHandActivity` (the "device by hand" tile) shows a person."""

import re

from scenario import Scenario, Start, ends, logged, only, source

ALLOW = "Allow only while using the app"

SCENARIOS = [
    Scenario("main", Start(source("device"), "dev/dine/device/MainActivity", env={"ATL_DIALOG_ANSWERS": ALLOW}),
             targets=("headless", "gtk"), steps=[
        ends(0),
        only("headless", logged(
            "^" + re.escape(f'dialog: show title="Allow device to access this device\'s location?" positive="{ALLOW}" negative="Deny"') + "$",
            r"^device: location result \[0\]$",
            "^device: none sensors list$",
            *(f"^device: none vibrator {what}$" for what in ("present", "amplitude_control", "off", "on")),
            "^device: none connectivity get$",
            # the network of a build that has no way to ask: notes/done/platform-features.md
            r"^device: network 100 metered false \[ Transports: WIFI Capabilities: .*INTERNET.*VALIDATED",
        )),
        only("gtk", logged(r"^device: location result \[-1\]$")),
    ]),
]
