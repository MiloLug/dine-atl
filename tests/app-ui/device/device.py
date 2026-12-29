# SPDX-License-Identifier: MIT
"""The device APK (apks/device/): its sections log `device: <feature> <step> <result>`, then
`device done`, and MainActivity finishes, so ATL exits 0 by itself. headless answers as the
`none` backend; gtk's answers depend on the PC; the phone's sensors are read lying still and face
up. Nothing here needs the room's magnetic field, which bends its heading by tens of degrees: the
rotation vector is graded against gravity and TYPE_ORIENTATION, not against the field. What this
can't show (the heading frame, the field's axes, a turn's and a tilt's signs) `ByHandActivity`
(the "device by hand" tile) shows a person."""

import re

from scenario import Scenario, Start, absent, activate, check, ends, logged, only, source, wait

START = Start(source("device"), "dev/dine/device/MainActivity")
ALLOW_LOCATION = "Allow only while using the app"
LOCATION = r"\[android.permission.ACCESS_FINE_LOCATION, android.permission.ACCESS_COARSE_LOCATION\]"

# the sensor types of ios's device backend: accelerometer, gyroscope, magnetic field, gravity,
# linear acceleration, rotation vector, game rotation vector, orientation, pressure, step counter,
# step detector; the row starts none of the last three (their first start may bring iOS's Motion
# prompt)
IOS_SENSORS = "1,4,2,9,10,11,15,3,6,19,18"


def number(ctx, pattern: str) -> float | None:
    m = ctx.matches(pattern)
    return float(m[-1][1]) if m else None


def phone_sensors(ctx) -> str | None:
    events = ctx.matches(r"^device: sensors events accelerometer (\d+) gravity (\d+) linear (\d+) rotation (\d+)$")
    more = ctx.matches(r"^device: sensors events magnetic (\d+) orientation (\d+)$")
    if not events or not more or min(int(n) for n in events[-1].groups() + more[-1].groups()) == 0:
        return "a motion sensor sent no events while the six ran together"
    bounds = (
        (r"^device: sensors gravity ([\d.]+)$", 9.81, 0.5, "|gravity| in m/s²"),
        (r"^device: sensors rotation-norm ([\d.]+)$", 1, 0.01, "the rotation vector's norm"),
        (r"^device: sensors sum-error ([\d.]+)$", 0, 1, "accelerometer - gravity - linear acceleration, per axis"),
        (r"^device: sensors accelerometer-z (-?[\d.]+)$", 9.81, 1.5, "the accelerometer's z face up, m/s²"),
        (r"^device: sensors stamp-lag-ms (\d+)$", 0, 100, "the median event's timestamp against elapsedRealtimeNanos at receipt, ms"),
        (r"^device: sensors tilt-error ([\d.]+)$", 0, 0.05, "the rotation vector's up axis against gravity's"),
        (r"^device: sensors orientation-error ([\d.]+)$", 0, 1, "TYPE_ORIENTATION against the rotation vector's frame, degrees"),
    )
    for pattern, want, within, what in bounds:
        got = number(ctx, pattern)
        if got is None or abs(got - want) > within:
            return f"{what}: {got}, wanted {want} ± {within}"
    return None


def one_network(ctx) -> str | None:
    """The first reads and the default callback see the same network, whatever the machine's: a
    backend that answers before its monitor settled reads offline, then calls back available."""
    active = ctx.matches(r"^device: connectivity active (\S+)$")
    info = ctx.matches(r"^device: connectivity info (\S+)")
    available = ctx.matches(r"^device: connectivity default available (\d+)$")
    if not active or not info:
        return "no connectivity reads"
    net, kind = active[-1][1], info[-1][1]
    heard = available[-1][1] if available else None
    if (net == "null") != (kind == "null"):
        return f"active {net}, but info {kind}"
    if net != (heard or "null"):
        return f"active {net}, but the default callback heard {heard or 'no network'}"
    return None


# AOSP's answers to an app without a location permission
NO_LOCATION = (
    "^" + re.escape('device: location request-gps SecurityException: "gps" location provider requires '
                    'ACCESS_FINE_LOCATION permission.') + "$",
    "^" + re.escape('device: location last-network SecurityException: "network" location provider requires '
                    'ACCESS_COARSE_LOCATION or ACCESS_FINE_LOCATION permission.') + "$",
    r"^device: location allowed-providers \[\]$",
)

