# SPDX-License-Identifier: MIT
"""The sharing APK (apks/sharing/): MainActivity asks the shell once for each thing it can do, whose calls headless's none backend
logs; FilesActivity ends with two picked files, whose tokens the app's end gives back; ServiceActivity binds another app's service.
What only a person can check (the host's apps opening a link and a file, the host's share sheet and picker) `ByHandActivity` (the
"sharing by hand" tile) shows."""

from scenario import PRIVATE_BUS, Scenario, Start, activate, back, drag, ends, logged, only, shows, source, wait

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
    # iOS's own share sheet: out of process; `ui ls` sees only its dimming view, whose label follows
    # the phone's language, so a tap above the sheet dismisses it
    Scenario("sheet-ios", SHEET, targets=("ios",), steps=[
        wait("shell: share shown"),
        drag((195, 120), (195, 120), 60),
        wait("shell: share dismissed cancel"),
        activate("share"),
        wait("shell: share shown"),
        back(),   # over the app: its container goes, and the sheet with it
        wait("nav: container dismissed back", "shell: share dismissed cancel"),
    ]),
    # iOS's picker: out of process, the agent's taps don't reach its Cancel; going back ends the
    # app's container and the picker with it, with no delegate call
    Scenario("picker-ios", BY_HAND, targets=("ios",), steps=[
        shows("pick a file"),
        activate("pick a file"),
        wait("shell: by-hand pick started", "shell: pick shown"),
        back(),
        wait("nav: container dismissed back", "shell: pick dismissed gone", "shell: by-hand pick result 0$"),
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
