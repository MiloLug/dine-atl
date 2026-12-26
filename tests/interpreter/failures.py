# SPDX-License-Identifier: MIT
"""The failures APK (apks/failures/): the log line and the report of a failure, made through a test hook while
the app goes on; reports of an OutOfMemoryError with the heap still full; a NativeActivity whose library isn't
there."""

import re

from scenario import Scenario, Start, check, ends, logged, only, source, wait

FAILURES = source("failures")
FAILED = r"^atl: app failed: "
TRACE = r"^\tat "
SUMMARY = r"^report summary: java\.lang\.OutOfMemoryError: Failed to allocate "


def without_reserve(ctx) -> str | None:
    lines = ctx.lines[ctx.lines.index("heap without the reserve"):]
    for pattern in ("^report code: A02$", SUMMARY, "^report no stack trace: "):
        if not any(re.search(pattern, line) for line in lines):
            return f"the report made without the reserve has no line {pattern!r}"
    return None


SCENARIOS = [
    Scenario("report", Start(FAILURES, "dev/dine/failures/ReportActivity"), targets=("headless", "gtk", "ios"),
             allow=(FAILED,), steps=[
        wait(r"^atl: app failed: A01 dev\.dine\.failures: java\.lang\.IllegalStateException: reported$",
             r"^report file \d{8}-\d{6}-\d{3}-A01-dev\.dine\.failures\.txt$",
             "^report code: A01$", "^report failure: uncaught exception$", "^report app: Failures 😀$",
             r"^report package: dev\.dine\.failures$", r"^report version: 2\.5 ñ$",
             r"^report time: \d{4}-\d\d-\d\d \d\d:\d\d:\d\d [+-]\d{4}$", "^report thread: main$",
             r"^report summary: java\.lang\.IllegalStateException: reported$",
             r"^report \tat dev\.dine\.failures\.ReportActivity\.run\("),
        only("ios", wait("nav: container dismissed exit")),
        ends(0),
    ]),
    # a small heap, to be full soon
    Scenario("full-heap", Start(FAILURES, "dev/dine/failures/FullHeapActivity", vm_args=("-Xmx64m",)), allow=(FAILED,), steps=[
        ends(0),
        logged(*(line for name in ("first", "second") for line in (
            f"^heap {name}$", "^report code: A02$", SUMMARY,
            r"^report java\.lang\.OutOfMemoryError: Failed to allocate ",
            r"^report \tat dev\.dine\.failures\.FullHeapActivity\.fill\("))),
        check(without_reserve),
    ]),
    Scenario("no-library", Start(FAILURES, "android/app/NativeActivity"), targets=("gtk",),
             allow=(TRACE, "UnsatisfiedLinkError", "hacky_uncaught_exception_handler"), steps=[
        ends(10),
        logged("IllegalArgumentException: Unable to find native library absent at ",
               r"UnsatisfiedLinkError: .*/libabsent\.so doesn't exist$"),
    ]),
]
