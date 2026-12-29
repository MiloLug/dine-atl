# SPDX-License-Identifier: MIT
"""The controls APK's PickersActivity (gtk, where these have natives): the app's own changes of a
Spinner, a SeekBar, a DatePicker and a TimePicker reach their listeners as AOSP's do, and a click
opens the Spinner's list with the adapter's rows."""

import re

from scenario import Scenario, Start, expect, source


SCENARIOS = [
    Scenario("pickers", Start(source("controls"), "dev/dine/controls/PickersActivity"), targets=("gtk",),
             lines=(re.compile(r"^pickers "),), steps=[
        expect("pickers theme popup", "pickers item 0 Mercury", "pickers sizes true",
               "pickers date 2023-2-3", "pickers date is 2023-2-3", "pickers time 23:40",
               "pickers time 23:5", "pickers slider 4 false", "pickers item 2 A long name for Earth",
               "pickers list bound 7"),
    ]),
]
