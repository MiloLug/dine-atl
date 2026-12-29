# SPDX-License-Identifier: MIT
"""The crashes APK (apks/crashes/), with CheckJNI on: an activity per kind of failure (KINDS), which fails by itself after
its start and has a thread that only the app's end stops.

CALLBACKS are the failures that need input: callbacks of views and windows, and components that can't be made. Each is
a label of CallbacksActivity. An exception that Android gives to the caller of `dismiss()` is caught there (CAUGHT).

Two kinds don't fail by themselves but hang (`hung`), until the user's Close: hangs.py has the rest of that.

A kind's row alone is one app in its process. `beside-<kind>` has the bystander APK in the same process: only the app that
fails ends, no thread of it stays, and the watch app answers. In `beside-back` it fails in the back, with a dialog
open. `twenty` is all kinds in a row in one process, each a new run of the app, then a further app starts."""

import dataclasses
import re
from dataclasses import dataclass

from scenario import (APKS, Apk, Ends, Scenario, Start, Wait, absent, activate, answer, at, check, close, close_window, dump, ends, fails, home,
                      insert, key, logged, on, only, press, restore, source, start, tap, text, wait, window)

CRASH = source("crashes")
INPUT_S, START_S = 5, 10   # the second is the VM's start too
WATCH = Start(source("bystander"), "dev/dine/bystander/MainActivity", env={"ATL_WATCH_LIMITS": f"{INPUT_S * 1000},{START_S * 1000}"})
FAIL = source("crashes-native")
BROKEN = Apk("broken", file=APKS / "broken.apk", bundled="dev/broken.apk")
CHECKJNI = r"^crash checkjni true$"
BOTH = ("headless-one", "ios")
STAYS = r"^atl: the thread .* is left over$"
HOOK_RAN = "^crash hook ran$"


def activity(name: str) -> str:
    return f"dev/dine/crashes/{name}Activity"


def a01(message: str, thread: str | None = "main", trace: str | None = None) -> Ends:
    return fails("A01", rf"java\.lang\.IllegalStateException: {re.escape(message)}", thread, trace)


def from_callback(what: str) -> Ends:
    """The app's exception from an activity's callback, with or without the words that Android puts before it: WORDS' rows have those."""
    return fails("A01", rf"(?:java\.lang\.RuntimeException: Unable to .*: )?java\.lang\.IllegalStateException: crash in {what}", "main")


@dataclass(frozen=True)
class Kind:
    name: str
    activity: str   # its name without "Activity"
    end: Ends
    lines: tuple[str, ...] = ()
    alone: tuple[str, ...] = ()   # the targets of its row without another app
    beside: tuple[str, ...] = BOTH
    hung: str | None = None   # what it hangs in, as the host hears it

    def ends(self, app: int) -> list:
        """The steps from its activity's start to its end, as that app of the process."""
        if not self.hung:
            return ends_with_window(app, self.end)
        clicks = [wait("^crash hang ready$"), on(app, tap("hang"))] if self.hung == "input" else []
        # after the user's Close Dine opens no window
        return [*clicks, wait(hung(self.hung)), window(self.end.failure.code), on(app, close()), on(app, self.end)]


def ends_with_window(app: int, end: Ends) -> list:
    return [window(end.failure.code), on(app, end), *close_window()]


def hung(what: str) -> str:
    return rf"^atl: hung: dev\.dine\.crashes {what}$"


