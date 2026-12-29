# SPDX-License-Identifier: MIT
"""The sharing APK (apks/sharing/): MainActivity asks the shell once for each thing it can do, whose calls headless's none backend
logs; FilesActivity ends with two picked files, whose tokens the app's end gives back; ServiceActivity binds another app's service.
What only a person can check (the host's apps opening a link and a file, the host's share sheet and picker) `ByHandActivity` (the
"sharing by hand" tile) shows."""

from scenario import PRIVATE_BUS, Scenario, Start, absent, back, close, ends, finger, logged, on, only, pause, shows, source, tap, wait
from shared import swipe

START = Start(source("sharing"), "dev/dine/sharing/MainActivity")
FILES = Start(source("sharing"), "dev/dine/sharing/FilesActivity")
SERVICE = Start(source("sharing"), "dev/dine/sharing/ServiceActivity")
SHEET = Start(source("sharing"), "dev/dine/sharing/SheetActivity")
BY_HAND = Start(source("sharing"), "dev/dine/sharing/ByHandActivity")
SERVICE_GTK = Start(SERVICE.apk, SERVICE.activity, wrap=("dbus-run-session", f"--config-file={PRIVATE_BUS}", "--"))

SCENARIOS = [
    Scenario("main", START, targets=("headless",), steps=[
        ends(0),
        logged(*(f"^shell: none {what}$" for what in ("links query", "files query", "share query", "mime query", "pick"))),
    ]),
    # gtk exits with the last activity, before an app's end
    Scenario("files-end", FILES, targets=("headless", "ios"), steps=[
        wait("shell: picked picked-0", "shell: picked picked-1", "shell: test release 1", "shell: test release 2"),
        only("ios", wait("nav: container dismissed exit")),
        ends(0),
    ]),
    # iOS's own share sheet runs outside Dine, so `ls` sees its dimming view alone: a finger above the sheet cancels it
    Scenario("sheet-ios", SHEET, targets=("ios",), steps=[
        wait("shell: share shown"),
        finger(195, 120),
        wait("shell: share dismissed cancel"),
        tap("share"),
        wait("shell: share shown"),
    ]),
    # Android's sheet and picker are activities: Back closes them and nothing below. Expected failures (:=bug-tracker::ATL-534=:)
    Scenario("sheet-back-ios", SHEET, targets=("ios",), steps=[
        wait("shell: share shown"),
        swipe(500),
        wait("shell: share dismissed cancel"),
        pause(1),
        absent("nav: container dismissed"),
    ]),
    # iOS's picker runs outside Dine too, and none of its own ways out takes the agent's finger; it goes with its app
    Scenario("picker-ios", BY_HAND, targets=("ios",), steps=[
        shows("pick a file"),
        tap("pick a file"),
        wait("shell: by-hand pick started", "shell: pick shown"),
        on(1, close()),
        wait("shell: pick dismissed gone"),
        ends(0),
    ]),
    Scenario("picker-back-ios", BY_HAND, targets=("ios",), steps=[
        shows("pick a file"),
        tap("pick a file"),
        wait("shell: pick shown"),
        back(),
        wait("shell: pick dismissed ", "shell: by-hand pick result 0$"),
        pause(1),
        absent("nav: container dismissed"),
    ]),
    # another app's service: headless has no host to send it to; gtk sends it over a private bus,
    # never the user's, where no app answers
    Scenario("service", SERVICE, targets=("headless",), steps=[
        ends(0),
        logged("^shell: service start null$", "^shell: service bind false$"),
    ]),
    Scenario("service-gtk", SERVICE_GTK, targets=("gtk",), steps=[
        ends(0),
        logged("^shell: service start null$", "^shell: service bind true$", "^shell: service reply 7 42 token$"),
    ]),
    # LoadedApk's ServiceDispatcher posts the connection; an expected failure (:=bug-tracker::ATL-518=:)
    Scenario("service-connects-later-gtk", SERVICE_GTK, targets=("gtk",), steps=[
        ends(0),
        logged("^shell: service bind true$", "^shell: service connected on return false$"),
    ]),
]
