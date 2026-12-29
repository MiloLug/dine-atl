# SPDX-License-Identifier: MIT
"""The controls APK's settings (apks/controls/). SettingsActivity is a PreferenceActivity from XML:
a tap on a row's title toggles its CheckBox and saves it, and enables the switch row that depends on
it. SliderActivity's SeekBarPreference (gtk, where SeekBar has natives) shows and saves.
`settings-ios`: the same rows under a finger."""

import re

from scenario import Scenario, Start, at, check, dump, expect, finger, seek, shows, source, touch, wait
from shared import want

SETTINGS = "dev/dine/controls/SettingsActivity"


def start(activity: str) -> Start:
    return Start(source("controls"), f"dev/dine/controls/{activity}", env={"ATL_DUMP_VIEWTREE": "1"})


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
    Scenario("settings", start("SettingsActivity"), lines=(re.compile(r"^settings (?!shown)"),), targets=("headless", "gtk"), steps=[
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
    Scenario("slider", start("SliderActivity"), targets=("gtk",), steps=[
        wait("slider saved 7"),
        dump(check=slider),
    ]),
    Scenario("settings-ios", Start(source("controls"), SETTINGS), targets=("ios",), lines=(re.compile(r"^settings (?!shown)"),), steps=[
        wait("viewtree: end"),
        shows("Sync now"),
        finger(at("Loud")),   # its switch waits for the row above it
        finger(at("Sync now")),
        expect("settings sync true"),
        finger(at("Loud")),
        expect("settings loud true"),
    ]),
]