ALONE = ("headless", "ios")
LINUX = ("headless", "gtk")
KINDS = [
    Kind("create", "Create", from_callback("onCreate"), alone=ALONE),
    Kind("resume", "Resume", from_callback("onResume"), alone=ALONE),
    Kind("post", "Post", a01("crash in a posted Runnable"), alone=ALONE),
    Kind("start", "Start", from_callback("onCreate"), alone=ALONE),
    Kind("measure", "Measure", a01("crash in onMeasure"), alone=LINUX),
    Kind("draw", "Draw", a01("crash in onDraw"), alone=LINUX),
    Kind("layout", "Layout", a01("crash in onLayout"), alone=ALONE),
    Kind("pause", "Pause", from_callback("onPause"), alone=ALONE),
    Kind("destroy", "Destroy", from_callback("onDestroy"), alone=ALONE),
    Kind("thread", "Thread", a01("crash in a thread", r"Thread-\d+"), alone=ALONE),
    Kind("handler", "Handler", a01("crash under a handler", None), ("^crash handled crash under a handler$",), alone=ALONE),
    Kind("throwing-handler", "ThrowingHandler",
         a01("crash under a throwing handler", None, "^error: the uncaught exception handler threw:$"),
         (r"IllegalStateException: crash in the handler$",), alone=("headless",)),
    Kind("hook", "Hook", a01("crash with a hook", None), ("^crash handled crash with a hook$",), alone=("headless",)),
    Kind("builtin-hook", "BuiltinHook", a01("crash with a hook, no handler"), alone=("headless",)),
    Kind("pool", "Pool", a01("crash in a pool", r"AsyncTask #\d+")),
    Kind("finalizer", "Finalizer",
         fails("A06", r"java\.util\.concurrent\.TimeoutException: .*\.finalize\(\) timed out after .*", "FinalizerWatchdogDaemon")),
    Kind("library", "Library", fails("A09", r"java\.lang\.UnsatisfiedLinkError: .*absent.*", "main")),
    # native.py and exits.py have these on headless-one
    Kind("memory", "Memory", fails("A02", r"java\.lang\.OutOfMemoryError: Failed to allocate .*", "main"), beside=("ios",)),
    Kind("jni-error", "JniError",
         fails("A04", "JNI DETECTED ERROR IN APPLICATION: GetStringUTFChars received NULL jstring"), beside=("ios",)),
    Kind("references", "References",
         fails("A05", "JNI global reference table: more than 51200 entries of one app"), beside=("ios",)),
    Kind("own-exit", "OwnExit", fails("A03", r"java\.lang\.IllegalStateException: crash under an exiting handler", status=7),
         ("^crash handled crash under an exiting handler$",), beside=("ios",)),
    Kind("hang", "Hang", fails("A07", rf"no answer to an input for {INPUT_S} s"), hung="input"),
    Kind("start-hang", "StartHang", fails("A08", rf"the start didn't finish in {START_S} s"), hung="start"),
]


# ActivityThread's words around what a callback throws: performLaunchActivity, performResumeActivity,
# performPauseActivityIfNeeded, performDestroyActivity
WORDS = (("Create", r"start activity ComponentInfo\{", "onCreate"), ("Resume", r"resume activity \{", "onResume"),
         ("Pause", r"pause activity \{", "onPause"), ("Destroy", r"destroy activity \{", "onDestroy"))
ISE = r"java\.lang\.IllegalStateException: "
INTENT = r"Intent \{ .* \}"
NO_CLASS = r"java\.lang\.ClassNotFoundException: .*"
KEYCODE_A = 29
A = (0x61, 38)   # GDK keyval and hardware keycode


@dataclass(frozen=True)
class Callback:
    name: str
    end: Ends
    headless: list
    gtk: list
    ios: list | None = None   # None: no row on the phone
    env: tuple[tuple[str, str], ...] = ()
    lines: tuple[str, ...] = ()


def clicked(name: str, label: str, end: Ends, then: str | None = None, ios: bool = False, **kw) -> Callback:
    """The label's click makes the failure, or shows the alert whose item `then` does."""
    after = [] if then is None else [activate(then)]
    shown = [] if then is None else [wait('^dialog: presented "Crash test"')]
    return Callback(name, end, [tap(label), *([] if then is None else [wait("^dialog: show "), answer(then)])], [activate(label), *after],
                    [activate(label), *shown, *after] if ios else None, **kw)


def component(name: str, label: str, message: str, **kw) -> Callback:
    return clicked(name, label, fails("A01", rf"java\.lang\.RuntimeException: {message}", "main"), **kw)


def missing(kind: str, name: str) -> str:
    return rf"Unable to instantiate {kind} {name}: {NO_CLASS}"


def record(name: str) -> str:
    return rf"ComponentInfo\{{dev\.dine\.crashes/dev\.dine\.crashes\.{name}\}}"


NO_ACTIVITY = (rf"Unable to instantiate activity {record('NoActivity')}: java\.lang\.ClassCastException: "
               r"dev\.dine\.crashes\.NoActivity cannot be cast to android\.app\.Activity")
