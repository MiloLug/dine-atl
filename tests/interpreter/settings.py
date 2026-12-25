# SPDX-License-Identifier: MIT
"""The widgets APK's settings and notifications (apks/widgets/). SettingsActivity is a PreferenceActivity
from XML: a tap on a row's title toggles its CheckBox and saves it, and enables the switch row that depends
on it. SliderActivity's SeekBarPreference (gtk, where SeekBar has natives) shows and saves. NotifyActivity
(gtk) posts to desktop/fake_notifications.c on a private bus: tags keep notifications apart, a player and a plain
notification under one id replace each other, any manager cancels, an ongoing one goes with the app, a foreground
service's with the service, and one shows without an icon that the desktop can't read."""

import re
from pathlib import Path

from scenario import Scenario, Start, activate, at, dump, ends, expect, shows, source, touch, wait

WIDGETS = source("widgets")
SETTINGS = "dev/dine/widgets/SettingsActivity"
HERE = Path(__file__).parent
PRIVATE_BUS = ("dbus-run-session", f"--config-file={HERE / 'private-bus.conf'}", "--",
               str(HERE.parents[2] / "out/linux/build/dine-atl/fake_notifications"))


def start(activity: str) -> Start:
    return Start(WIDGETS, f"dev/dine/widgets/{activity}", env={"ATL_DUMP_VIEWTREE": "1"})


def box(*states: str):
    """The box's states; the dependent row is disabled unless it is checked."""
    def check(ctx) -> str | None:
        got = ctx.tree.find(cls="android.widget.CheckBox").states, ctx.tree.find(text="Loud").states
        want = states, () if states else ("disabled",)
        return None if got == want else f"the box and the row below are {got}, want {want}"
    return dump(check=check)


def tap(title: str) -> list:
    return [touch("down", 0, at(title)), touch("up", 0, at(title))]


def slider(ctx) -> str | None:
    seek = ctx.tree.find(cls="SeekBar")
    return None if seek.w > 100 and seek.h > 0 else f"the slider is {seek.w}x{seek.h}"


SCENARIOS = [
    Scenario("main", start("SettingsActivity"), lines=(re.compile(r"^settings (?!shown)"),), targets=("headless", "gtk"), steps=[
        wait("settings shown"),
        box(),
        *tap("Sync now"),
        expect("settings sync true"),
        box("checked"),
        *tap("Loud"),
        expect("settings loud true"),
        *tap("Sync now"),
        expect("settings sync false"),
        box(),
    ]),
    Scenario("main-ios", Start(WIDGETS, SETTINGS), targets=("ios",), steps=[
        wait("settings shown"),
        shows("Sync now"),
        activate("Sync now"),
        wait("settings sync true"),
        activate("Loud"),
        wait("settings loud true"),
    ]),
    Scenario("slider", start("SliderActivity"), targets=("gtk",), steps=[
        wait("slider saved 7"),
        dump(check=slider),
    ]),
    Scenario("notifications", Start(WIDGETS, "dev/dine/widgets/NotifyActivity", wrap=PRIVATE_BUS), targets=("gtk",),
             lines=(re.compile(r"^desktop: "), re.compile(r"^notify step ")), steps=[
        expect("notify step a", "desktop: notify 1 new first",
               "notify step b", "desktop: notify 2 new second",
               "notify step replace b", "desktop: notify 2 replaces second again",
               "notify step cancel a", "desktop: close 1",
               "notify step player", "desktop: player dev.dine.widgets shown",
               "notify step cancel player", "desktop: player dev.dine.widgets gone",
               "notify step player again", "desktop: player dev.dine.widgets shown",
               "notify step plain for player"),
        # the player and the notifications take different ways to the bus: in either order
        wait("^desktop: player dev.dine.widgets gone$", "^desktop: notify 3 new third$"),
        expect("notify step player for plain"),
        wait("^desktop: player dev.dine.widgets shown$", "^desktop: close 3$"),
        expect("notify step cancel all"),
        wait("^desktop: player dev.dine.widgets gone$", "^desktop: close 2$"),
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
