# SPDX-License-Identifier: MIT
"""The graphics APK's DrawActivity (apks/graphics/): a view drawn through Canvas, invalidated once,
then laid out again at the same size; GTK reports no critical. On headless each draw's display list
and the draw lines match draw.displaylist."""

from scenario import Scenario, Start, ends, golden, logged, only, source


SCENARIOS = [
    Scenario("draw", Start(source("graphics"), "dev/dine/graphics/DrawActivity", env={"ATL_DUMP_DISPLAYLIST": "1"}),
             targets=("headless", "gtk"), forbid=("Gtk-CRITICAL", "Gsk-CRITICAL", "gtk_snapshot_(push|pop)"), steps=[
        ends(0),
        logged("graphics draw done"),
        only("headless", logged('^displaylist:.*text "picture"')),
        only("headless", golden("draw.displaylist", r"^displaylist:.*|graphics draw .*")),
    ]),
]
