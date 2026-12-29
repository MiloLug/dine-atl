# SPDX-License-Identifier: MIT
"""An app that ended starts again in the same process (apks/exits/, AgainActivity): after each way to end, while its
last run is still ending, beside a thread that is left over. Each run logs what it finds of the one before it: its
preferences and database, and nothing else. The bystander APK, app 1, answers all along.

On the phone the app is alone, and its first run ends by itself (AgainByItself)."""

import dataclasses
import shutil

from scenario import (APKS, Apk, Command, Ends, Scenario, Start, absent, check, close, ends, fails, freeze, home, in_order, logged, minimize, on,
                      restore, source, start, tap, update, wait)
from shared import STAYS, WATCH

APK, ACTIVITY = source("exits"), "dev/dine/exits/AgainActivity"
ONE = ("headless-one",)
ISE = r"java\.lang\.IllegalStateException: "
READY = "^ends ready$"
INSTALL_FAILED = r"java\.io\.IOException: can't install dev\.dine\.exits: java\.io\.IOException: can't move the APKs into .*"
SWAPPED = update(APK, 3)
SWAP = r"java\.io\.IOException: \S+/exits-v3\.apk was dev\.dine\.exits and is dev\.dine\.bystander now"
RUNS = rf"{ISE}dev\.dine\.exits runs already"
BROKEN = Apk("broken", file=APKS / "broken.apk")
STUCK = r"^atl: app failed: D01 -: the VM hasn't answered for \d+ s$"
LEFT_OVER = r'^atl: the thread "ends-native" of dev\.dine\.exits is left over$'
LET_GO = r"^atl: let go: dev\.dine\.exits$"
FOUND = r"^ends again run (\d+) rows (\S+): (.*)$"
AGAIN = start(APK, ACTIVITY)


def ending(n: int):
    return wait(rf"^atl: app {n} ending: dev\.dine\.exits$")


def runs_were(n: int):
    """Each of n runs found the files of those before it, and the process as the first one did."""
    def look(ctx) -> str | None:
        found = ctx.matches(FOUND)
        if [(m[1], m[2]) for m in found] != [(str(i), str(i)) for i in range(1, n + 1)]:
            return f"runs and rows {[(m[1], m[2]) for m in found]}, want {n} of each"
        return next((f'run {m[1]} found "{m[3]}", the first one "{found[0][3]}"' for m in found if m[3] != found[0][3]), None)
    return check(look)


def writable(yes: bool):
    """Whether a version of the package can be installed."""
    def change(ctx) -> None:
        next(ctx.session.prefix.glob("**/apps/dev.dine.exits")).chmod(0o700 if yes else 0o500)
    return check(change)


def held_runs(starts: int):
    """Each of so many starts has found one earlier run still held."""
    def look(ctx) -> str | None:
        found = len(ctx.matches(r"dev\.dine\.exits starts while something still holds its last run"))
        return None if found == starts else f"{found} starts found a held run, want {starts}"
    return check(look)


def replaced(file: Apk, by: Apk):
    """The first APK's file, which only this row may start, gets the second one's bytes. Two suite runs at once share the file."""
    return check(lambda ctx: shutil.copyfile(ctx.session.file(by), ctx.session.file(file)) and None)


def installed(want):
    """The version codes whose APKs the package has."""
    def look(ctx) -> str | None:
        got = sorted(int(d.name.split("-")[0]) for d in ctx.session.prefix.glob("**/apps/dev.dine.exits/*"))
        return None if got == (codes := want(ctx)) else f"versions {got} are installed, want {codes}"
    return check(look)


WAITS = wait(r"dev\.dine\.exits waits for the end of its last run$")


def winner(ctx) -> int:
    """Of apps 3 and 4, which waited together, the one that runs."""
    return 7 - int(ctx.matches(r"^atl: app ([34]) ended: \S+ 1$")[0][1])


def begins() -> list:
    """A start of the app, up to its first quiet moment."""
    return [AGAIN, wait(READY)]


def last(n: int, status: int) -> list:
    """App n, the package's last run, and the bystander, which answers once more, end by themselves."""
    return [on(n, tap("finish")), on(n, ends(0)), *watch_ends(status)]


def watch_ends(status: int) -> list:
    return [on(1, restore()), on(1, tap("net")), wait("^watch event 1 available$"),
            on(1, tap("finish")), on(1, ends(0)), ends(status)]


