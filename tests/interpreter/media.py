"""The media APK (apks/media/): its sections log `media: <feature> <step> <result>`, then `media
done`, and MainActivity finishes, so ATL exits 0 by itself. headless answers as the `none`
backend, whose clock plays in real time; gtk's output goes to the test sink in real time
(ATL_TEST_MEDIA_SINK), silent, and its volume is the PC's, which the APK only reads. What this
can't show, a tone heard, `ByHandActivity` (its tone button) shows a person."""

from scenario import Scenario, Start, check, ends, logged, source

START = Start(source("media"), "dev/dine/media/MainActivity")
RATE = 48000
BUFFER = 516   # AudioSystem::calculateMinFrameCount at 48000 Hz and 256 frames per buffer


def second_write(ctx) -> str | None:
    """RATE + BUFFER frames written through a BUFFER-frame track: the write returns after RATE
    played, a second, on next to no CPU time."""
    m = ctx.matches(r"^media: out write (\d+) in (\d+) ms cpu (\d+) ms$")
    if not m:
        return 'no "media: out write" line'
    wrote, ms, cpu = (int(n) for n in m[-1].groups())
    if wrote != (RATE + BUFFER) * 2:
        return f"wrote {wrote} shorts, wanted {(RATE + BUFFER) * 2}"
    if not 950 <= ms <= 1300:
        return f"the write took {ms} ms, wanted 950 to 1300"
    if cpu >= 100:
        return f"the write took {cpu} ms of CPU time: it spun"
    return None


def music_volume(ctx) -> str | None:
    m = ctx.matches(r"^media: volume music (\d+) ring (\d+)$")
    if not m or not (0 <= int(m[-1][1]) <= 15 and 0 <= int(m[-1][2]) <= 7):
        return "no music volume within 0 to 15 and ring within 0 to 7"
    return None


SCENARIOS = [
    Scenario("main", START, targets=("headless",), serial=True, steps=[
        ends(0),
        logged("^media done$"),
        logged(f"^media: out min-buffer {BUFFER * 4}$",
               f"^media: out open state 1 play-state 1 frames {BUFFER} stream 3 session-odd true$",
               "^media: out volume 0$",
               "^media: out head-after-write true$",
               "^media: out timestamp true near-now true behind-head true$",
               "^media: out paused play-state 2 head-holds true$",
               "^media: out stopped play-state 1 head 0$",
               "^media: out replayed head 0$",
               f"^media: out non-blocking {BUFFER * 2} of {BUFFER * 2}$",
               "^media: out released state 0 write -3$",
               "^media: out play-after-release IllegalStateException$",
               "^media: out float write 480 bytes -3$",
               "^media: out static state 2$",
               "^media: out static write 9600 state 1$",
               r"^media: out marker head-reached true after \d+ ms on-main true$"),
        check(second_write),
        logged("^media: volume max 15 7 7 7 7 5$",
               "^media: volume min 0 0 1 0 0 1$",
               "^media: volume music 5 ring 2$",
               f"^media: volume rate {RATE} frames 256 other null$",
               "^media: volume music-active false$"),
        logged("^media: none out open$", "^media: none out write$", "^media: none out wait$", "^media: none out played$",
               "^media: none out start$", "^media: none out timestamp$", "^media: none out pause$", "^media: none out stop$", "^media: none out flush$",
               "^media: none out gain$", "^media: none out close$", "^media: none out rate$",
               "^media: none out frames_per_buffer$", "^media: none volume get$"),
    ]),
    # apart from main, as its start differs
    Scenario("main-gtk", Start(START.apk, START.activity, env={"ATL_TEST_MEDIA_SINK": "realtime"}), targets=("gtk",),
             serial=True, steps=[
        ends(0),
        logged("^media done$"),
        logged(f"^media: out min-buffer {BUFFER * 4}$", "^media: out head-after-write true$",
               "^media: out timestamp true near-now true behind-head true$",
               "^media: out stopped play-state 1 head 0$", "^media: out replayed head 0$",
               r"^media: out marker head-reached true after \d+ ms on-main true$",
               "^media: volume max 15 7 7 7 7 5$", f"^media: volume rate {RATE} frames 256 other null$"),
        check(second_write),
        check(music_volume),
    ]),
]
