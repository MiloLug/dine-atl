"""The shell APK (apks/shell/): its sections log `shell: <feature> <step> <result>`, then `shell done`,
and MainActivity finishes, so ATL exits 0 by itself. Past its first step the open section runs on
the test shell, which opens https, mailto and files and logs the host's calls instead of making
them, on every target. What only a person can check (the host's apps opening a link and a file)
`ByHandActivity` (the "shell by hand" tile) shows."""

from pathlib import Path

from scenario import Scenario, Start, ends, logged, only, source

START = Start(source("shell"), "dev/dine/shell/MainActivity")
SERVICE = Start(source("shell"), "dev/dine/shell/ServiceActivity")
BUS_CONFIG = Path(__file__).with_name("private-bus.conf")
SERVICE_GTK = Start(SERVICE.apk, SERVICE.activity, wrap=("dbus-run-session", f"--config-file={BUS_CONFIG}", "--"))

OPEN = logged(
    r"^shell: open own-scheme dev\.dine\.shell/dev\.dine\.shell\.LinkActivity$",
    r"^shell: open started dineshell:one dev\.dine\.shell\.LinkActivity$",
    r"^shell: open own-link dev\.dine\.shell/dev\.dine\.shell\.LinkActivity$",
    r"^shell: open started https://shell\.dine\.example/a dev\.dine\.shell\.LinkActivity$",
    "^shell: open other-link atl/atl.browser$",
    r"^shell: open other-link-host links open https://example\.com/b$",
    "^shell: open mailto atl/atl.browser$",
    "^shell: open mailto-host links open mailto:dine@example.com$",
    "^shell: open market null$",
    r"^shell: open market-start ActivityNotFoundException No Activity found to handle Intent.*"
    r"market://details\?id=dev\.dine\.shell",
    "^shell: open own-file atl/atl.viewer$",
    "^shell: open own-file-host files open <files>/note.txt text/plain$",
    "^shell: open pipe-file atl/atl.viewer$",
    "^shell: open pipe-file-host files open <cache>/atl-shell/pipe.txt text/plain$",
    "^shell: open pipe-copy piped text$",
    r"^shell: open explicit dev\.dine\.shell/dev\.dine\.shell\.Nope$",
    r"^shell: open explicit-start ActivityNotFoundException Unable to find explicit activity class "
    r"\{dev\.dine\.shell/dev\.dine\.shell\.Nope\}; have you declared this activity in your AndroidManifest\.xml\?$",
    "^shell: open for-result atl/atl.browser$",
    r"^shell: open result 7 0 null links open https://example\.com/c$",
)

SCENARIOS = [
    Scenario("main", START, targets=("headless", "gtk"), steps=[
        ends(0),
        logged("^shell done$"),
        OPEN,
        only("headless", logged(
            "^shell: open machine-https null$",
            r"^shell: open machine-https-start ActivityNotFoundException No Activity found to handle Intent.*"
            r"https://example\.com/a",
            "^shell: none links query$",
            "^shell: none files query$",
        )),
    ]),
    # another app's service: headless has no host to send it to; gtk sends it over a private bus,
    # never the user's, where no app answers
    Scenario("service", SERVICE, targets=("headless",), steps=[
        ends(0),
        logged("^shell: service start null$", "^shell: service bind false connected false$"),
    ]),
    Scenario("service-gtk", SERVICE_GTK, targets=("gtk",), steps=[
        ends(0),
        logged("^shell: service start null$", "^shell: service bind true connected true$"),
    ]),
]
