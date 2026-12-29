# SPDX-License-Identifier: MIT
"""The jit APK (apks/jit/), started without `-Xint`, as a desktop entry starts an app: ART's JIT is on,
and compiled code gets its NullPointerExceptions, StackOverflowErrors and garbage collections right.
`-verbose:jit` has to show the code of the three methods before the app uses them."""

from scenario import Scenario, Start, check, ends, logged, source


def compiled_first(ctx) -> str | None:
    before = ctx.lines[:ctx.lines.index("jit warm")]
    for method in ("nullChecks", "depth", "sum"):
        if not any(line.startswith(f"JIT added (osr=false) int dev.dine.jit.MainActivity.{method}(") for line in before):
            return f'{method} wasn\'t compiled before "jit warm"'
    return None


SCENARIOS = [
    # one_process: that build never compiles, only its interpreter can stop an app's threads
    Scenario("main", Start(source("jit"), "dev/dine/jit/MainActivity", jit=True, vm_args=("-verbose:jit",)),
             targets=("headless", "gtk"), one_process=False, steps=[
        ends(0),
        logged("^jit null checks 100$", "^jit overflows 3$", "^jit sums 20$"),
        check(compiled_first),
    ]),
]