CREATE = rf"Unable to create service dev\.dine\.crashes\.CreateService: {ISE}crash in a service"
CALLBACKS = [
    clicked("click", "click", a01("crash in a click"), ios=True),
    # gtk's agent taps through Java's touch dispatch; its touch would answer only after the app's end
    Callback("touch", a01("crash in a touch"), [tap("touch")], [activate("touch")], [tap("touch")]),
    Callback("key", a01("crash in a key"), [key("down", KEYCODE_A)], [insert("key", "x", A)], [press("a")]),
    Callback("text", a01("crash in a text watcher"), [dump(), text("tap", at(cls="android.widget.EditText", nth=1)), text("commit", "x")],
             [insert("text", "x")], [insert("text", "x")]),
    clicked("dialog", "dialog", a01("crash in a dialog"), then="Red", ios=True),
    clicked("scroll", "scroll", a01("crash in a scroll")),
    clicked("menu", "menu", a01("crash in a menu"), env=(("ATL_DIALOG_ANSWERS", "Copy"),)),
    clicked("global-layout", "global layout", a01("crash in a global layout")),
    clicked("pre-draw", "pre-draw", a01("crash in a pre-draw")),
    # the dialog's own exception is on its way to dismiss() when the popup over it ends the app
    clicked("dismiss-both", "dismiss both", a01("crash in its popup")),
    component("create-service", "create service", CREATE, lines=("^crash start returned$",)),
    component("start-service", "start service", rf"Unable to start service BindService with {INTENT}: {ISE}crash in onStartCommand"),
    component("bind-service", "bind service", rf"Unable to bind to service BindService with {INTENT}: {ISE}crash in onBind",
              lines=("^crash bind returned$",)),
    component("sync", "sync", CREATE),
    component("no-class", "no class", missing("activity", record("MissingActivity"))),
    component("no-class-top", "no class, top", missing("activity", record("MissingActivity"))),
    component("no-activity", "no activity", NO_ACTIVITY),
    component("no-activity-top", "no activity, top", NO_ACTIVITY),
    component("attach", "attach", rf"Unable to start activity {record('AttachActivity')}: {ISE}crash in attachBaseContext"),
    component("no-job", "no job", missing("service", r"dev\.dine\.crashes\.MissingJob")),
]
READY = wait("^crash callbacks ready$")
CAUGHT = [
    ("dismiss-menu", "dismiss menu", [wait("^crash caught crash in a dismissed menu$")]),
    ("dismiss-dialog", "dismiss dialog", [
        wait("^crash caught crash in a dismissed dialog, showing false$", "^crash shown again true$"),
        wait("^crash dialog dismissed$"), wait("^crash dialog dismissed$")]),
]


def event(app: int, n: int) -> list:
    """The app has an event of the network, its n-th."""
    return [on(app, tap("net")), wait(f"^watch event {n} {'available' if n % 2 else 'lost'}$")]


def comes_back(events: int, targets: tuple[str, ...] = BOTH) -> list:
    """The watch app, app 1, is in front again and answers."""
    shown = [only("ios", wait("nav: container shown bystander"))] if "ios" in targets else []
    return [on(1, restore()), *shown, *answers(events)]


def answers(events: int) -> list:
    return [*event(1, events + 1), on(1, tap("left")), wait("^watch left none$")]


def finishes(status: int) -> list:
    return [on(1, tap("finish")), on(1, ends(0)), ends(status)]


def size_after(name: str):
    """The process's memory and threads, into the row's log."""
    def note(ctx) -> None:
        text = open(f"/proc/{ctx.session.atl.pid}/status").read()
        rss, threads = (re.search(rf"^{key}:\s*(\d+)", text, re.M)[1] for key in ("VmRSS", "Threads"))
        ctx.session.note(f"# after {name}: {rss} kB resident, {threads} threads")
    return only("headless-one", check(note))


def alone(kind: Kind) -> Scenario:
    return Scenario(kind.name, Start(CRASH, activity(kind.activity)), targets=kind.alone, forbid=(HOOK_RAN,),
                    steps=[kind.end, logged(CHECKJNI, *kind.lines)])


def beside(kind: Kind) -> Scenario:
    return Scenario(f"beside-{kind.name}", WATCH, targets=kind.beside, forbid=(HOOK_RAN, STAYS),
                    allow=(hung(kind.hung),) if kind.hung else (), steps=[
        wait("^watch ready$"), *event(1, 1), *home(1, kind.beside),
        start(CRASH, activity(kind.activity)), *kind.ends(2), logged(CHECKJNI, *kind.lines),
        *comes_back(1), *finishes(kind.end.status)])


def alerts_closed(ctx) -> str | None:
    shown, closed = (len(ctx.matches(f"^dialog: {what}")) for what in ("show ", "close$"))
    return None if shown == closed else f"{shown} alerts shown, {closed} closed"


