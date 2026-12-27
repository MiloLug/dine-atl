# SPDX-License-Identifier: MIT
"""The crash APK (apks/crash/), with CheckJNI on. A throw where an exception ends an Android app
(onCreate, onResume, a posted Runnable, the onCreate of an activity another one started, onLayout,
onPause and onDestroy inside a finish, a thread of its own) ends the app through the thread's uncaught handler with exit 10,
one report and no CheckJNI abort; one where ATL prints the exception and goes on (a view's onMeasure, its onDraw)
leaves the app running to a later message and ATL exits 0; an app's own uncaught handler that
returns still ends the app with exit 10 and the report, and the built-in one doesn't run; so does one that throws, with its
exception in the log, and one that returns while a shutdown hook waits for the dying thread. The built-in
handler runs no shutdown hook."""

import re

from scenario import Scenario, Start, check, ends, logged, source

CRASH = source("crash")
TRACE = r"^\tat "
HANDLER = "FATAL EXCEPTION: "
FAILED = "^atl: app failed: "
CHECKJNI = r"^crash checkjni true$"
TARGETS = ("headless", "ios")
RETURNED = r"^atl (app )?main returned 10$"   # Dine's line of the end


def start(activity: str) -> Start:
    return Start(CRASH, f"dev/dine/crash/{activity}")


def thrown(where: str) -> str:
    return f"IllegalStateException: crash in {re.escape(where)}"


def reported(message: str) -> tuple:
    return (logged(rf"{FAILED}A01 dev\.dine\.crash: java\.lang\.IllegalStateException: {re.escape(message)}$"),
            check(lambda ctx: None if len(ctx.matches(FAILED)) == 1 else "want one report"))


ENDING = [("create", "CreateActivity", "onCreate"), ("resume", "ResumeActivity", "onResume"),
          ("post", "PostActivity", "a posted Runnable"), ("start", "StartActivity", "onCreate"),
          ("layout", "LayoutActivity", "onLayout"), ("pause", "PauseActivity", "onPause"),
          ("destroy", "DestroyActivity", "onDestroy"), ("thread", "ThreadActivity", "a thread")]
SURVIVING = [("measure", "MeasureActivity", "onMeasure"), ("draw", "DrawActivity", "onDraw")]

SCENARIOS = [
    *(Scenario(name, start(activity), targets=TARGETS, allow=(TRACE, HANDLER, FAILED, RETURNED), forbid=("JNI DETECTED ERROR",), steps=[
        ends(10),
        logged(CHECKJNI, HANDLER, thrown(where)),
        *reported(f"crash in {where}"),
    ]) for name, activity, where in ENDING),
    *(Scenario(name, start(activity), allow=(TRACE,), forbid=("JNI DETECTED ERROR", HANDLER), steps=[
        ends(0),
        logged(CHECKJNI, thrown(where), r"^atl: app exception cleared:$", rf"^crash survived {re.escape(where)} true$"),
    ]) for name, activity, where in SURVIVING),
    Scenario("handler", start("HandlerActivity"), targets=TARGETS, allow=(FAILED, RETURNED), forbid=("JNI DETECTED ERROR", HANDLER), steps=[
        ends(10),
        logged(CHECKJNI, r"^crash handled crash under a handler$"),
        *reported("crash under a handler"),
    ]),
    Scenario("throwing-handler", start("ThrowingHandlerActivity"), allow=(TRACE, FAILED),
             forbid=("JNI DETECTED ERROR", HANDLER), steps=[
        ends(10),
        logged(CHECKJNI, r"^error: the uncaught exception handler threw:$", r"IllegalStateException: crash in the handler$"),
        *reported("crash under a throwing handler"),
    ]),
    Scenario("hook", start("HookActivity"), allow=(FAILED,), forbid=("JNI DETECTED ERROR", HANDLER), steps=[
        ends(10),
        logged(CHECKJNI, r"^crash handled crash with a hook$"),
        *reported("crash with a hook"),
    ]),
    Scenario("builtin-hook", start("BuiltinHookActivity"), allow=(TRACE, HANDLER, FAILED),
             forbid=("JNI DETECTED ERROR", "crash hook ran"), steps=[
        ends(10),
        logged(CHECKJNI, "^FATAL EXCEPTION: main$", r"IllegalStateException: crash with a hook, no handler$"),
        *reported("crash with a hook, no handler"),
    ]),
]
