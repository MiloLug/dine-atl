"""The shell APK (apks/shell/): its sections log `shell: <feature> <step> <result>`, then
`shell done`, and MainActivity finishes, so ATL exits 0 by itself. Past its first step each open
and share section runs on the test shell, which opens https, mailto and files, shares, and logs the
host's calls instead of making them, on every target. The mime section asks the machine's shell
for the types of files granted as the host's picker grants them. The pick section's picks go to
the test shell, which answers them with the app's own files; ending the app gives back their
tokens. What only a person can check (the host's apps opening a link and a file, the host's share
sheet and picker) `ByHandActivity` (the "shell by hand" tile) shows."""

from pathlib import Path

from scenario import Scenario, Start, absent, activate, back, drag, ends, logged, only, shows, source, wait

START = Start(source("shell"), "dev/dine/shell/MainActivity")
SERVICE = Start(source("shell"), "dev/dine/shell/ServiceActivity")
BUS_CONFIG = Path(__file__).with_name("private-bus.conf")
SHEET = Start(source("shell"), "dev/dine/shell/SheetActivity")
BY_HAND = Start(source("shell"), "dev/dine/shell/ByHandActivity")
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
    "^shell: open pipe-file-host files open <cache>/atl-shell/1/pipe.txt text/plain$",
    "^shell: open pipe-copy piped text$",
    r"^shell: open explicit dev\.dine\.shell/dev\.dine\.shell\.Nope$",
    r"^shell: open explicit-start ActivityNotFoundException Unable to find explicit activity class "
    r"\{dev\.dine\.shell/dev\.dine\.shell\.Nope\}; have you declared this activity in your AndroidManifest\.xml\?$",
    "^shell: open for-result atl/atl.browser$",
    r"^shell: open result 7 0 null links open https://example\.com/c$",
)

SEND = (r"Intent \[component=null, extras=Bundle\[\{android\.intent\.extra\.TEXT=dine text\}\], "
        r"action=android\.intent\.action\.SEND, type=text/plain, uri=null\]")
NO_SUBJECT = r"share subject null\|"
NO_TEXT = r"\|share text null$"
PIPE = r"share file <cache>/atl-shell/{}/pipe\.txt text/plain pipe\.txt"   # a directory per open and share

SHARE = logged(
    "^shell: share text atl/atl.share$",
    "^shell: share multiple atl/atl.share$",
    rf"^shell: share text-host share subject dine subject\|share text dine text\\nline two$",
    rf"^shell: share file-host {NO_SUBJECT}share file <files>/note\.txt text/plain note\.txt{NO_TEXT}",
    rf"^shell: share pipe-host {NO_SUBJECT}{PIPE.format(2)}{NO_TEXT}",
    rf"^shell: share multiple-host {NO_SUBJECT}{PIPE.format(3)}\|share file <files>/raw null raw"
    rf"\|share file <cache>/atl-shell/3/pipe \(1\)\.txt text/plain pipe \(1\)\.txt{NO_TEXT}",
    rf"^shell: share typed-raw-host {NO_SUBJECT}share file <files>/raw application/octet-stream raw{NO_TEXT}",
    "^shell: share own-target-all atl/atl.share,dev.dine.shell/dev.dine.shell.ShareTarget$",
    "^shell: share own-target atl/atl.share$",
    rf"^shell: share own-target-host {NO_SUBJECT}share text own$",
    "^shell: share untyped atl/atl.share$",
    rf"^shell: share untyped-host {NO_SUBJECT}share text untyped$",
    "^shell: share chooser atl/atl.share$",
    rf"^shell: share chooser-host {NO_SUBJECT}share text chosen$",
)

# <file> <authority> <name> <getType> then query's <display name> <type> <size>
MIME = logged(
    r"^shell: mime a\.png atl\.picked a\.png image/png a\.png image/png 33$",
    r"^shell: mime b\.txt atl\.picked b\.txt text/plain b\.txt text/plain 10$",
    r"^shell: mime c\.zzz atl\.picked c\.zzz null c\.zzz null 8$",
)

