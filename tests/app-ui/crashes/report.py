# SPDX-License-Identifier: MIT
"""The crashes-report APK (apks/crashes-report/): the log line and the report of a failure, made through a test hook while
the app goes on; reports of an OutOfMemoryError with the heap still full; a NativeActivity whose library isn't
there; on gtk, the crash window, which opens in a process of its own once the app's has ended, asked for by a
hook and by crashes on the main thread and another, of an app started by hand and by its desktop entry."""

import re
import sys

from scenario import SUITE, Scenario, Start, activate, check, ends, fails, logged, only, pause, source, wait

FAILURES = source("crashes-report")
FAILED = r"^atl: app failed: "
SUMMARY = r"^report summary: java\.lang\.OutOfMemoryError: Failed to allocate "


def without_reserve(ctx) -> str | None:
    lines = ctx.lines[ctx.lines.index("heap without the reserve"):]
    for pattern in ("^report code: A02$", SUMMARY, "^report no stack trace: "):
        if not any(re.search(pattern, line) for line in lines):
            return f"the report made without the reserve has no line {pattern!r}"
    return None


def not_open_yet(ctx) -> str | None:
    return "the crash window is open while the app runs" if ctx.session.crash_agent.exists() else None


def crash_window(*shown: str, close: str = "Close"):
    return check(lambda ctx: ctx.session.close_crash_window(*shown, close=close))


def kill(ctx) -> None:
    ctx.session.atl.proc.kill()


def crash_start(locale: str, switch: str = "1") -> Start:
    # ATL sets LC_ALL in its own process
    return Start(FAILURES, "dev/dine/crashesreport/CrashWindowActivity",
                 env={"ATL_CRASH_WINDOW": switch, "LC_ALL": locale, "LANGUAGE": ""})


ENGLISH = ("Failures 😀 has stopped", "The app closed because of an error.", "A01", "Details", "Copy", "Close")
SPANISH = ("Failures 😀 se ha detenido", "La aplicación se ha cerrado debido a un error.", "A01", "Detalles", "Copiar", "Cerrar")
STARTED = "crash window started true$"
DESKTOP = (sys.executable, str(SUITE / "desktop/launch.py"), "dev.dine.crashes")   # wrap

SCENARIOS = [
    Scenario("report", Start(FAILURES, "dev/dine/crashesreport/ReportActivity"), targets=("headless", "gtk", "ios"),
             allow=(FAILED,), steps=[
        wait(r"^atl: app failed: A01 dev\.dine\.crashesreport: java\.lang\.IllegalStateException: reported$",
             r"^report file \d{8}-\d{6}-\d{3}-A01-dev\.dine\.crashesreport\.txt$",
             "^report code: A01$", "^report failure: uncaught exception$", "^report app: Failures 😀$",
             r"^report package: dev\.dine\.crashesreport$", r"^report version: 2\.5 ñ$",
             r"^report time: \d{4}-\d\d-\d\d \d\d:\d\d:\d\d [+-]\d{4}$", "^report thread: main$",
             r"^report summary: java\.lang\.IllegalStateException: reported$",
             r"^report \tat dev\.dine\.crashesreport\.ReportActivity\.run\("),
        only("ios", wait("nav: container dismissed exit")),
        ends(0),
    ]),
    # a small heap, to be full soon
    Scenario("full-heap", Start(FAILURES, "dev/dine/crashesreport/FullHeapActivity", vm_args=("-Xmx64m",)), allow=(FAILED,), steps=[
        ends(0),
        logged(*(line for name in ("first", "second") for line in (
            f"^heap {name}$", "^report code: A02$", SUMMARY,
            r"^report java\.lang\.OutOfMemoryError: Failed to allocate ",
            r"^report \tat dev\.dine\.crashesreport\.FullHeapActivity\.fill\("))),
        check(without_reserve),
    ]),
    Scenario("no-library", Start(FAILURES, "android/app/NativeActivity"), targets=("gtk",),
             steps=[
        fails("A09", ".*libabsent.*", "main"),
        logged("IllegalArgumentException: Unable to find native library absent at ",
               r"UnsatisfiedLinkError: .*/libabsent\.so doesn't exist$"),
    ]),
    Scenario("window", crash_start("en_US.UTF-8"), targets=("gtk",), allow=(FAILED,), steps=[
        activate("Show"), wait(STARTED), pause(3), check(not_open_yet),
        activate("End"), ends(10), crash_window(*ENGLISH),
    ]),
    Scenario("window-spanish", crash_start("es_ES.UTF-8"), targets=("gtk",), allow=(FAILED,), steps=[
        activate("Show"), wait(STARTED), activate("End"), ends(10), crash_window(*SPANISH, close="Cerrar"),
    ]),
    Scenario("window-unreadable", crash_start("en_US.UTF-8"), targets=("gtk",), allow=(FAILED,), steps=[
        activate("Show"), wait(STARTED), activate("Delete the report"), wait("report deleted true$"),
        activate("End"), ends(10), crash_window(*ENGLISH),
    ]),
    *(Scenario(f"window-{by}{where}", Start(source("crashes"), f"dev/dine/crashes/{activity}", wrap=wrap,
                                           env={"ATL_CRASH_WINDOW": "1", "LC_ALL": "en_US.UTF-8", "LANGUAGE": ""}),
               targets=("gtk",), steps=[
        fails("A01", rf"(?:java\.lang\.RuntimeException: Unable to .*: )?java\.lang\.IllegalStateException: crash in {what}", thread),
        crash_window("crashes has stopped", "The app closed because of an error.", "A01", "Details", "Copy", "Close"),
    ]) for by, wrap in (("", ()), ("desktop-", DESKTOP))
       for where, activity, what, thread in (("main", "CreateActivity", "onCreate", "main"),
                                             ("thread", "ThreadActivity", "a thread", r"Thread-\d+"))),
    # the window doesn't wait for ever for a process that never ends
    Scenario("window-hung-exit", crash_start("en_US.UTF-8"), targets=("gtk",), allow=(FAILED,), steps=[
        activate("Show"), wait(STARTED), activate("Hang at the end"), wait("hook runs$"),
        crash_window(*ENGLISH), check(kill), ends(-9),
    ]),
    Scenario("window-off", crash_start("en_US.UTF-8", switch="0"), targets=("gtk",), allow=(FAILED,), steps=[
        activate("Show"), wait("crash window started false$"), activate("End"), ends(10),
    ]),
]
