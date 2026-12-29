# SPDX-License-Identifier: MIT
"""The text APK's TextActivity (apks/text/) through touches and the cli host's text lines.
The fields are the first layout's EditTexts in order, the buttons are found by their text. The field
applies a text line at once ("edit:" lines) and reports it; Java's filters and watchers answer, a
state that differs comes back as a snapshot the field takes unless it holds a newer report or marked
text ("edit: drop"). Points come from the first layout, as the field that grows below would move
later ones. The cli host's exact values make `main` headless-only; the gtk rows go through the gtk
agent, the `-ios` ones through the phone's keys and a finger."""

import re

import scenario
from scenario import (Scenario, Start, activate, at, back, check, expect, field, finger, insert, on, pause, poll, press,
                      replied, restore, settle, shows, source, state, text, touch, tree, wait)

RETURN = (0xFF0D, 36)   # GDK keyval and hardware keycode
EDIT = "android.widget.EditText"
FIELDS = ("reveal", "calc", "locked", "nofocus", "date", "name", "notes", "pin", "enter", "capped")
BUTTONS = ("fill", "show", "size", "eye", "calckeys", "lockedkeys")
LINES = (re.compile(r"^text (before|on|after|focus|action|show|eye|calckeys|lockedkeys|name|reveal|calc|locked|nofocus|"
                    r"date|notes|pin|enter|capped) "),
         re.compile(r"^text fill$"), "edit: ", "keyboard: ", "text: ", "host: task ")
# what ui_edit_config says of each field (the hint is the field's name): the keyboard, the return key,
# autocap, secure (a password input: nothing learned), hidden (the text shows as dots), multiline,
# autocorrect and what a tap the toolkit takes does (focus, keyboard, edits); as EditText.atlSendConfig
# resolves them from the input type, the transformation, the focus flags and the IME options
TAPS = "tap_focus=1 tap_keyboard=1 editable=1"
CONFIG = {
    "name": f"kind=text return=next autocap=none secure=0 hidden=0 multiline=0 autocorrect=1 {TAPS}",
    "reveal": f"kind=text return=next autocap=none secure=1 hidden=1 multiline=0 autocorrect=0 {TAPS}",
    "notes": f"kind=text return=default autocap=none secure=0 hidden=0 multiline=1 autocorrect=1 {TAPS}",
    "pin": f"kind=number return=done autocap=none secure=1 hidden=1 multiline=0 autocorrect=0 {TAPS}",
    "enter": f"kind=text return=default autocap=none secure=0 hidden=0 multiline=0 autocorrect=1 {TAPS}",
    "capped": f"kind=text return=default autocap=none secure=0 hidden=0 multiline=1 autocorrect=1 {TAPS}",
    # the password after setTransformationMethod(null): the keyboard still learns nothing
    "revealed": f"kind=text return=next autocap=none secure=1 hidden=0 multiline=0 autocorrect=0 {TAPS}",
    # showSoftInputOnFocus(false): a tap shows no keyboard
    "calc": "kind=text return=done autocap=none secure=0 hidden=0 multiline=0 autocorrect=1 tap_focus=1 tap_keyboard=0 editable=1",
    # setKeyListener(null): no input type, so no keyboard on a tap and no edits
    "locked": "kind=text return=done autocap=none secure=0 hidden=0 multiline=0 autocorrect=0 tap_focus=1 tap_keyboard=0 editable=0",
    # a date: the keyboard with digits and separators, no corrections
    "date": f"kind=datetime return=done autocap=none secure=0 hidden=0 multiline=0 autocorrect=0 {TAPS}",
    # setFocusable(false): a tap takes no focus
    "nofocus": "kind=text return=done autocap=none secure=0 hidden=0 multiline=0 autocorrect=1 tap_focus=0 tap_keyboard=1 editable=1",
}


