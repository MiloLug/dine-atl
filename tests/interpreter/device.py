"""The device APK (apks/device/): its sections log `device: <feature> <step> <result>`, then
`device done`, and its only activity finishes, so ATL exits 0 by itself. headless answers as the
`none` backend; gtk's answers depend on the PC; the phone's sensors are read lying still and face
up. What lying still can't show is left to a person: the gyroscope's sign (a turn), TYPE_ORIENTATION's
pitch and roll signs and the accelerometer's x and y (a tilt), the field's z sign (hemisphere); and a
frame error near north, south or the diagonals (one run sees one heading, logged as `azimuth`)."""

from scenario import Scenario, Start, absent, check, ends, logged, only, source, wait

START = Start(source("device"), "dev/dine/device/MainActivity")

# the sensor types of ios's device backend: accelerometer, gyroscope, magnetic field, gravity,
# linear acceleration, rotation vector, game rotation vector, orientation
IOS_SENSORS = "1,4,2,9,10,11,15,3"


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
        (r"^device: sensors frame-error ([\d.]+)$", 0, 0.1, "the rotation vector's matrix against gravity's and the field's"),
        (r"^device: sensors magnetic-norm ([\d.]+)$", 50, 30, "|the field| in µT"),
        (r"^device: sensors orientation-error ([\d.]+)$", 0, 10, "TYPE_ORIENTATION against gravity's and the field's frame, degrees"),
        (r"^device: sensors stamp-lag-ms (\d+)$", 0, 100, "the median event's timestamp against elapsedRealtimeNanos at receipt, ms"),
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


SCENARIOS = [
    Scenario("main", START, targets=("headless", "gtk"), steps=[
        ends(0),
        logged("^device done$"),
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
        check(one_network),
    ]),
    Scenario("main-ios", START, targets=("ios",), steps=[
        wait("device done", "nav: container dismissed exit"),
        ends(0),
        logged(f"^device: sensors list 8 {IOS_SENSORS}$", "^device: sensors register-null false$",
               "^device: sensors after-unregister 0$"),
        logged("^device: vibrator has-vibrator true$", "^device: vibrator amplitude-control true$",
               "^device: vibrator one-shot returned$", "^device: vibrator haptic true$"),
        logged(r"^device: connectivity active \d+$", r"^device: connectivity default available \d+$",
               "^device: connectivity default blocked false$", "^device: connectivity default unregistered$"),
        check(one_network),
        check(phone_sensors),
    ]),
]