# the app's end gives back each token its grants hold, 6 went back at once; gtk exits with the last
# activity, before an app end
RELEASED = logged(*(f"^shell: test release {n}$" for n in (1, 2, 3, 4, 5, 7, 8)))
# a type registry without .cdy: its unknown stays null, MimeTypeMap isn't asked
NO_CDY = r"^shell: mime d\.cdy atl\.picked d\.cdy null d\.cdy null 8$"

PICKED = r"atl\.picked/pick-{}\.txt read picked {}"
ANY = r"\*/\*"

PICK = logged(
    "^shell: pick machine atl/atl.picker$",
    "^shell: pick untyped null$",
    "^shell: pick untyped-start ActivityNotFoundException$",
    "^shell: pick open atl/atl.picker$",
    "^shell: pick open-host pick open text/plain null one$",
    rf"^shell: pick open-result true -1 {PICKED.format('a', 'a')} flags 43 clip null$",
    "^shell: pick multiple-host pick open text/plain,image/png null multiple$",
    rf"^shell: pick multiple-result true -1 null flags 43 clip text/plain,image/png \| {PICKED.format('a', 'a')}"
    rf" \| {PICKED.format('b', 'b')}$",
    rf"^shell: pick get-content-host pick open {ANY} null one$",
    rf"^shell: pick get-content-result true -1 {PICKED.format('a', 'a')} flags 1 clip null write SecurityException$",
    "^shell: pick create-host pick create text/plain made.txt one$",
    r"^shell: pick create-result true -1 atl\.picked/made\.txt read dine flags 43 clip null$",
    "^shell: pick cancel-result true 0 null$",
    "^shell: pick tree atl/atl.picker$",
    "^shell: pick tree-result true 0 null$",
    "a folder pick answers RESULT_CANCELED until ATL-103",
    "^shell: pick no-caller atl/atl.picker$",
    # only this pick's line: the folder pick before it never reached the host
    r"^shell: pick no-caller-host pick open \*/\* null one$",
    "^shell: pick no-caller-after release 6$",
    r"^shell: pick recreated-host pick open \*/\* null one$",
    rf"^shell: pick recreated-result 2 5 -1 {PICKED.format('b', 'b')} flags 43 clip null$",
    rf"^shell: pick media-host pick open {ANY} null one$",
    r"^shell: pick media-result media\.png 5$",
    "^shell: pick media-cancel-result null$",
)

SCENARIOS = [
    Scenario("main", START, targets=("headless", "gtk"), steps=[
        ends(0),
        logged("^shell done$"),
        OPEN,
        SHARE,
        MIME,
        PICK,
        absent("^shell: share target started", "no pick to answer"),
        only("headless", RELEASED),
        only("headless", logged(
            "^shell: none pick$",
            # the start returned before the cancel came
            "^shell: pick machine-result true 0 null$",
            "^shell: none mime query$",
            # no type registry: MimeTypeMap answers
            r"^shell: mime d\.cdy atl\.picked d\.cdy application/vnd\.cinderella d\.cdy "
            r"application/vnd\.cinderella 8$",
            "^shell: open machine-https null$",
            r"^shell: open machine-https-start ActivityNotFoundException No Activity found to handle Intent.*"
            r"https://example\.com/a",
            "^shell: none links query$",
            "^shell: none files query$",
            "^shell: share machine null$",
            rf"^shell: share machine-start ActivityNotFoundException No Activity found to handle {SEND}$",
            "^shell: none share query$",
        )),
        only("gtk", logged("^shell: share machine atl/atl.share$", NO_CDY)),
    ]),
    Scenario("main-ios", START, targets=("ios",), steps=[
        wait("shell done", "nav: container dismissed exit"),
        ends(0),
        OPEN,
        SHARE,
        MIME,
        PICK,
        absent("^shell: share target started", "no pick to answer"),
        RELEASED,
        logged("^shell: open machine-https atl/atl.browser$", "^shell: share machine atl/atl.share$", NO_CDY),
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
        logged("^shell: service start null$", "^shell: service bind false connected false$"),
    ]),
    Scenario("service-gtk", SERVICE_GTK, targets=("gtk",), steps=[
        ends(0),
        logged("^shell: service start null$", "^shell: service bind true connected true$", "^shell: service reply 7 42 token$"),
    ]),
]
