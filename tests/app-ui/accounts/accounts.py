# SPDX-License-Identifier: MIT
"""The accounts APK (apks/accounts/): MainActivity asks the clipboard, the key store, the wallpaper and the push distributor once
each and finishes. headless: the none backend logs each call; gtk: the desktop's wallpaper and distributor are there, and none of
them is touched. What only a person can check (pasting into and from other apps) `ByHandActivity` (the "accounts by hand" tile) shows."""

from scenario import Scenario, Start, ends, logged, only, source

SCENARIOS = [
    Scenario("main", Start(source("accounts"), "dev/dine/accounts/MainActivity"), targets=("headless", "gtk"), steps=[
        ends(0),
        only("headless", logged(
            "^system: wallpaper host allowed false supported false$",
            "^system: push distributors 0$",
            *(f"^system: none clipboard {what}$" for what in ("count", "kinds", "read", "write")),
            *(f"^system: none keystore {what}$" for what in ("delete", "get", "put", "aliases")),
            "^system: none wallpaper allowed$",
            *(f"^system: none push {what}$" for what in ("export", "available", "register")),
        )),
        only("gtk", logged(
            "^system: wallpaper host allowed true supported true$",
            "^system: push distributors 1$",
        )),
    ]),
]
