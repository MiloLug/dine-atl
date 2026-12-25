# SPDX-License-Identifier: MIT
"""The views APK (apks/views/), under MALLOC_PERTURB_ (a free that corrupts the heap likely
crashes): MainActivity removes, re-adds and collects views, a dialog and drawables, then finishes.
On headless the first layout's tree and the view, dialog and drawable frees are checked, and the -c
rows dump the tree after a laid-out view's removal, a translation alone, a dialog dismissed from
another's measure, and a view in each state the dump words. On gtk: the dialog's free and the gsk
drawables', a nine-patch and a StateListDrawable among them, a layout() from a layout listener, and
the toolkit's sensitivity of views taken out of a hidden parent.
On both, the colours of pressed, selected and activated views' selectors."""

import re

from scenario import Scenario, Start, check, dump, ends, golden, logged, only, replied, source, state, wait

VIEWS = source("views")
PERTURB = {"MALLOC_PERTURB_": "85"}


def drawables(ctx) -> str | None:
    # the anonymous Drawable, the StateListDrawable and its nine-patch
    return None if ctx.lines.count("drawablefreed: record") >= 3 else "not three drawables freed"


def screen_on(ctx) -> str | None:
    # finish() clears it too: the row's removal must have, before "views widgets"
    got = [line.removeprefix("host: ") for line in ctx.lines
           if re.fullmatch(r"host: keep screen on [01]", line) or line == "views widgets"]
    if got != ["keep screen on 1", "keep screen on 0", "views widgets"]:
        return f"keep screen on not sent, then cleared by the row's removal: {got}"
    return None


def dumped(name: str, activity: str, marker: str) -> Scenario:
    return Scenario(name, Start(VIEWS, f"dev/dine/views/{activity}", env=PERTURB), steps=[
        wait(f"^{re.escape(marker)}$"),
        dump(golden=f"views-{name}.viewtree"),
    ])


SCENARIOS = [
    Scenario("main", Start(VIEWS, "dev/dine/views/MainActivity", env={**PERTURB, "ATL_DUMP_VIEWTREE": "1"}),
             targets=("headless", "gtk"), steps=[
        ends(0),
        logged("views done", "views ui mode type 1$", "views row attached true$", "views row detached$",
               "views matrix 0,1 paint 2.0$", "views widgets$", "views drawables$",
               "views createFromPath missing: true$", "^dialogfreed:$"),
        only("headless", golden("views.viewtree", r"^viewtree:.*")),
        only("headless", logged("^viewfreed: android.widget.LinearLayout$")),
        only("headless", check(drawables)),
        only("headless", check(screen_on)),
        only("headless", logged("^window: frame .* fullscreen$")),
        only("headless", logged(*(f'^viewfreed: android.widget.TextView "{t}"$' for t in "xydc"))),
        # the container that holds the nine-patch must go first: a ContainerPaintable line alone doesn't show it
        only("gtk", logged(*(f"^drawablefreed: {kind}$" for kind in
                             ("JavaPaintable", "NinePatchPaintable", "ContainerPaintable")))),
    ]),
    dumped("removed", "RemovedActivity", "views removed"),
    dumped("translated", "TranslateActivity", "views translated"),
    dumped("roots", "RootsActivity", "views roots dismissed true"),
    Scenario("state", Start(VIEWS, "dev/dine/views/StateActivity", env=PERTURB), targets=("headless", "gtk"), steps=[
        wait("^views state$"),
        logged("^views state pressed ff00c000$", "^views state selected ff0000c0$", "^views state activated ffc00000$"),
        only("headless", dump(golden="views-state.viewtree")),
    ]),
    # a listener's layout() reads back at once and runs no further layout pass
    Scenario("relayout", Start(VIEWS, "dev/dine/views/RelayoutActivity", env=PERTURB), targets=("gtk",), steps=[
        wait("^views relayout layouts "),
        logged("^views relayout 10,20,50,60$", r"^views relayout layouts (\d+) \1$"),
    ]),
    # a view out of a hidden parent is enabled again wherever it goes; a disabled view and a hidden
    # parent's child stay insensitive, which GTK draws dimmed
    Scenario("reparent", Start(VIEWS, "dev/dine/views/ReparentActivity", env=PERTURB), targets=("gtk",), steps=[
        wait("^views reparented$"),
        *(s for label, on in (("scrolled", True), ("scrolled off", False), ("grouped", True), ("moved", True),
                              ("off", False), ("enabled later", True), ("window", True), ("popup", True),
                              ("under hidden", False))
          for s in (state(label), replied(sensitive=on))),
    ]),
    # c was laid out before its free: a later layout pass walks the records without it. forbid: a line naming a
    # native the frees call
    Scenario("main-ios", Start(VIEWS, "dev/dine/views/MainActivity"), targets=("ios",),
             forbid=("native_1destructor", "native_1removeView", "nativeDestroy", "native_1unref"), steps=[
        wait("dialogfreed:", "drawablefreed:", 'viewfreed: android.widget.TextView "c"', "views row attached true",
             "views matrix 0,1 paint 2.0", "nav: frame fullscreen true", "views widgets", "views done",
             "nav: container dismissed exit"),
        ends(0),
    ]),
]
