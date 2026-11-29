"""The widgets APK's DrawActivity (apks/widgets/): a view drawn through Canvas, invalidated once,
then laid out again at the same size; the bitmap readbacks hold and GTK reports no critical. On
headless each draw's display list and the draw lines match draw.displaylist; on gtk the view's own
replay read back (clips, a PNG, a filtered drawable, a gradient, a stroke, text) holds, and the order
of its draws isn't compared."""

from scenario import Scenario, Start, ends, golden, logged, only, source

SCENARIOS = [
    Scenario("main", Start(source("widgets"), "dev/dine/widgets/DrawActivity", env={"ATL_DUMP_DISPLAYLIST": "1"}),
             targets=("headless", "gtk"), forbid=("Gtk-CRITICAL", "Gsk-CRITICAL", "gtk_snapshot_(push|pop)"), steps=[
        ends(0),
        logged("widgets draw done", "widgets bitmap pixel ffff0000 0$",
               "widgets photo pixels ffff0000 ff00a000 ff0000ff ffffc800$", "widgets blend ok$", "widgets pixels ok$",
               "widgets layers ok$"),
        only("headless", logged("widgets view pixels none: this build draws no views$")),
        only("gtk", logged("widgets view pixels ok scales 1$")),   # gsk at scale 1 only: the phone adds 3
        only("headless", logged('^displaylist:.*text "picture"')),
        only("headless", golden("draw.displaylist", r"^displaylist:.*|widgets draw .*")),
    ]),
]
