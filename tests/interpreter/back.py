# SPDX-License-Identifier: MIT
"""The gtk agent's back replies what Android's Back closed, for each kind it names and for a Back that
closes nothing (gtk only)."""

import re

from scenario import Scenario, Start, activate, back, insert, replied, shows, source, wait

DIALOG, NAV, WINDOWS = (source(name) for name in ("dialog", "nav", "windows"))


def closes(what: str | None) -> list:
    return [back(), replied(result=what)]


def gtk(name: str, start: Start, steps: list, **kw) -> Scenario:
    return Scenario(name, start, targets=("gtk",), steps=steps, **kw)


SCENARIOS = [
    gtk("menu", Start(WINDOWS, "dev/dine/windows/MenuActivity"), [
        wait("menu activity created"),
        activate("menu"),
        wait("menu shown"),
        *closes("menu"),
        wait("menu dismissed"),
    ]),
    # an AutoCompleteTextView's drop-down, a window that isn't a Dialog's, takes Back before the IME
    gtk("drop-down", Start(WINDOWS, "dev/dine/windows/PopupActivity"), [
        wait("popup activity created"),
        insert("fruit", "ap"),
        wait("actv dropdown shown"),
        *closes("window"),
        wait("actv dropdown dismissed"),
    ]),
    gtk("dialog", Start(DIALOG, "dev/dine/dialog/OutsideActivity"), [
        wait("outside shown"),
        *closes("dialog"),
        wait("outside dismissed"),
    ]),
    # an alert that can't be canceled: Back closes nothing, the alert stays
    gtk("modal-dialog", Start(DIALOG, "dev/dine/dialog/ModalActivity"), lines=(re.compile("modal canceled"),), steps=[
        shows("Done"),
        *closes(None),
        shows("Done", timeout=0),
    ]),
    # Back on the root activity would end ATL on gtk, so Back here finishes the one over it
    gtk("activity", Start(NAV, "dev/dine/nav/TouchTapActivity"), [
        wait("nav: U onResume"),
        activate("go"),
        wait("nav: Q onResume"),
        *closes("activity"),
        wait("nav: U onResume"),
    ]),
]
