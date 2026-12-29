# SPDX-License-Identifier: MIT
"""The graphics APK's DrawActivity (apks/graphics/): a view drawn through Canvas, invalidated once,
then laid out again at the same size; the bitmap readbacks hold and GTK reports no critical. On
headless each draw's display list and the draw lines match draw.displaylist; on gtk the view's own
replay read back (clips, a PNG, a filtered drawable, a gradient, a stroke, text) holds, and the order
of its draws isn't compared."""

from scenario import Scenario, Start, check, ends, golden, logged, minimize, only, source, wait


def paced(ctx) -> str | None:
    """DrawStayActivity's self-invalidating bar: at most one draw pass per frame of the 60 Hz display."""
    m = ctx.matches(r"graphics spin (\d+) in (\d+) ms")
    if not m:
        return 'no "graphics spin" line'
    draws, ms = int(m[0][1]), int(m[0][2])
    return f"{draws} draws in {ms} ms: more than one per frame" if draws * 1000 > 65 * ms else None


SCENARIOS = [
    Scenario("draw", Start(source("graphics"), "dev/dine/graphics/DrawActivity", env={"ATL_DUMP_DISPLAYLIST": "1"}),
             targets=("headless", "gtk"), forbid=("Gtk-CRITICAL", "Gsk-CRITICAL", "gtk_snapshot_(push|pop)"), steps=[
        ends(0),
        logged("graphics draw done", "graphics bitmap pixel ffff0000 0$",
               "graphics photo pixels ffff0000 ff00a000 ff0000ff ffffc800$", "graphics blend ok$", "graphics pixels ok$",
               "graphics layers ok$"),
        only("headless", logged("graphics view pixels none: this build draws no views$")),
        only("gtk", logged("graphics view pixels ok scales 1$")),   # gsk at scale 1 only: the phone adds 3
        only("headless", logged('^displaylist:.*text "picture"')),
        only("headless", golden("draw.displaylist", r"^displaylist:.*|graphics draw .*")),
    ]),
    # the bitmap redraws start when the draws are done, before the spin; view pixels: the replay of the view's list
    # read back; metrics: Paint against the labels. forbid: a failed metrics or view pixels check
    Scenario("draw-stay", Start(source("graphics"), "dev/dine/graphics/DrawStayActivity"), targets=("ios",),
             forbid=("graphics metrics failed", r"graphics view pixels (?!ok\b)"), steps=[
        wait("graphics bitmap pixel ffff0000 0", "graphics pixels ok", "graphics blend ok", "graphics layers ok",
             "graphics view pixels ok scales 1 3", "graphics draw 3", "graphics draw done", "graphics metrics ok",
             "graphics bitmap redraw done"),
        wait(r"graphics spin \d+ in \d+ ms"),
        check(paced),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
]