def row(name: str, *steps, env: dict | None = None, **options) -> Scenario:
    return Scenario(f"again-{name}", dataclasses.replace(WATCH, env=env or {}), targets=ONE, forbid=("^ends went on ",),
                    steps=[wait("^watch ready$"), *home(1, ONE), *begins(), *steps], **options)


def again(name: str, end: Ends, command) -> Scenario:
    """The app leaves all its traces and ends so; its next run finds none of them."""
    return row(name, on(2, tap("leave traces")), wait("^ends leaves traces$"), on(2, tap("leave alert")),
               wait('^dialog: show title="Left open"'), on(2, command), on(2, end), *begins(), runs_were(2), *last(3, end.status))


def found(n: int):
    return wait(rf"^ends again run {n} ")


def on_phone(name: str, activity: str, end: Ends, *steps, closes: list = (), forbid: tuple[str, ...] = (STAYS,)) -> Scenario:
    """The first run ends so, the user's Close when `closes`; then the app starts again, ends with 0, and `steps`."""
    app = Start(APK, f"dev/dine/exits/AgainByItself${activity}")
    return Scenario(f"again-{name}-ios", app, targets=("ios",), forbid=("^ends went on ", *forbid),
                    steps=[found(1), *closes, on(1, end), start(app.apk, app.activity), found(2), on(2, ends(0)), *steps, ends(end.status)])


def once(pattern: str):
    """One line of the whole log so far is so."""
    return check(lambda ctx: None if (n := len(ctx.matches(pattern))) == 1 else f"{n} lines match {pattern!r}, want 1")


LEAVES = [on(2, tap("leave traces")), wait("^ends leaves traces$")]
THREAD_STAYS = [on(2, tap("native read")), wait("^atl: blocked$"), on(2, tap("exit")), on(2, ends(3))]
SLOW_END = [on(2, tap("hook four seconds")), ending(2)]

