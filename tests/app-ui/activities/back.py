# SPDX-License-Identifier: MIT
"""The gtk agent's back replies what Android's Back closed, for each kind it names and for a Back that
closes nothing (gtk only)."""

import re

from scenario import Scenario, Start, activate, back, insert, replied, shows, source, wait

DIALOGS, ACTIVITIES, POPUPS = (source(name) for name in ("dialogs", "activities", "popups"))


def closes(what: str | None) -> list:
    return [back(), replied(result=what)]


def gtk(name: str, start: Start, steps: list, **kw) -> Scenario:
    return Scenario(name, start, targets=("gtk",), steps=steps, **kw)


SCENARIOS = [
    gtk("back-menu", Start(POPUPS, "dev/dine/popups/MenuActivity"), [
        wait("menu activity created"),
        activate("menu"),
        wait("menu shown"),
        *closes("menu"),
        wait("menu dismissed"),
    ]),
    # an AutoCompleteTextView's drop-down, a window that isn't a Dialog's, takes Back before the IME
    gtk("back-drop-down", Start(POPUPS, "dev/dine/popups/PopupActivity"), [
        wait("popup activity created"),
        insert("fruit", "ap"),
        wait("actv dropdown shown"),
        *closes("window"),
        wait("actv dropdown dismissed"),
    ]),
    gtk("back-dialog", Start(DIALOGS, "dev/dine/dialogs/OutsideActivity"), [
        wait("outside shown"),
        *closes("dialog"),
        wait("outside dismissed"),
    ]),
    # an alert that can't be canceled: Back closes nothing, the alert stays
    gtk("back-modal-dialog", Start(DIALOGS, "dev/dine/dialogs/ModalActivity"), lines=(re.compile("modal canceled"),), steps=[
        shows("Done"),
        *closes(None),
        shows("Done", timeout=0),
    ]),
    # Back on the root activity would end ATL on gtk, so Back here finishes the one over it
    gtk("back-activity", Start(ACTIVITIES, "dev/dine/activities/TouchTapActivity"), [
        wait("nav: U onResume"),
        activate("go"),
        wait("nav: Q onResume"),
        *closes("activity"),
        wait("nav: U onResume"),
    ]),
]
