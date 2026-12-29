# SPDX-License-Identifier: MIT
"""demo_app (third-party, docs/first-run.md): the first layout's view tree vs the golden, also at 480
dpi, where sp, dp and px differ. Its frame is Theme.DeviceDefault's: its minSdk, 19, is below ATL's level."""

from dine.viewtree import shape_problem
from scenario import GOLDENS, Scenario, Start, logged, minimize, shows, third_party, tree, wait

DEMO = third_party("demo_app.apk")
ACTIVITY = "com/example/demo_application/MainActivity"
# the build dir's own lib, not the installed one: RUN_FROM_BUILDDIR resolves java.library.path to ./
CHECKS = logged(r'Added shared library "(\./|{build}/)libtranslation_layer_main\.so"', r"- onResume - yay!",
                r"^window: frame #ff1a1b20$")


def start(**kw) -> Start:
    return Start(DEMO, ACTIVITY, env={"ATL_DUMP_VIEWTREE": "1"}, vm_args=("-verbose:jni",), **kw)


def shape(ctx) -> str | None:
    """The phone's first layout against the golden's shape: its sizes are the phone's."""
    return shape_problem("\n".join(line for line in ctx.lines if line.startswith("viewtree:")),
                         (GOLDENS / "demo_app.viewtree").read_text())


SCENARIOS = [
    Scenario("real-app", start(), [tree(golden="demo_app.viewtree"), CHECKS]),
    Scenario("real-app-480", start(dpi=480), [tree(golden="demo_app.480.viewtree"), CHECKS]),
    # logged, not wait: tree() reads past both (onResume precedes the first layout, the container line comes first)
    Scenario("real-app-ios", Start(DEMO, ACTIVITY), targets=("ios",), steps=[
        tree(check=shape),
        logged("onResume", "nav: container shown demo_app"),
        *map(shows, ("hello PoC world!", "second one (static)")),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
]