SCENARIOS = [
    again("exited", ends(3), tap("exit")),
    again("killed", ends(0), tap("kill")),
    again("closed", ends(0), close()),
    again("crashed", fails("A01", f"{ISE}with much held", "main"), tap("crash")),
    again("own-handler", fails("A03", f"{ISE}for the own handler", status=7), tap("handler")),
    row("while-ending", *SLOW_END, AGAIN, on(2, ends(3)), wait(READY),
        runs_were(2), in_order("^ends hook done$", "atl: app 2 ended: dev.dine.exits 3$", "^ends again run 2 "), *last(3, 3)),
    # the second one ends while it waits, the third waits on
    row("two-waiting", *SLOW_END, AGAIN, AGAIN, on(3, close()), on(3, ends(0)), absent(r"^atl: app 2 ended: "), on(2, ends(3)), wait(READY),
        runs_were(2), *last(4, 3)),
    # a run that shared code still holds is told apart from the next one, which leaves nothing
    row("held", on(2, tap("hold run")), on(2, ends(0)), wait(LET_GO), *begins(), held_runs(1),
        runs_were(2), on(3, tap("finish")), on(3, ends(0)), *begins(), runs_were(3), held_runs(2), on(4, tap("finish")), on(4, ends(0)),
        on(1, restore()), on(1, tap("garbage")), wait("^watch garbage: "),
        logged(r"^watch garbage: all but \[(dev\.dine\.exits \(run 1\)'s \w+(, )?)+\]$"), on(1, tap("finish")), on(1, ends(0)), ends(0), timeout=60),
    row("never-ended", on(2, tap("hold end")), ending(2), AGAIN, on(3, fails("A11", "its last run hasn't finished ending", status=1)),
        on(1, tap("unblock")), on(2, ends(3)), *begins(), runs_were(2), *last(4, 1), timeout=90),
    # only the time in which the process runs counts as waited
    row("suspended", on(2, tap("hold end")), ending(2), AGAIN, WAITS, freeze(25), on(1, tap("unblock")), on(2, ends(3)), wait(READY), runs_were(2),
        *last(3, 3), timeout=90),
    row("left-over", *THREAD_STAYS, *begins(), runs_were(2), in_order(LEFT_OVER, "^ends again run 2 "), on(1, tap("unblock")),
        *last(3, 3)),
    # what a run had open is closed for the next one, with a thread of it left over too: an expected failure (:=bug-tracker::ART-98=:)
    row("left-over-open", *LEAVES, *THREAD_STAYS, *begins(), logged("^ends again run 2 rows 2: .* lock free port free$"),
        on(1, tap("unblock")), *last(3, 3)),
    # ... and at the latest once that thread is gone
    row("left-over-let-go", *LEAVES, *THREAD_STAYS, *begins(), in_order(LEFT_OVER, "^ends again run 2 "),
        on(1, tap("unblock")), wait(LET_GO), on(3, tap("finish")), on(3, ends(0)), *begins(),
        logged(r"^ends again run 3 rows \d+: .* lock free port free$"), *last(4, 3)),
    row("refused", start(update(APK, 2), ACTIVITY), on(3, fails("A10", RUNS, trace=f"^{RUNS}$", status=1)), installed(lambda ctx: [0]),
        *last(2, 1)),
    # one of two that wait together runs, whichever it is; the other one installs nothing
    row("both-waiting", *SLOW_END, AGAIN, start(update(APK, 2), ACTIVITY), on(2, ends(3)), wait(READY, r"^atl: app [34] ended: \S+ 1$"),
        runs_were(2), installed(lambda ctx: [0 if winner(ctx) == 3 else 2]),
        check(lambda ctx: ctx.session.send(Command("tap", ("finish",), winner(ctx)))),
        *(on(n, ends(lambda ctx, n=n: 0 if winner(ctx) == n else 1)) for n in (3, 4)), *watch_ends(3),
        allow=(rf"^atl: app failed: A10 \S+: {RUNS}$", r"^\tat android\.atl\.")),
    # the collection of the next start can't end meanwhile: the watch says so
    row("vm-held", on(2, tap("exit")), on(2, ends(3)), on(1, restore()), on(1, tap("hold vm")), wait("^watch holds the vm$"), on(1, minimize()),
        AGAIN, wait(STUCK), wait(READY), runs_were(2), *last(3, 3), allow=(STUCK,), serial=True, env={"ATL_WATCH_LIMITS": "5000,5000"}),
    # the file is another package's by the time that its start goes on
    row("swapped", on(2, tap("hold end")), ending(2), start(SWAPPED, ACTIVITY), WAITS, replaced(SWAPPED, WATCH.apk), on(1, tap("unblock")), on(2, ends(3)),
        on(3, fails("A10", SWAP, trace=f"^{SWAP}$", status=1)), *begins(), runs_were(2), *last(4, 3)),
    row("start-failed", *(step for n in (3, 4) for step in (start(BROKEN, "none/None"), on(n, fails(
        "A10", r"java\.io\.IOException: base\.apk is no valid APK \(-101\)", trace=r"^java\.io\.IOException: .* is no valid APK", status=1)))),
        *last(2, 1)),
    # the install fails once the start has the package, and the next start gets it all the same
    row("not-installed", on(2, tap("exit")), on(2, ends(3)), writable(False), start(update(APK, 2), ACTIVITY),
        on(3, fails("A10", INSTALL_FAILED, trace=f"^{INSTALL_FAILED}", status=1)), writable(True),
        start(update(APK, 2), ACTIVITY), wait(READY), runs_were(2), logged("^ends version 2$"), *last(4, 3)),
    row("updated", *LEAVES, on(2, tap("exit")), on(2, ends(3)), start(update(APK, 2), ACTIVITY), wait(READY), runs_were(2),
        logged("^ends version 2$"), *last(3, 3)),
    on_phone("exited", "Exited", ends(3), runs_were(2)),
    on_phone("killed", "Killed", ends(0), runs_were(2)),
    on_phone("closed", "Closed", ends(0), runs_were(2), once("^dialog: gone with its app$"), once('^dialog: presented "'),
             closes=[wait('^dialog: presented "Left open"'), on(1, close())]),
    on_phone("crashed", "Crashed", fails("A01", f"{ISE}with much held", "main"), runs_were(2)),
    on_phone("own-handler", "OwnHandler", fails("A03", f"{ISE}for the own handler", status=7), runs_were(2)),
    on_phone("left-over", "LeftOver", ends(3), runs_were(2), in_order(LEFT_OVER, "^ends again run 2 "), forbid=()),
    # an expected failure (:=bug-tracker::ART-98=:)
    on_phone("left-over-open", "LeftOverOpen", ends(3), logged("^ends again run 2 rows 2: .* lock free port free$"), forbid=()),
    # the second run lets the first one's thread go: two lines, one for each of them
    Scenario("again-left-over-let-go-ios", Start(APK, LEFT := "dev/dine/exits/AgainByItself$LeftOverOpen"), targets=("ios",), steps=[
        on(1, ends(3)), start(APK, LEFT), found(2), wait(LET_GO), wait(LET_GO), start(APK, LEFT), found(3),
        logged(r"^ends again run 3 rows \d+: .* lock free port free$"), on(3, ends(0)), ends(3)]),
]