def keyboard(state: str, field: str, config: str | None = None) -> str:
    """The field's own config unless another key is given."""
    return f'keyboard: {state} {EDIT} "{field}" {CONFIG[config or field]}'


def point(control: str):
    if control in FIELDS:
        return at(cls=EDIT, nth=FIELDS.index(control), tree="first")
    return at(control, tree="first")


def tap(control: str) -> list:
    return [touch("down", 0, point(control)), touch("up", 0, point(control))]


def toolkit_tap(control: str):
    """A tap the toolkit takes itself (`text tap`)."""
    return text("tap", point(control))


def controls(ctx) -> str | None:
    t = ctx.trees["first"]
    if len([n for n in t.nodes if n.cls == EDIT]) < len(FIELDS):
        return f"fewer than {len(FIELDS)} EditTexts in the dump"
    try:
        for b in BUTTONS:
            t.find(text=b)
    except LookupError as e:
        return str(e)
    return None


def capped_height() -> list:
    return [*tap("size"), expect(re.compile(r"text capped \d+"))]


def capped_grew(ctx) -> str | None:
    one, two, three = (int(m[1]) for m in ctx.matches(r"^text capped (\d+)$")[:3])
    return None if one < two == three else f"capped heights {one}, {two}, {three}: want growth to two lines, then the same"


def one_letter(ctx) -> str | None:
    """The typed letter is all the field has: the digit before it never got there."""
    got = [m[1] for m in ctx.matches('text after "([^"]*)"')]
    return None if len(got) == 1 and re.fullmatch(r"\\u[0-9a-f]{4}|[a-z]", got[0], re.I) else f"the field had {got}, want one letter"


def goes_on(reply: dict) -> bool:
    return any(label == "name" and re.fullmatch("filled.", value or "") for (_, label), value in zip(reply["labels"], reply["values"]))


def cursors_only(ctx) -> str | None:
    got = [m[1] for m in ctx.matches(r'text show "filled" (\d+,\d+)')]
    return next((f"a tap selected {range_}" for range_ in got if len({*range_.split(",")}) == 2), None)


def edge_of(hint: str):
    """Just inside the field's left edge."""
    def point(ctx) -> tuple[float, float]:
        x, y, _, h = next(f for (_, label), f in zip(ctx.reply["labels"], ctx.reply["frames"]) if label == hint)
        return x + 3, y + h / 2
    return point


