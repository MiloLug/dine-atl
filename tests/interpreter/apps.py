# SPDX-License-Identifier: MIT
"""Two apps in one VM: each gets its own commands and answers, a night change reaches both, one's end leaves
the other, and the process ends with the first status that isn't 0."""

import dataclasses
from pathlib import Path

from scenario import (Apk, Scenario, Start, absent, activate, answer, appearance, back, check, declined, dump, ends, fails,
                      gone, home, in_order, logged, minimize, night, on, only, restore, shows, source, start, tap, wait)

DIALOG, WIDGETS = source("dialog"), source("widgets")
LATE = Start(DIALOG, "dev/dine/dialog/LateActivity")   # its alert's "No" keeps it open, Back ends the app
TEXT = Start(WIDGETS, "dev/dine/widgets/TextActivity")
LATE_SHOWN = 'dialog: (show title=|presented )"Late test"'
BOTH = ("headless-one", "ios")
OWNER = Start(source("code"), "dev/dine/code/MainActivity")
USER = Start(source("codeuser"), "dev/dine/codeuser/MainActivity")   # loads the owner's code
SECOND = r"^atl app start widgets\.apk$"   # artbridge's


def once(*patterns: str):
    """Each pattern matches one line read so far."""
    def fn(ctx) -> str | None:
        for p in patterns:
            if len(got := [m.string for m in ctx.matches(p)]) != 1:
                return f"lines matching {p!r}: {got}, want one"
        return None
    return check(fn)


def late_ends(app: int, targets: tuple[str, ...] = BOTH) -> list:
    """The dialog app takes a click of its own, then Back ends it."""
    # dump waits for due messages: the alert's onShow gives "No" its listener
    clicks = {"headless-one": [on(app, dump()), on(app, answer("No")), wait("late no kept")],
              # UIKit replaces the alert once "Later" is hidden
              "ios": [on(app, shows("No")), on(app, activate("No")), wait("late no kept", LATE_SHOWN)]}
    return [*(only(t, step) for t in targets for step in clicks[t]), on(app, back()), wait("late done"), on(app, ends(0))]


def fills(app: int, targets: tuple[str, ...] = BOTH) -> list:
    steps = [only("ios", on(app, shows("fill"))), only(targets, on(app, tap("fill"))),
             only(targets, wait("^text fill$"))]
    return steps if "ios" in targets else steps[1:]


def fill_in_dump(there: bool):
    """The dump is of the widgets app (there), or of the other one."""
    def fn(ctx) -> str | None:
        found = any(node.text == "fill" for node in ctx.tree.nodes)
        return None if found == there else f'the dump has {"no" if there else "a"} view "fill"'
    return dump(check=fn)


def stub_classes(ctx) -> str | None:
    """gstub.jar's code too is each app's own."""
    of = {who: {m.string for m in ctx.matches(f"^{who}: stub class ")} for who in ("owner", "user")}
    classes = [next(iter(lines)).split()[-1] for lines in of.values() if len(lines) == 1]
    return None if len(set(classes)) == 2 else f"stub classes: {of}"


def code_shared() -> list:
    """Both have the code: each its own statics, class lock, constructors and query thread."""
    return [wait("^owner: view own, transition own, application made$", "^owner: query done$", "^user: ready$"),
            logged("^owner: query on its thread$"),
            on(1, tap("keep")), wait("^owner: counted to 3, keeps the lock$"),
            on(2, tap("use")), wait("^user: counted to 1$", "^user: query done$"),
            logged("^user: view own, transition own, application none$", "^user: query on its thread$"),
            check(stub_classes)]


def still_filled(app: int) -> list:
    """The widgets app goes on: it answers with the text only it was given."""
    return [only("ios", on(app, shows("show"))), on(app, tap("show")), wait('^text show "filled" ')]


VM_READY = "^atl vm ready$"


def same_size(ctx) -> str | None:
    """The screen the VM was made with is the app's window."""
    screen, window = ([(m[1], m[2]) for m in ctx.matches(rf"^nav: {what} (\d+)x(\d+)$")] for what in ("the VM's screen", "app window"))
    return None if len(screen) == 1 and screen == window else f"the VM's screen {screen}, the app's window {window}"