def callback_beside(c: Callback) -> Scenario:
    def to(target: str, steps) -> list:
        return [only(target, step if isinstance(step, Wait) else on(2, step)) for step in steps]
    targets = ("headless-one",) if c.ios is None else BOTH
    return Scenario(f"beside-{c.name}", dataclasses.replace(WATCH, env=dict(c.env)), targets=targets, forbid=(HOOK_RAN, STAYS, "^crash caught"), steps=[
        wait("^watch ready$"), *event(1, 1), *home(1, targets),
        start(CRASH, activity("Callbacks")), only("headless-one", READY),
        *([] if c.ios is None else [only("ios", wait(*READY.patterns, "nav: container shown crashes"))]),
        *to("headless-one", c.headless), *to("ios", c.ios or ()),
        *(ends_with_window(2, c.end) if c.ios is not None else [on(2, c.end)]), logged(CHECKJNI, *c.lines), *comes_back(1, targets), *finishes(c.end.status)])


def in_a_row() -> Scenario:
    steps = [wait("^watch ready$"), *event(1, 1), *home(1), size_after("the watch app's start")]
    for n, kind in enumerate(KINDS, 1):
        steps += [start(CRASH, activity(kind.activity)), *kind.ends(n + 1), size_after(kind.name)]
    last = len(KINDS) + 2
    return Scenario("twenty", WATCH, targets=BOTH, own_process=True, forbid=(HOOK_RAN, STAYS), allow=(hung("(input|start)"),), timeout=400, steps=[
        *steps,
        start(BROKEN, "none/None"),
        *ends_with_window(last, fails("A10", r"java\.io\.IOException: base\.apk is no valid APK \(-101\)",
                                      trace=r"^java\.io\.IOException: .* is no valid APK", status=1)),
        size_after("broken"),
        logged(*(line for kind in KINDS for line in kind.lines)),
        *comes_back(1), *home(1),
        start(FAIL, "dev/dine/crashesnative/EndsActivity"), wait("^fail ready ends$"), on(last + 1, tap("alive")), wait("^fail alive$")])


SCENARIOS = [
    *(alone(kind) for kind in KINDS if kind.alone),
    *(Scenario(c.name, Start(CRASH, activity("Callbacks"), env=dict(c.env)), targets=LINUX, forbid=(HOOK_RAN, "^crash caught"), steps=[
        READY, *(only("headless", step) for step in c.headless), *(only("gtk", step) for step in c.gtk),
        c.end, logged(CHECKJNI, *c.lines)]) for c in CALLBACKS),
    *(Scenario(name, Start(CRASH, activity("Callbacks")), targets=LINUX, steps=[
        READY, only("headless", tap(label)), only("gtk", activate(label)), *waits, only("headless", check(alerts_closed)),
        # it goes on: another callback ends it
        only("headless", tap("click")), only("gtk", activate("click")), a01("crash in a click")]) for name, label, waits in CAUGHT),
    # expected failures (:=bug-tracker::ATL-496=:)
    *(Scenario(f"words-{name.lower()}", Start(CRASH, activity(name)), steps=[
        fails("A01", rf"java\.lang\.RuntimeException: Unable to {words}dev\.dine\.crashes/dev\.dine\.crashes\.{name}Activity\}}: {ISE}crash in {where}", "main")])
      for name, words, where in WORDS),
    # no exception of a view's onDraw is caught on its way out of the main loop; an expected failure (:=bug-tracker::ATL-516=:)
    Scenario("draw-argument", Start(CRASH, activity("DrawArgument")), targets=("headless", "gtk", "ios"), lines=("crash draws on",), steps=[
        fails("A01", r"java\.lang\.IllegalArgumentException: crash in onDraw", "main"), only("ios", logged("^window: open A01 "))]),
    *map(beside, KINDS),
    *map(callback_beside, CALLBACKS),
    # its dialog is open, and the watch app is in front
    Scenario("beside-back", WATCH, targets=BOTH, forbid=(STAYS,), steps=[
        wait("^watch ready$"), *event(1, 1), *home(1),
        start(CRASH, activity("Back")), wait('dialog: (show title=|presented )"Crash test"'), *home(2),
        on(1, restore()), only("ios", wait("nav: container shown bystander")),
        on(1, tap("go")), window("A01"), on(2, a01("crash in the back")), absent("nav: container dismissed exit"),
        # under the window the watch app goes on; it takes no touch before the window's Close
        only("ios", on(1, dump())), *close_window(),
        *answers(1), *finishes(10)]),
    in_a_row(),
]
