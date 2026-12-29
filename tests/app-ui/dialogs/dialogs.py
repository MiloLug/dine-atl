# SPDX-License-Identifier: MIT
"""The dialogs APK (apks/dialogs/).

Scripted answers (ATL_DIALOG_ANSWERS), on both targets: each run's last dialog finishes the app, so
ATL exits by itself, and the app's lines (log tag "dialog") are exactly the expected ones, in order;
on headless the backend's own "dialog: " lines are among them. A disabled or hidden button takes no
answer: the run ends with exit 1 on the unanswered line.

Under -c (headless): ContentActivity's Dialog with a content view, StackActivity's non-touch-modal
dialog (a drag in it scrolls it, a tap outside reaches the activity, it hides under another
activity, a hide mid-gesture ends it with a CANCEL, it leaks with its finishing activity),
AlertDialog panels (ViewActivity's setView content, ChoiceActivity's adapter list), WatchActivity's
outside touch and ModalActivity under Back and a touch outside. The app's lines and the task's moves
come in the order waited for."""

import re

from scenario import (Scenario, Start, absent, activate, answer, back, declined, dump, ends, expect, gone, insert,
                      logged, minimize, only, seek, shows, source, tag, tap, text, touch, wait)

DIALOG = source("dialogs")
BOTH = ("headless", "gtk")
SAID = (tag("dialog"), only("headless", "dialog: "))
SESSION = (tag("dialog"), tag("stack"), "host: task ")
KEYBOARD = ('^keyboard: on android.widget.EditText "name" kind=text return=default autocap=none secure=0 hidden=0 '
            'multiline=1 autocorrect=1 tap_focus=1 tap_keyboard=1 editable=1$')


def start(activity: str, answers: str | None = None) -> Start:
    return Start(DIALOG, f"dev/dine/dialogs/{activity}", env={"ATL_DIALOG_ANSWERS": answers} if answers else {})


def said(*lines: str):
    return expect(*(only("headless", line) if line.startswith("dialog: ") else line for line in lines))


def scripted(name: str, activity: str, answers: str | None, lines: list[str], status: int = 0,
             targets=BOTH, unanswered: str | None = None) -> Scenario:
    return Scenario(name, start(activity, answers), lines=SAID, targets=targets, steps=[
        said(*lines, *([unanswered] if unanswered else [])),
        ends(status),
        *([logged(f"^{re.escape(unanswered)}$")] if unanswered else []),   # on gtk too
    ])


def session(name: str, activity: str, steps: list) -> Scenario:
    return Scenario(name, start(activity), lines=SESSION, steps=steps)


def seeks(*patterns: str) -> list:
    return [seek(p) for p in patterns]


def touch_at(x, y=None) -> list:
    return [touch("down", 0, x, y), touch("up", 0, x, y)]


def dialog(ctx, name: str | None = None):
    """The dump's last dialog window, or None."""
    wins = [w for w in ctx.tree_named(name).windows if w.kind == "dialog"]
    return wins[-1] if wins else None


def shown(problem: str):
    return lambda ctx: None if dialog(ctx) else problem


def hidden(problem: str):
    return lambda ctx: f"{problem}: {d.line}" if (d := dialog(ctx)) else None


def panel(ctx) -> str | None:
    return None if (d := dialog(ctx)) and d.panel else "no panel around the view"


def stack_at(dy: int):
    """In StackActivity's dialog, 20 px from its left, dy px below its top."""
    return lambda ctx: (dialog(ctx, "stack").x + 20, dialog(ctx, "stack").y + dy)


def field_at(ctx) -> tuple[int, int]:
    """ViewActivity's field: the content's first row."""
    d = dialog(ctx, "view")
    return d.x + 8, d.y + 8


def chrome_at(ctx) -> tuple[int, int]:
    p = dialog(ctx, "view").panel
    return p[0] + 4, p[1] + 4


KEEP_SHOWN = [
    'dialog: show title="Keep test" message="Keep it open?" positive="Yes" negative="No" neutral="Later" cancelable',
    'dialog: button positive="Yes" disabled',
    "dialog: button neutral hidden",
]
LATE_SHOWN = ('dialog: show title="Late test" message="Change it later?" positive="Yes" negative="No" neutral="Later" '
              'cancelable')


def unanswered(title: str, answer_: str) -> str:
    return f'dialog: no scripted answer for "{title}" (next answer: {answer_})'


