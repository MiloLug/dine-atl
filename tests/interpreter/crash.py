# SPDX-License-Identifier: MIT
"""The crash APK (apks/crash/), with CheckJNI on. A throw where an exception ends an Android app
(onCreate, onResume, a posted Runnable, the onCreate of an activity another one started, onLayout,
onPause and onDestroy inside a finish) ends ATL through the thread's uncaught handler with exit 10 and
no CheckJNI abort; one where ATL prints the exception and goes on (a view's onMeasure, its onDraw)
leaves the app running to a later message and ATL exits 0; an app's own uncaught handler that
returns still ends ATL with exit 10, and the built-in one doesn't run; so does one that throws, with its
exception in the log, and one that returns while a shutdown hook waits for the dying thread. The built-in
handler runs no shutdown hook."""

import re

from scenario import Scenario, Start, ends, logged, source

CRASH = source("crash")
TRACE = r"^\tat "
HANDLER = "FATAL EXCEPTION: "
CHECKJNI = r"^crash checkjni true$"


def start(activity: str) -> Start:
    return Start(CRASH, f"dev/dine/crash/{activity}")


def thrown(where: str) -> str:
    return f"IllegalStateException: crash in {re.escape(where)}"


ENDING = [("create", "CreateActivity", "onCreate"), ("resume", "ResumeActivity", "onResume"),
          ("post", "PostActivity", "a posted Runnable"), ("start", "StartActivity", "onCreate"),
          ("layout", "LayoutActivity", "onLayout"), ("pause", "PauseActivity", "onPause"),
          ("destroy", "DestroyActivity", "onDestroy")]
SURVIVING = [("measure", "MeasureActivity", "onMeasure"), ("draw", "DrawActivity", "onDraw")]

SCENARIOS = [
    *(Scenario(name, start(activity), allow=(TRACE, HANDLER), forbid=("JNI DETECTED ERROR",), steps=[
        ends(10),
        logged(CHECKJNI, HANDLER, thrown(where)),
    ]) for name, activity, where in ENDING),
    *(Scenario(name, start(activity), allow=(TRACE,), forbid=("JNI DETECTED ERROR", HANDLER), steps=[
        ends(0),
        logged(CHECKJNI, thrown(where), r"^atl: app exception cleared:$", rf"^crash survived {re.escape(where)} true$"),
    ]) for name, activity, where in SURVIVING),
    Scenario("handler", start("HandlerActivity"), forbid=("JNI DETECTED ERROR", HANDLER), steps=[
        ends(10),
        logged(CHECKJNI, r"^crash handled crash under a handler$"),
    ]),
    Scenario("throwing-handler", start("ThrowingHandlerActivity"), allow=(TRACE,), forbid=("JNI DETECTED ERROR", HANDLER),
             steps=[
        ends(10),
        logged(CHECKJNI, r"^error: the uncaught exception handler threw:$", r"IllegalStateException: crash in the handler$"),
    ]),
    Scenario("hook", start("HookActivity"), forbid=("JNI DETECTED ERROR", HANDLER), steps=[
        ends(10),
        logged(CHECKJNI, r"^crash handled crash with a hook$"),
    ]),
    Scenario("builtin-hook", start("BuiltinHookActivity"), allow=(TRACE, HANDLER),
             forbid=("JNI DETECTED ERROR", "crash hook ran"), steps=[
        ends(10),
        logged(CHECKJNI, "^FATAL EXCEPTION: main$", r"IllegalStateException: crash with a hook, no handler$"),
    ]),
]
