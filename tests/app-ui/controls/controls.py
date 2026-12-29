# SPDX-License-Identifier: MIT
"""The controls APK's ControlsActivity (apks/controls/) through touches and keys at controls found
by their text in the first layout's dump, the ImageButton by its class. All caps upper-case the
shown text ("push" as "PUSH") and Html's bold stays a text run over "BOLD"; a size span and a
superscript change their runs once, a span set after setText is a run, and a monospace view's runs
keep its family. A tap clicks a Button, the disabled "locked" takes no click, a CheckBox and a
Switch toggle, a RadioButton checks and unchecks the group's other one but never itself, a
ToggleButton shows its on text, the ImageButton clicks, Tab then Enter clicks the focused first
button, ESC is Back on the task root. The toggled text and the states reach the toolkit too: a dump
shows them (checked, pressed, disabled). BareColorActivity: a theme with no text color leaves the
toolkit its own until a textColor sets one; a hint shows in the theme's hint color. `gravity` (gtk)
checks where GravityActivity's XML `layout_gravity` puts each child. `tap-ios`: a finger on each kind of control."""

import re

from scenario import Scenario, Start, at, check, dump, expect, key, shows, source, text, touch, tree, wait
import scenario as ctl
from shared import want

LINES = (re.compile(r"^controls (click|checked|radio) "), "host: task ")
CONTROLS = ("PUSH", "locked", "framed", "check", "red", "green", "switch", "lamp off", "tail", "tinted", "BOLD & CAPS")
IMAGE = "android.widget.ImageButton"


def start(activity: str) -> Start:
    return Start(source("controls"), f"dev/dine/controls/{activity}", env={"ATL_DUMP_VIEWTREE": "1"})


def first(ctx) -> str | None:
    t = ctx.trees["first"]
    try:
        c = {name: t.find(text=name) for name in CONTROLS}
        t.find(cls=IMAGE)
        twice, later = t.find(text="twice up"), t.find(text="later")
    except LookupError as e:
        return str(e)
    # 160 dpi: a dp is a px, and framed's shape pads 6dp above and below
    if c["framed"].h != c["PUSH"].h + 12:
        return f"framed is {c['framed'].h} high, PUSH {c['PUSH'].h}: not the shape's padding"
    if c["locked"].states != ("disabled",) or c["PUSH"].states:
        return f"the toolkit's states: locked {c['locked'].states}, PUSH {c['PUSH'].states}"
    if c["tail"].states != ("ellipsize end",):
        return f"the toolkit's ellipsize of tail: {c['tail'].states}"
    if c["tinted"].color != "#ff336699":
        return f"the toolkit's color of tinted: {c['tinted'].color}, want #ff336699"
    if "textruns: 0-4 bold;" not in ctx.lines:
        return 'no bold text run over "BOLD"'
    shift = ctx.matches(r"controls superscript shift (-?\d+)")
    if not shift:
        return "no superscript shift logged"
    if twice.runs != f"textruns: 0-5 40px; 6-8 shift {shift[-1][1]};":
        return f"twice up runs: {twice.runs}"
    if later.runs != "textruns: 0-5 bold;":
        return f"later runs: {later.runs}"
    if t.find(text="late hint").color != "#ff654321":
        return f"the toolkit's color of a hint colored late: {t.find(text='late hint').color}"
    mono = t.find(text="mono bold")
    if mono.runs != "textruns: 0-5 family 2; 5-9 bold family 2;":
        return f"mono bold runs: {mono.runs}"
    return None


def state(text: str, *want: str):
    """The toolkit's state of the control with that text, as a dump words it."""
    def check(ctx):
        node = ctx.tree.find(text=text)
        return None if node.states == want else f'the toolkit\'s "{text}" is {node.states}, want {want}'
    return dump(check=check)


def lamp_on(ctx) -> str | None:
    node = ctx.tree.find(text="lamp on")
    if node.cls != "android.widget.ToggleButton" or node.states != ("checked",):
        return "the toolkit's ToggleButton doesn't show \"lamp on\" checked"
    return None


def tap(control: str, cls: str | None = None) -> list:
    point = at(None if cls else control, cls=cls, tree="first")
    return [touch("down", 0, point), touch("up", 0, point)]


def press(code: int) -> list:
    return [key("down", code), key("up", code)]