SCENARIOS = [
    Scenario("main", Start(START.apk, START.activity, env={"ATL_DIALOG_ANSWERS": ALLOW_LOCATION}),
             targets=("headless", "gtk"), steps=[
        ends(0),
        logged("^device done$"),
        logged("^device: permissions check-fine denied$", "^device: permissions check-coarse denied$",
               "^device: permissions rationale-before false$", "^device: permissions rationale-after false$"),
        only("headless", logged(
            "^" + re.escape('dialog: show title="Allow device to access this device\'s location?" '
                            f'positive="{ALLOW_LOCATION}" negative="Deny"') + "$",
            f"^device: permissions result {LOCATION} granted,granted$",
        )),
        # ATL_UGLY_ENABLE_LOCATION unset: desktop-linux's host denies location
        only("gtk", logged(f"^device: permissions result {LOCATION} denied,denied$")),
        only("headless", logged(
            "^device: none sensors list$",
            "^device: sensors list 0$",
            "^device: sensors register-null false$",
            "^device: sensors accelerometer null$",
        )),
        only("headless", absent("^device: none sensors (start|stop)$")),
        only("headless", logged(
            "^device: vibrator has-vibrator false$",
            "^device: vibrator amplitude-control false$",
            "^device: vibrator one-shot returned$",
            "^device: vibrator haptic false$",
            "^device: none vibrator present$",
            "^device: none vibrator amplitude_control$",
            "^device: none vibrator off$",
            "^device: none vibrator on$",
        )),
        only("headless", logged(
            "^device: none connectivity get$",
            "^device: connectivity active 100$",
            "^device: connectivity info WIFI true$",
            r"^device: connectivity capabilities \[ Transports: WIFI Capabilities: NOT_METERED&INTERNET&NOT_RESTRICTED"
            r"&TRUSTED&NOT_VPN&VALIDATED&NOT_ROAMING&FOREGROUND&NOT_CONGESTED&NOT_SUSPENDED\]$",
            "^device: connectivity metered false$",
            "^device: connectivity restrict-background 1$",
            "^device: connectivity mobile-info DISCONNECTED$",
            "^device: connectivity default available 100$",
            "^device: connectivity default capabilities 100$",
            "^device: connectivity default link 100$",
            "^device: connectivity default blocked false$",
            "^device: connectivity default unregistered$",
            "^device: connectivity register-twice returned$",
            "^device: connectivity unregister-twice returned$",
            "^device: connectivity unregister-unknown IllegalArgumentException: NetworkCallback was not registered$",
        )),
        # no machine provider headless: a test provider's fix through the hooks
        only("headless", logged(
            r"^device: location providers \[passive\]$",
            "^device: location enabled true$",
            "^device: location passive-enabled true$",
            "^device: location last-passive null$",
            "^device: location test-provider 0$",
            "^device: location requested start 0 0$",
            "^device: location fix gps 50.45 30.5 alt 180.0 speed 1.5 bearing 90.0 accuracy 4.0 vertical 3.0 "
            "time 1700000000000 on-main true$",
            "^device: location removed stop 0$",
        )),
        only("gtk", logged(*NO_LOCATION)),
        check(one_network),
    ]),
    # Deny: iOS's own prompt never shows
    Scenario("main-ios", START, targets=("ios",), steps=[
        wait("dialog: presented"),
        activate("Deny"),
        wait("device done", "nav: container dismissed exit"),
        ends(0),
        logged(f"^device: sensors list {IOS_SENSORS.count(',') + 1} {IOS_SENSORS}$", "^device: sensors register-null false$",
               "^device: sensors after-unregister 0$"),
        logged("^device: vibrator has-vibrator true$", "^device: vibrator amplitude-control true$",
               "^device: vibrator one-shot returned$", "^device: vibrator haptic true$"),
        logged(r"^device: connectivity active \d+$", r"^device: connectivity default available \d+$",
               "^device: connectivity default blocked false$", "^device: connectivity default unregistered$"),
        logged("^device: permissions rationale-before false$",   # no answer of an earlier run
               f"^device: permissions result {LOCATION} denied,denied$", "^device: permissions rationale-after true$"),
        logged(*NO_LOCATION),
        check(one_network),
        check(phone_sensors),
    ]),
]
