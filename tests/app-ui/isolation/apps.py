# SPDX-License-Identifier: MIT
"""Two apps in one VM: each gets its own commands and answers, a night change reaches both, one's end leaves
the other, and the process ends with the first status that isn't 0."""

from scenario import (Scenario, Start, absent, activate, appearance, back, check, declined, dump, ends, gone, home,
                      logged, minimize, night, on, only, restore, shows, source, start, tap, wait)
from shared import BOTH, LATE, LATE_SHOWN, TEXT, fills, late_ends, still_filled

OWNER = Start(source("isolation-lib"), "dev/dine/isolationlib/MainActivity")
USER = Start(source("isolation-lib-user"), "dev/dine/isolationlibuser/MainActivity")   # loads the owner's code
SECOND = r"^atl app start text\.apk$"   # artbridge's


def once(*patterns: str):
    """Each pattern matches one line read so far."""
    def fn(ctx) -> str | None:
        for p in patterns:
            if len(got := [m.string for m in ctx.matches(p)]) != 1:
                return f"lines matching {p!r}: {got}, want one"
        return None
    return check(fn)


def fill_in_dump(there: bool):
    """The dump is of the text app (there), or of the other one."""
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
        only("ios", wait("nav: container shown text")),
        wait("^text shown$"),
        *still_filled(2),
    ]),
    Scenario("second-ends", (TEXT, LATE), targets=BOTH, steps=[
        only("headless-one", wait(LATE_SHOWN, "^text shown$")),
        *fills(1, ("headless-one",)),
        only("ios", wait(LATE_SHOWN)),
        *late_ends(2),
        on(1, restore()),
        only("ios", wait("nav: container shown text")),
        *fills(1),
        *still_filled(1),
    ]),
    Scenario("both-end", (LATE, Start(source("isolation"), "dev/dine/isolation/MainActivity")),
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
    # forbid: the second's Close reaching the first's alert, which has no click listener left after "No"
    Scenario("two-apps", LATE, targets=("ios",),
             forbid=("late onClick",), steps=[
        wait("nav: container shown dialogs", 'dialog: presented "Late test"'),
        *map(shows, ("Yes", "No", "Later")),
        activate("No"),
        wait("late no kept", 'dialog: presented "Late test"'),
        gone("Later"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
        start(TEXT.apk, TEXT.activity, "text"),
        wait(SECOND, "nav: container shown text", "text shown"),
        *(on(2, shows(label)) for label in ("name", "fill")),
        absent("runs already"),   # the second is a new app, not the first brought back
        on(2, activate("alert")),
        *(on(2, shows(label)) for label in ("Text's own", "Close")),
        on(2, activate("Close")),
        wait("text alert closed"),
        on(2, minimize()),
        wait("nav: container dismissed home", "- onStop - yay!"),
        on(1, restore()),
        wait("nav: dialogs runs already: front", "nav: container shown dialogs", 'dialog: presented "Late test"'),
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
        once(SECOND, "text alert closed", "late done"),
        on(2, minimize()),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
]