def bare(ctx) -> str | None:
    t = ctx.trees["first"]
    hint = ctx.matches(r"bare hint (#[0-9a-f]+)")
    try:
        colors = {name: t.find(text=name).color for name in ("bare", "bare button", "attr hint", "pick")}
    except LookupError as e:
        return str(e)
    if colors["bare"] or colors["bare button"]:
        return f"colors the toolkit got without a textColor: bare {colors['bare']}, bare button {colors['bare button']}"
    if colors["attr hint"] != "#ff123456":
        return f"the toolkit's color of a hint with android:textColorHint: {colors['attr hint']}, want #ff123456"
    if not hint or colors["pick"] != hint[-1][1]:
        return f"the toolkit's color of the hint: {colors['pick']}, want {hint[-1][1] if hint else None}"
    return None


def placed(ctx) -> str | None:
    """Where layout_gravity puts each 50x20 child of its 300x100 group, the groups stacked from the
    window's top."""
    t = ctx.trees["first"]
    want = {"frame br": (250, 80), "frame c": (125, 40), "row b": (0, 180), "row c": (50, 140), "column r": (250, 200)}
    try:
        got = {name: (n.x, n.y) for name in want for n in [t.find(text=name)]}
    except LookupError as e:
        return str(e)
    return None if got == want else f"layout_gravity placed {got}"


def switched_on(reply: dict) -> bool:
    return any(label == "switch" and value == "1" for (_, label), value in zip(reply["labels"], reply["values"]))


def above(name: str, by: float):
    """A point `by` points above the named view's top, near its left edge: a view with no text."""
    def point(ctx) -> tuple[float, float]:
        x, y, _, _ = next(f for (_, label), f in zip(ctx.reply["labels"], ctx.reply["frames"]) if label == name)
        return x + 24, y - by
    return point


SCENARIOS = [
    Scenario("main", start("ControlsActivity"), lines=LINES, steps=[
        tree(name="first", check=first),
        # a press is the toolkit's state until the finger lifts
        touch("down", 0, at("PUSH", tree="first")),
        state("PUSH", "pressed"),
        touch("up", 0, at("PUSH", tree="first")),
        expect("controls click push"),
        state("PUSH"),
        *tap("locked"),
        *tap("check"),
        expect("controls checked check true"),
        state("check", "checked"),
        *tap("check"),
        expect("controls checked check false"),
        state("check"),
        *tap("red"),
        expect("controls checked red true", "controls radio red"),
        *tap("green"),
        expect("controls checked green true", "controls checked red false", "controls radio green"),
        state("green", "checked"),
        state("red"),
        *tap("green"),
        *tap("switch"),
        expect("controls checked switch true"),
        state("switch", "checked"),
        *tap("lamp off"),
        expect("controls click toggle lamp on"),
        dump(check=lamp_on),
        *tap("image", cls=IMAGE),
        expect("controls click image"),
        *press(61),   # Tab: leaves touch mode on the first focusable view
        *press(66),   # Enter
        expect("controls click push"),
        *press(111),   # Escape
        expect("host: task back app"),
    ]),
    Scenario("bare-color", start("BareColorActivity"), steps=[tree(name="first", check=bare)]),
    Scenario("gravity", start("GravityActivity"),
             targets=("gtk",), steps=[tree(name="first", check=placed)]),
    # each control reports once, and shows its new state; what a control tells its app is app-code's `controls`
    Scenario("tap-ios", Start(source("controls"), "dev/dine/controls/ControlsActivity"), targets=("ios",), lines=LINES, steps=[
        wait("viewtree: end"),
        shows("PUSH"),
        ctl.tap("PUSH"),
        expect("controls click push"),
        ctl.tap("locked"),   # disabled
        ctl.tap("check"),
        expect("controls checked check true"),
        ctl.tap("red"),
        expect("controls checked red true", "controls radio red"),
        ctl.tap("green"),
        expect("controls checked green true", "controls checked red false", "controls radio green"),
        ctl.tap("switch"),
        expect("controls checked switch true"),
        ctl.poll(ctl.Command("ls"), switched_on, 5, "the switch doesn't show that it is on"),
        ctl.tap("lamp off"),
        expect("controls click toggle lamp on"),
        shows("lamp on"),
        ctl.finger(above("centered", 24)),   # the image button
        expect("controls click image"),
    ]),
]