SCENARIOS = [
    # BaseInputConnection.replaceText edits the text itself; an expected failure (:=bug-tracker::ATL-517=:)
    Scenario("compose", Start(source("text"), "dev/dine/text/TextActivity", env={"ATL_DUMP_VIEWTREE": "1"}), lines=LINES, steps=[
        tree(name="first"),
        *tap("name"),
        expect("text focus name true", keyboard("on", "name")),
        text("compose", "ni"),
        wait('^edit: "ni" 2,2$', '^text before 0 0 2 ""$', '^text on 0 0 2 "ni"$', '^text after "ni"$'),
        text("compose", "nic"),
        wait('^text before 0 2 3 "ni"$', '^text on 0 2 3 "nic"$', '^text after "nic"$'),
    ]),
    Scenario("main", Start(source("text"), "dev/dine/text/TextActivity", env={"ATL_DUMP_VIEWTREE": "1"}),
             lines=LINES, steps=[
        tree(name="first", check=controls),
        # a tap focuses the field through Java and brings the keyboard
        *tap("name"),
        expect("text focus name true", keyboard("on", "name")),
        # the filter drops the digit: watchers see the filtered insertion, the field gets it back
        text("commit", "hi1"),
        expect('edit: "hi1" 3,3', 'text before 0 0 2 ""', 'text on 0 0 2 "hi"', 'text after "hi"', 'edit: "hi" 2,2'),
        text("delete", 1, 0),
        expect('edit: "h" 1,1', 'text before 1 1 0 "hi"', 'text on 1 1 0 "h"', 'text after "h"'),
        # a pair of UTF-16 units: a delete of 2 before the caret takes it whole
        text("commit", "😀"),
        expect('edit: "h😀" 3,3', 'text before 1 0 2 "h"', r'text on 1 0 2 "h\ud83d\ude00"', r'text after "h\ud83d\ude00"'),
        text("delete", 2, 0),
        expect('edit: "h" 1,1', r'text before 1 2 0 "h\ud83d\ude00"', 'text on 1 2 0 "h"', 'text after "h"'),
        text("select", 0, 1),
        expect('edit: "h" 0,1'),
        text("commit", "Yo"),
        expect('edit: "Yo" 2,2', 'text before 0 1 2 "h"', 'text on 0 1 2 "Yo"', 'text after "Yo"'),
        # Java's setText during a composition: the field keeps its marked text, the commit lands at
        # Java's cursor
        text("compose", "ni"),   # what the watchers hear of it: `compose`
        wait('^edit: "Yoni" 4,4$'),
        *tap("fill"),
        wait('^text after "filled"$', "^edit: drop 6$"),
        text("commit", "你"),
        wait(r'^text after "filled\\u4f60"$', '^edit: "filled你" 7,7$'),
        # a report still on its way: Java's snapshot is dropped, the report lands at Java's cursor
        text("hold"),
        text("commit", "1x"),
        expect('edit: "filled你1x" 9,9'),
        *tap("fill"),
        expect("text fill", r'text before 0 7 6 "filled\u4f60"', 'text on 0 7 6 "filled"', 'text after "filled"',
               "edit: drop 7"),
        text("release"),
        expect('text before 6 0 1 "filled"', 'text on 6 0 1 "filledx"', 'text after "filledx"', 'edit: "filledx" 7,7'),
        *tap("show"),
        expect('text show "filledx" 7,7'),
        # Next: the listener sees it, focus and the keyboard move on
        text("action"),
        expect("text action name 5", "text focus name false", "text focus notes true", keyboard("off", "name"),
               keyboard("on", "notes")),
        # a tap the toolkit takes itself moves Java's focus
        toolkit_tap("pin"),
        expect(keyboard("off", "notes"), keyboard("on", "pin"), "text focus notes false", "text focus pin true"),
        text("commit", "1a2345"),
        expect('edit: "1a2345" 6,6', 'text pin "123"', 'edit: "123" 3,3'),
        # Done hides the keyboard, focus stays
        text("action"),
        expect(keyboard("off", "pin")),
        text("commit", "9"),
        expect("text: no field"),
        # IME_FLAG_NO_ENTER_ACTION: return is an Enter key; the listener takes its down, then its up
        toolkit_tap("enter"),
        expect(keyboard("on", "enter"), "text focus pin false", "text focus enter true"),
        text("action"),
        expect("text action enter 0 key 0", "text action enter 0 key 1"),
        # maxLines 2: the capped field grows to two lines, then keeps its height
        toolkit_tap("capped"),
        expect(keyboard("off", "enter"), keyboard("on", "capped"), "text focus enter false", "text focus capped true"),
        *capped_height(),
        text("commit", "1\n2"),
        expect(r'edit: "1\n2" 3,3', r'text capped "1\n2"'),
        *capped_height(),
        text("commit", "\n3\n4"),
        expect(r'edit: "1\n2\n3\n4" 7,7', r'text capped "1\n2\n3\n4"'),
        *capped_height(),
        check(capped_grew),
        # a bare EditText is multi-line: return is a newline
        toolkit_tap("notes"),
        expect(keyboard("off", "capped"), keyboard("on", "notes"), "text focus capped false", "text focus notes true"),
        text("commit", "a\nb"),
        expect(r'edit: "a\nb" 3,3', r'text notes "a\nb"'),
        text("action"),
        expect(r'edit: "a\nb\n" 4,4', r'text notes "a\nb\n"'),
        # a password's text is hidden as the transformation says, not as the input type: the toggle
        # shows it and hides it again, the keyboard goes on learning nothing
        toolkit_tap("reveal"),
        expect(keyboard("off", "notes"), keyboard("on", "reveal"), "text focus notes false", "text focus reveal true"),
        *tap("eye"),
        expect("text eye shown"),
        toolkit_tap("notes"),
        expect(keyboard("off", "reveal", "revealed"), keyboard("on", "notes"), "text focus reveal false",
               "text focus notes true"),
        toolkit_tap("reveal"),
        expect(keyboard("off", "notes"), keyboard("on", "reveal", "revealed"), "text focus notes false",
               "text focus reveal true"),
        *tap("eye"),
        expect("text eye hidden"),
        toolkit_tap("notes"),
        expect(keyboard("off", "reveal"), keyboard("on", "notes"), "text focus reveal false", "text focus notes true"),
        # Android's own tap rule, for a tap the toolkit takes: a field with showSoftInputOnFocus false
        # or no input type takes the focus and shows no keyboard until the app asks for one; one with
        # no input type has its edits refused; a field no tap focuses takes none
        text("dismiss"),
        expect(keyboard("off", "notes")),
        toolkit_tap("calc"),
        expect("text focus notes false", "text focus calc true"),
        text("commit", "x"),
        expect("text: no field"),
        *tap("calckeys"),
        expect(keyboard("on", "calc"), "text calckeys true"),
        text("commit", "7"),
        expect('edit: "7" 1,1', 'text calc "7"'),
        text("dismiss"),
        expect(keyboard("off", "calc")),
        toolkit_tap("locked"),
        expect("text focus calc false", "text focus locked true"),
        *tap("lockedkeys"),
        expect(keyboard("on", "locked"), "text lockedkeys true"),
        text("commit", "x"),
        expect("edit: refused"),
        text("dismiss"),
        expect(keyboard("off", "locked")),
        toolkit_tap("nofocus"),
        toolkit_tap("date"),
        expect(keyboard("on", "date"), "text focus locked false", "text focus date true"),
        text("commit", "1x/2"),
        expect('edit: "1x/2" 4,4', 'text date "1/2"', 'edit: "1/2" 3,3'),
        toolkit_tap("notes"),
        expect(keyboard("off", "date"), keyboard("on", "notes"), "text focus date false", "text focus notes true"),
        # focus moves with the keyboard up: the keyboard follows; the toolkit takes the keyboard away
        # (as uikit does when its field loses focus): the next Back goes back at once
        *tap("name"),
        expect("text focus notes false", "text focus name true", keyboard("off", "notes"), keyboard("on", "name")),
        text("dismiss"),
        expect(keyboard("off", "name")),
        back(),
        expect("host: task back app"),
        restore(),
        expect("host: task front host"),
        # Back hides the keyboard first: the activity, still in front, answers a tap; then it goes back
        *tap("name"),
        expect(keyboard("on", "name")),
        back(),
        expect(keyboard("off", "name")),
        *capped_height(),
        back(),
        expect("host: task back app"),
    ]),
    # gtk: text put through the agent's insert into a GtkText; the field shows what Java holds, which
    # the agent words as "hint: text". The filter drops the digit, Java's setText reaches the field,
    # inserting goes on at Java's cursor
    Scenario("inserting", Start(source("text"), "dev/dine/text/TextActivity"), targets=("gtk",), steps=[
        wait("text shown"),
        insert("name", "hi1"),
        wait('text after "hi"'),
        field("name", "hi"),
        activate("fill"),
        wait('text after "filled"'),
        field("name", "filled"),
        insert("name", "!"),
        wait('text after "filled!"'),
        field("name", "filled!"),
    ]),
    # a Return pressed in the same main-loop call as an inserted character reaches Java after it
    Scenario("key-behind-text", Start(source("text"), "dev/dine/text/TextActivity"), targets=("gtk",),
             lines=(re.compile("text enter-key"),), steps=[
        wait("text shown"),
        insert("name", "o", RETURN),
        expect('text enter-key "o"'),
    ]),
    # GTK gives input where Android's dispatch does: to a field in a disabled ScrollView and to a
    # transparent one, not to a disabled one; an activation of a field under blocksDescendants, whose
    # focus Java refuses, leaves GTK's focus on the field Java holds focused
    Scenario("input-state", Start(source("text"), "dev/dine/text/InputStateActivity"), targets=("gtk",),
             lines=(re.compile("inputstate focus blocked"),), steps=[
        wait("inputstate shown"),
        *(s for hint, on in (("scrolled", True), ("faded", True), ("off", False), ("blocked", True))
          for s in (state(hint), replied(sensitive=on))),
        activate("scrolled"),
        wait("inputstate focus scrolled true"),
        activate("blocked"),
        settle(3000),
        poll(state("blocked"), lambda r: not r["focused"], 3, "GTK's focus didn't leave the field under blocksDescendants"),
        poll(state("scrolled"), lambda r: r["focused"], 3, "GTK's focus didn't go back to the field Java holds focused"),
    ]),
    # an app hears what a keyboard types after its filter; the field shows what the app made of it. An app-code test holds the
    # watcher's own calls
    Scenario("type-ios", Start(source("text"), "dev/dine/text/TextActivity"), targets=("ios",), steps=[
        shows("name"),
        scenario.tap("name"),
        wait("text focus name true"),
        press("1"),   # the filter drops digits
        press("a"),   # a letter of the phone's keyboard layout
        wait('text after "[^"]+"'),
        check(one_letter),
        activate("fill"),   # the keyboard covers it
        wait('text after "filled"'),
        field("name", "filled"),
        press("a"),
        wait('text after "filled[^"]+"'),
        poll(scenario.Command("ls"), goes_on, 5, "the field doesn't show the letter behind the app's text"),
        # a selection that ends before it starts stays the app's: UIKit's range is ordered, and showing it is no change
        activate("reverse"),
        wait("text reversed 5,2"),
        activate("name"),   # an accessibility click moves no cursor
        activate("show"),
        wait('text show "filled[^"]+" 5,2'),
        # Return where the app asked for no action is an Enter key: IME_NULL
        scenario.tap("enter"),
        wait("text focus enter true"),
        press("return"),
        wait("text action enter 0 key 0"),
    ]),
    # a tap selects no word; an expected failure (:=bug-tracker::ATL-530=:), which some of the taps don't show
    Scenario("cursor-word-ios", Start(source("text"), "dev/dine/text/TextActivity"), targets=("ios",), steps=[
        shows("name"),
        activate("fill"),
        field("name", "filled"),
        *(step for i in range(4) for step in (
            finger(at("name", dx=100) if i % 2 else edge_of("name")), activate("show"), wait('text show "filled" '), field("name", "filled"), pause(0.4))),
        check(cursors_only),
    ]),
    # Editor.onTouchUpEvent: a tap puts the cursor under the finger; keys then type there
    Scenario("cursor-ios", Start(source("text"), "dev/dine/text/TextActivity"), targets=("ios",), steps=[
        shows("enter"),
        scenario.tap("enter"),
        wait("text focus enter true"),
        press("1"),
        press("2"),   # digits: a letter follows the keyboard's layout
        field("enter", "12"),
        finger(edge_of("enter")),
        activate("show"),
        wait("text enter at 0,0"),
        press("3"),
        field("enter", "312"),
        finger(at("enter", dx=100)),   # past the text's end
        activate("show"),
        wait("text enter at 3,3"),
        press("4"),
        field("enter", "3124"),
        activate("select"),
        wait("text selectable"),
        shows("Error: disk full"),
    ]),
]
