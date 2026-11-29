"""demo_app (third-party, docs/first-run.md): the first layout's view tree vs the golden, also at 480
dpi, where sp, dp and px differ. Its frame is Theme.DeviceDefault's: its minSdk, 19, is below ATL's level."""

from scenario import Scenario, Start, logged, third_party, tree

DEMO = third_party("demo_app.apk")
ACTIVITY = "com/example/demo_application/MainActivity"
# the build dir's own lib, not the installed one: RUN_FROM_BUILDDIR resolves java.library.path to ./
CHECKS = logged(r'Added shared library "(\./|{build}/)libtranslation_layer_main\.so"', r"- onResume - yay!",
                r"^window: frame #ff1a1b20$")


def start(**kw) -> Start:
    return Start(DEMO, ACTIVITY, env={"ATL_DUMP_VIEWTREE": "1"}, vm_args=("-verbose:jni",), **kw)


SCENARIOS = [
    Scenario("main", start(), [tree(golden="demo_app.viewtree"), CHECKS]),
    Scenario("main-480", start(dpi=480), [tree(golden="demo_app.480.viewtree"), CHECKS]),
]
