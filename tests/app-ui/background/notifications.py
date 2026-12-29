# SPDX-License-Identifier: MIT
"""Notifications of the background APK's NotifyActivity (gtk, apks/background/), posted to
desktop/fake_notifications.c on a private bus: tags keep them apart, a player and a plain
notification under one id replace each other, any manager cancels, an ongoing one goes with the app,
a foreground service's with the service, and one shows without an icon that the desktop can't
read."""

import re

from dine.paths import ATL_GTK_BUILD
from scenario import PRIVATE_BUS, Scenario, Start, ends, expect, source, wait

BUS = ("dbus-run-session", f"--config-file={PRIVATE_BUS}", "--", str(ATL_GTK_BUILD / "fake_notifications"))

SCENARIOS = [
    Scenario("notifications", Start(source("background"), "dev/dine/background/NotifyActivity", wrap=BUS), targets=("gtk",),
             lines=(re.compile(r"^desktop: "), re.compile(r"^notify step ")), steps=[
        expect("notify step a", "desktop: notify 1 new first",
               "notify step b", "desktop: notify 2 new second",
               "notify step replace b", "desktop: notify 2 replaces second again",
               "notify step cancel a", "desktop: close 1",
               "notify step player", "desktop: player dev.dine.background shown",
               "notify step cancel player", "desktop: player dev.dine.background gone",
               "notify step player again", "desktop: player dev.dine.background shown",
               "notify step plain for player"),
        # the player and the notifications take different ways to the bus: in either order
        wait("^desktop: player dev.dine.background gone$", "^desktop: notify 3 new third$"),
        expect("notify step player for plain"),
        wait("^desktop: player dev.dine.background shown$", "^desktop: close 3$"),
        expect("notify step cancel all"),
        wait("^desktop: player dev.dine.background gone$", "^desktop: close 2$"),
        expect("notify step ongoing", "desktop: notify 4 new fourth",
               "notify step foreground", "desktop: notify 5 new fifth",
               "notify step stop foreground", "desktop: close 5",
               # a notification that stays is still the service's
               "notify step foreground again", "desktop: notify 6 new fifth",
               "notify step not foreground",
               "notify step stop service", "desktop: close 6",
               "notify step icon", "desktop: notify 7 new sixth icon=photo.png",
               "notify step same icon", "desktop: notify 8 new seventh icon=photo.png",
               "notify step xml icon", "desktop: notify 9 new eighth",
               "notify step done", "desktop: close 4"),   # the end of the app withdraws it
        ends(0),
    ]),
]