EXITED = "nav: container dismissed exit"
CHROME_DIFFERS = r"dialog: chrome measured .* differs"


def phone(name: str, activity: str, steps: list, **kw) -> Scenario:
    return Scenario(name, start(activity), steps, targets=("ios",), **kw)


SCENARIOS = [
    scripted("answers", "MainActivity", "Yes;Green", [
        'dialog: show title="Dialog test" message="Do you like dialogs?" positive="Yes" negative="No" cancelable',
        "dialog onClick -1",
        'dialog: show title="Pick a color" items="Red","Green","Blue" cancelable',
        "dialog: close",
        "dialog onClick 1",
        "dialog: close",
        "dialog done",
    ]),
    scripted("cancel", "MainActivity", "!cancel", [
        'dialog: show title="Dialog test" message="Do you like dialogs?" positive="Yes" negative="No" cancelable',
        "dialog: close",
        "dialog canceled",   # AOSP's cancel() dismisses at once and sends the cancel message
    ]),
    # what onShow changes reaches the shown alert, before the first answer
    scripted("keep", "KeepActivity", "No;Sure", [
        *KEEP_SHOWN,
        "keep no kept",
        'dialog: button positive="Yes"',
        'dialog: button positive="Sure"',
        "keep onClick -1",
        "dialog: close",
        "keep done",
    ]),
    *(scripted(f"keep-{a.lower()}", "KeepActivity", a, KEEP_SHOWN, status=1, unanswered=unanswered("Keep test", a))
      for a in ("Yes", "Later")),
    # the same buttons, changed while the alert is drawn: all three answer until "No" changes them
    scripted("late", "LateActivity", "Later", [
        LATE_SHOWN,
        "late onClick -3",
        "dialog: close",
        "late done",
    ]),
    *(scripted(f"late-{a.lower()}", "LateActivity", f"No;{a}", [
        LATE_SHOWN,
        "late no kept",
        'dialog: button positive="Yes" disabled',
        "dialog: button neutral hidden",
    ], status=1, unanswered=unanswered("Late test", a)) for a in ("Yes", "Later")),
    # the message's view by AOSP's id: its setText shows
    scripted("message", "MessageActivity", "OK", [
        'dialog: show title="Message test" message="Old" positive="OK" cancelable',
        "message reads Old",
        'dialog: show title="Message test" message="New" positive="OK" cancelable',
        "message onClick -1",
        "dialog: close",
    ]),
    # a message and items: the message shows, the items don't (AOSP's setupContent); "OK" opens an
    # alert with a custom title and items, whose panel keeps its two rows after a late setMessage;
    # "Blue" opens a list alert whose late message doesn't show
    scripted("mixed", "MixedActivity", "OK;Blue;Red", [
        'dialog: show title="Mixed" message="Pick one" positive="OK" cancelable',
        "mixed ok",
        'dialog: show panel light items="Red","Blue" cancelable',
        'dialog: show panel light items="Red","Blue" cancelable',
        "dialog: close",
        "dialog: chrome width=280 left=16 top=104 right=16 bottom=16",
        "mixed custom item 1",
        'dialog: show title="Listed" items="Red","Blue" cancelable',
        'dialog: show title="Listed" items="Red","Blue" cancelable',
        "dialog: close",
        "mixed listed item 0",
        "dialog: close",
    ]),
    # "Show second" keeps the first open under the second, "Close first" takes it down from under the
    # second. Headless only: gtk's scripted answers go to the alert that asks first
    scripted("alerts", "AlertsActivity", "Show second;Close first;Done", [
        'dialog: show title="First" message="the first alert" positive="Show second" negative="Cover" cancelable',
        "alerts first shown",
        'dialog: show title="Second" message="the second alert" positive="Close first" negative="Done" '
        'neutral="Later" cancelable',
        "alerts second shown",
        "dialog: close",
        "alerts first dismissed",
        "alerts done",
        "dialog: close",
    ], targets=("headless",)),
    # a cancel doesn't close an alert that isn't cancelable; its button does
    scripted("modal", "ModalActivity", "!cancel;Done", [
        'dialog: show title="Modal test" positive="Done" negative="More"',
        "modal done",
        "dialog: close",
    ]),
    # the app's own content closes the platform's alert, once
    scripted("replaced", "ReplacedActivity", None, [
        'dialog: show title="Replaced" message="old" cancelable',
        "dialog: close",
        "replaced showing true",
        "replaced dismissed",
    ], targets=("headless",)),
    # Blue opens a plain alert over the single choice list; the checked rows follow the answers
    scripted("choice", "ChoiceActivity", "Blue;Okay;OK;Salt;Pepper;OK;Skip", [
        'dialog: show panel light title="Pick one" items="Red","Green","Blue" check=single checked=0 positive="OK" '
        'cancelable',
        "dialog: chrome width=280 left=16 top=168 right=16 bottom=44",
        "choice single shown 0",
        "dialog: row 2 checked",
        "choice single 2",
        'dialog: show title="Blue is taken" positive="Okay" cancelable',
        "dialog: close",
        "choice single ok 2",
        'dialog: show panel light title="Pick some" items="Salt","Pepper","Oil" check=multi checked=1 positive="OK" '
        'cancelable',
        "dialog: close",
        "dialog: chrome width=280 left=16 top=168 right=16 bottom=44",
        "dialog: row 0 checked",
        "choice multi 0 true",
        "dialog: row 1 unchecked",
        "choice multi 1 false",
        "choice multi ok 0",
        'dialog: show panel light title="Pick a fruit" negative="Skip" cancelable',
        "dialog: close",
        "dialog: chrome width=280 left=16 top=36 right=16 bottom=44",
        "choice adapter shown",
        "dialog: close",
        "choice done",
    ]),
    scripted("progress", "ProgressActivity", None, [
        "progress spinner shown true",
        'dialog: show panel light title="Wait" message="Spinning" progress=spinner indeterminate cancelable',
        "dialog: chrome width=280 left=16 top=80 right=16 bottom=16",
        "dialog: close",
        'dialog: show panel light title="Loading" message="Please wait" progress=bar 0/10 cancelable',
        "progress bar shown",
        "dialog: chrome width=280 left=16 top=80 right=16 bottom=16",
        "dialog: progress 5/10",
        'dialog: show panel light title="Loading" message="Almost" progress=bar 5/10 cancelable',
        "progress 5/10",
        "dialog: close",
        "progress done",
    ]),
    scripted("view", "ViewActivity", "OK", [
        'dialog: show panel light title="View test" positive="OK" negative="Cancel" cancelable',
        "dialog: chrome width=280 left=16 top=36 right=16 bottom=44",
        "view shown",
        'view ok ""',
        "dialog: close",
        "view dismissed",
    ]),

    # the dialog's window over the activity, a tap on its button, then a second dialog canceled by a
    # touch outside it
    session("content", "ContentActivity", [
        seek("content shown$"),
        dump(golden="dialog-content.viewtree"),
        tap("Close"),
        *seeks("^tap: Close ", "content click$", "content dismissed$", "content shown$"),
        *touch_at(5, 5),
        *seeks("content canceled$", "content dismissed$"),
        ends(0),
    ]),
    session("stack", "StackActivity", [
        *seeks("stack shown$", "stack resumed$"),
        dump(check=shown("no dialog over StackActivity"), name="stack"),
        touch("down", 0, stack_at(100)),
        *(touch("move", 0, stack_at(dy)) for dy in (80, 60, 40, 20)),
        touch("up", 0, stack_at(20)),
        seek("stack scrolled$"),
        tap("under"),
        seek("stack under click$"),
        tap("next"),
        seek("stack cover resumed$"),
        dump(check=hidden("the dialog shows over CoverActivity")),
        back(),
        seek("stack resumed$"),
        dump(check=shown("the dialog didn't come back with StackActivity")),
        # the tap's UP comes after the hide: neither the hider nor the activity's root may log it
        tap("hider"),
        *seeks("stack hider down$", "stack hider cancel$", "stack shown again$"),
        tap("finish"),
        seek("has leaked window"),
        ends(0),
    ]),
    # the same finish from over CoverActivity, which stays: the leaked dialog isn't left over it
    session("leak", "CoverActivity", [
        seek("stack cover resumed$"),
        tap("cover"),
        *seeks("stack shown$", "stack resumed$"),
        dump(check=shown("no dialog over StackActivity")),
        tap("finish"),
        *seeks("stack cover resumed$", "has leaked window"),
        dump(check=hidden("the leaked dialog stays over CoverActivity")),
    ]),
    # the panel around the setView root; a tap on the chrome is no one's (no cancel), a tap on the
    # content's button is the view's, a touch on its field brings the keyboard and the text goes to
    # it, the chrome's OK answers
    session("view-c", "ViewActivity", [
        seek("view shown$"),
        dump(golden="dialog-view.viewtree", check=panel, name="view"),
        *touch_at(chrome_at),
        tap("Inner"),
        seek("view inner click$"),
        *touch_at(field_at),
        seek(KEYBOARD),
        text("commit", "hey"),
        seek('^edit: "hey" 3,3$'),
        answer("OK"),
        *seeks("^answer: OK$", 'view ok "hey"$', "view dismissed$"),
        ends(0),
    ]),
    # the toolkit's own tap on the panel's field (cli "text tap"), as a touch is
    session("view-tap", "ViewActivity", [
        seek("^dialog: chrome "),
        seek("onWindowFocusChanged.*hasFocus: true"),   # the soft input state has run
        seek("view shown$"),
        dump(check=panel, name="view"),
        text("tap", field_at),
        seek(KEYBOARD),
        text("commit", "hey"),
        seek('^edit: "hey" 3,3$'),
        answer("OK"),
        *seeks("^answer: OK$", 'view ok "hey"$', "view dismissed$"),
        ends(0),
    ]),
    # a touch outside the panel cancels the alert: no "view ok"
    session("view-outside", "ViewActivity", [
        *seeks("^dialog: chrome ", "view shown$"),
        *touch_at(5, 5),
        seek("view dismissed$"),
        ends(0),
    ]),
    # rows Android draws inside the panel take taps; a tap finds no view under the plain alert
    session("choice-c", "ChoiceActivity", [
        *seeks('^dialog: show panel light title="Pick one"', "choice single shown 0$"),
        answer("Blue"),
        *seeks("choice single 2$", '^dialog: show title="Blue is taken"'),
        tap("nothing"),
        seek("^tap: no nothing$"),
        answer("Okay"),
        seek("^answer: Okay$"),
        answer("OK"),
        seek("choice single ok 2$"),
        answer("OK"),
        *seeks("choice multi ok 1$", "choice adapter shown$"),
        tap("Pear"),
        *seeks("^tap: Pear ", "choice adapter 1$", "choice done$"),
        ends(0),
    ]),
    # the window's first touch lands in the lower dialog, outside the upper one, whose ACTION_OUTSIDE
    # dismisses the lower dialog before the DOWN reaches it: the dialog gets no event, no CANCEL either
    session("watch", "WatchActivity", [
        seek("watch shown$"),
        dump(),
        *touch_at(260, 270),
        *seeks("watch outside$", "watch lower dismissed$"),
        dump(),
    ]),
    # Back and a touch outside leave a dialog that isn't cancelable, and the task in front
    session("modal-c", "ModalActivity", [
        seek('^dialog: show title="Modal test" positive="Done" negative="More"$'),
        back(),
        answer("More"),
        seek("modal content shown$"),
        *touch_at(5, 5),
        back(),
        tap("Close"),
        *seeks("modal content click$", "modal content dismissed$"),
        ends(0),
    ]),

    # Dine on the phone: its own lines come in any order against the app's, so the rows wait
    phone("dialog-ios", "MainActivity", [
        wait("dialog: presented"),
        activate("Yes"),
        wait("dialog onClick -1", "dialog: presented"),
        activate("Green"),
        wait("dialog onClick 1", "dialog done", EXITED),
        ends(0),
    ]),
    # onShow disabled "Yes", hid "Later" and took over "No"
    phone("keep-ios", "KeepActivity", [
        wait("dialog: presented"),
        declined("Yes"),
        activate("No"),
        wait("keep no kept", "dialog: presented"),
        shows("Sure"),
        activate("Sure"),
        wait("keep onClick -1", "keep done", EXITED),
        ends(0),
    ]),
    # a Dialog with a content view, its dim over the status bar too; the dim's activation is a tap outside the
    # dialog: the second one cancels and the activity ends
    phone("content-ios", "ContentActivity", [
        wait("content shown", r"nav: status dim 0\.[1-9]"),
        *map(shows, ("content text", "Close", "Dismiss")),
        activate("Close"),
        wait("content click", "content dismissed", "content shown"),
        activate("Dismiss"),
        wait("content canceled", "content dismissed", EXITED),
        ends(0),
    ]),
    # setView content in the alert's panel: the field takes the keyboard, the panel's OK answers
    phone("view-ios", "ViewActivity", [
        wait("view shown", r"dialog: chrome measured .* ok"),
        *map(shows, ("View test", "Inner", "OK", "Cancel")),
        absent(CHROME_DIFFERS),   # UIKit's chrome as the start measured it
        activate("Inner"),
        wait("view inner click"),
        insert("name", "hey"),
        activate("OK"),
        wait('view ok "hey"', "view dismissed", EXITED),
        ends(0),
    ]),
    # the panel's own rows; Blue opens a plain alert over the panel, which waits under it
    phone("choice-ios", "ChoiceActivity", [
        wait(r"dialog: chrome measured .* ok"),
        *map(shows, ("Pick one", "Red", "Blue", "OK")),
        absent(CHROME_DIFFERS),   # UIKit's chrome as the start measured it
        activate("Blue"),
        wait("choice single 2", "dialog: presented"),
        *map(shows, ("Blue is taken", "Okay")),
        activate("Okay"),
        wait("dialog: closed"),
        *map(shows, ("Pick one", "OK")),
        activate("OK"),
        wait("choice single ok 2"),
        *map(shows, ("Pick some", "Salt")),
        activate("Salt"),
        wait("choice multi 0 true"),
        activate("OK"),
        wait("choice multi ok 0,1", "choice adapter shown"),
        *map(shows, ("Apple", "Pear", "Skip")),
        activate("Pear"),
        wait("choice adapter 1", "choice done", EXITED),
        ends(0),
    ]),
    phone("alerts-ios", "AlertsActivity", [
        wait("alerts first shown", 'dialog: presented "First"'),
        *map(shows, ("Show second", "Cover")),
        # a window with a view over the plain alert: the alert goes while the window shows, and comes back
        activate("Cover"),
        wait("alerts cover shown"),
        shows("Uncover"),
        gone("Show second"),
        activate("Uncover"),
        wait("alerts cover closed", 'dialog: presented "First"'),
        *map(shows, ("Show second", "Cover")),
        gone("Uncover"),
        # the button keeps the first open and the second shows over it: UIKit stacks the controllers in the order
        # they present, and the first's labels stay in the tree under the second's
        activate("Show second"),
        wait("alerts second shown", 'dialog: presented "Second" above "First"'),
        *map(shows, ("Close first", "Done")),
        # the second's button dismisses the second before its listener runs; the first is rebuilt, then goes from a
        # timer 6 s after it, and the second must come back over the rebuilt first and stay when the first goes
        activate("Later"),
        wait("alerts first rebuilt"),
        *map(shows, ("the first alert, rebuilt", "Close first", "Done")),
        wait("alerts first dismissed later"),
        *map(shows, ("Close first", "Done")),
        *map(gone, ("Show second", "the first alert, rebuilt")),
        activate("Done"),
        wait("alerts done", EXITED),
        ends(0),
    ]),
    # "No" disables "Yes" and hides "Later" while the alert shows: UIKit's alert can't change its actions, a new
    # one replaces it
    phone("late-ios", "LateActivity", [
        wait('dialog: presented "Late test"'),
        *map(shows, ("Yes", "No", "Later")),
        activate("No"),
        wait("late no kept", 'dialog: presented "Late test"'),
        *map(shows, ("Yes", "No")),
        gone("Later"),
        declined("Yes"),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
    # not cancelable: only its buttons close it
    phone("modal-ios", "ModalActivity", [
        wait('dialog: presented "Modal test"'),
        *map(shows, ("Done", "More")),
        activate("Done"),
        wait("modal done", EXITED),
        ends(0),
    ]),
    phone("progress-ios", "ProgressActivity", [
        wait("progress spinner shown true", "progress bar shown", "progress 5/10", "progress done", EXITED),
        ends(0),
    ]),
    # a non-touch-modal dialog: an activity started over it hides it, Back brings both back
    phone("stack-ios", "StackActivity", [
        wait("stack resumed"),
        *map(shows, ("next", "line 0", "under")),
        activate("next"),
        wait("stack cover resumed"),
        back(),
        wait("stack resumed"),
        *map(shows, ("next", "line 0")),
        minimize(),
        wait("nav: container dismissed home", "- onStop - yay!"),
    ]),
    # an alert whose message is taller than the window keeps room for the view under it: a layout
    # gives the box the height it asks for
    Scenario("long-alert", Start(source("text"), "dev/dine/text/TextActivity"), targets=("gtk",), steps=[
        wait("text shown"),
        activate("long alert"),
        wait(r"text long content ([1-9]\d*) of \1$"),
        activate("Close"),
        wait("text long closed"),
    ]),
]