SCENARIOS = [
    # each click is one the other app has no view for, so a command that went to the wrong one waits forever. On
    # ios the second app is in front first
    Scenario("first-ends", (LATE, TEXT), targets=BOTH, steps=[
        only("headless-one", wait(LATE_SHOWN, "^text shown$")),
        only("ios", wait("^text shown$")),
        *fills(2),
        *home(2),
        on(1, restore()),
        only("ios", wait(LATE_SHOWN)),
        on(2, fill_in_dump(True)),   # an app that isn't in front answers too
        on(1, fill_in_dump(False)),
        *late_ends(1),
        on(2, restore()),
        only("ios", wait("nav: container shown widgets")),
        wait("^text shown$"),
        *still_filled(2),
    ]),
    Scenario("second-ends", (TEXT, LATE), targets=BOTH, steps=[
        only("headless-one", wait(LATE_SHOWN, "^text shown$")),
        *fills(1, ("headless-one",)),
        only("ios", wait(LATE_SHOWN)),
        *late_ends(2),
        on(1, restore()),
        only("ios", wait("nav: container shown widgets")),
        *fills(1),
        *still_filled(1),
    ]),
    Scenario("both-end", (LATE, Start(source("process"), "dev/dine/process/MainActivity")),
             targets=("headless-one",), steps=[
        wait(LATE_SHOWN),
        on(2, ends(0)),
        *late_ends(1, ("headless-one",)),
        ends(0),
    ]),
    Scenario("code-owner-ends", (OWNER, USER), targets=("headless-one",), steps=[
        *code_shared(),
        on(1, back()), on(1, ends(0)),
        on(2, night(True)),
        on(2, tap("use")), wait("^user: counted to 2$", "^late class of ATLClassLoader$",
                                "^user: night true, for a new context true$"),
    ]),
    Scenario("code-user-ends", (OWNER, USER), targets=("headless-one",), steps=[
        *code_shared(),
        on(2, back()), on(2, ends(0)),
        on(1, tap("look")), wait("^owner: view own, transition own, application made$", "^late class of ATLClassLoader$",
                                 "^owner: query done$"),
    ]),
    # an APK that can't be loaded: its app alone ends, with 1
    Scenario("unreadable", (Start(Apk("not-an-apk", file=Path(__file__)), "none/None"), LATE), targets=("headless-one",),
             steps=[
        wait(LATE_SHOWN),
        on(1, fails("A10", r"java\.io\.IOException: base\.apk is no valid APK \(-101\)",
                    trace=r"^java\.io\.IOException: .* is no valid APK", status=1)),
        logged(r"^atl: app 1 ended: /.*/apps\.py 1$",
               r"^atl: app 2 started: dev\.dine\.dialog$"),
        *late_ends(2, ("headless-one",)),
        ends(1),
    ]),
    Scenario("start-two", LATE, targets=("headless-one",), steps=[
        wait(LATE_SHOWN), start(WIDGETS, TEXT.activity), start(source("watch"), "dev/dine/watch/MainActivity"),
        wait("^atl: app 2 started: ", "^atl: app 3 started: ", "^text shown$", "^watch ready$"),
        *fills(2, ("headless-one",)), on(3, tap("net")), wait("^watch event 1 available$"), *late_ends(1, ("headless-one",)),
    ]),
    # started while the VM is made
    Scenario("tap-early", dataclasses.replace(TEXT, env={"DINE_HOLD_VM": "3"}), targets=("ios",), steps=[
        wait("nav: container shown widgets", "^text shown$"),
        # the app's thread and UIKit's: their lines have no order between them
        in_order("^atl vm held$", "^atl app start ", VM_READY, "^text shown$"), in_order("^atl vm held$", "nav: container shown widgets", VM_READY),
        check(same_size), absent("nav: window size"),
        *fills(1, ("ios",)), *still_filled(1),
    ]),
    Scenario("two-early", dataclasses.replace(LATE, env={"DINE_HOLD_VM": "8"}), targets=("ios",), steps=[
        wait("nav: container shown dialog"), minimize(), wait("nav: container dismissed home"),
        start(WIDGETS, TEXT.activity), wait("nav: container shown widgets", "^text shown$"),
        in_order(r"^atl app start dialog\.apk$", SECOND, VM_READY, "^text shown$"),
        *fills(2, ("ios",)), *home(2, ("ios",)), on(1, restore()), wait("nav: container shown dialog", LATE_SHOWN), *late_ends(1, ("ios",)),
    ]),
    # forbid: the second's Close reaching the first's alert, which has no click listener left after "No"
    Scenario("two-apps", Start(DIALOG, "dev/dine/dialog/LateActivity"), targets=("ios",),
             forbid=("late onClick",), steps=[
        wait("nav: container shown dialog", 'dialog: presented "Late test"'),
        *map(shows, ("Yes", "No", "Later")),
        activate("No"),
        wait("late no kept", 'dialog: presented "Late test"'),
        gone("Later"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
        start(WIDGETS, "dev/dine/widgets/TextActivity", "text"),
        wait(SECOND, "nav: container shown text", "text shown"),
        *(on(2, shows(label)) for label in ("name", "fill")),
        absent("runs already"),   # the second is a new app, not the first brought back
        on(2, activate("long alert")),
        *(on(2, shows(label)) for label in ("Long", "Close")),
        on(2, activate("Close")),
        wait("text long closed"),
        on(2, minimize()),
        wait("nav: container dismissed home", "- onStop - yay!"),
        on(1, restore()),
        wait("nav: dialog runs already: front", "nav: container shown dialog", 'dialog: presented "Late test"'),
        *map(shows, ("Yes", "No")),
        gone("fill"),
        declined("Yes"),
        appearance("light"),   # from light, whatever the phone's own: a dark switch is then a change
        appearance("dark"),
        wait("late night 32", "text night 32"),
        appearance("light"),
        wait("late night 16", "text night 16"),
        appearance("system"),
        back(),
        wait("late done", "nav: container dismissed exit", "atl app main returned 0"),
        on(1, ends(0)),
        on(2, restore()),
        wait("nav: text runs already: front", "nav: container shown text"),
        *(on(2, shows(label)) for label in ("name", "fill")),
        on(2, activate("show")),
        wait('text show ""'),
        # the second starts and its alert closes once, and the first ends once: the restores, the declined Yes and
        # the second's Close repeat none of them
        once(SECOND, "text long closed", "late done"),
        on(2, minimize()),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
]
