"""The media APK (apks/media/): its sections log `media: <feature> <step> <result>`, then `media
done`, and MainActivity finishes, so ATL exits 0 by itself. Its SoundPool section loads its own
res/raw wav and ogg and plays them at volume 0. headless answers as the `none`
backend, whose clock plays in real time; gtk's output goes to the test sink in real time
(ATL_TEST_MEDIA_SINK), silent, and its volume is the PC's, which the APK only reads. On the phone
the output is the engine's, silent: the tracks play at volume 0. What this can't show, a tone
heard, `ByHandActivity` (its Start tone and Stop tone buttons) shows a person."""

from scenario import Scenario, Start, check, ends, logged, source, wait

START = Start(source("media"), "dev/dine/media/MainActivity")
RATE = 48000
BUFFER = 516   # AudioSystem::calculateMinFrameCount at 48000 Hz and 256 frames per buffer


def second_write(low: int, high: int):
    """RATE + N frames written through an N-frame track: the write returns after RATE played, a
    second (low to high ms), on next to no CPU time."""
    def grade(ctx) -> str | None:
        opened = ctx.matches(r"^media: out open state 1 play-state 1 frames (\d+) ")
        m = ctx.matches(r"^media: out write (\d+) in (\d+) ms cpu (\d+) ms$")
        if not opened or not m:
            return 'no "media: out open" or "media: out write" line'
        frames = int(opened[-1][1])
        wrote, ms, cpu = (int(n) for n in m[-1].groups())
        if wrote != (RATE + frames) * 2:
            return f"wrote {wrote} shorts, wanted {(RATE + frames) * 2}"
        if not low <= ms <= high:
            return f"the write took {ms} ms, wanted {low} to {high}"
        if cpu >= 100:
            return f"the write took {cpu} ms of CPU time: it spun"
        return None
    return grade


def big_pass(ctx) -> str | None:
    """A second written while the device takes 4096 frames a pass: the room holds two, so the
    write takes about a second, less what the room holds; one that grew no room takes about two."""
    m = ctx.matches(r"^media: out big-pass 4096 write (\d+) ms holds-two true$")
    if not m:
        return 'no "media: out big-pass 4096 write N ms holds-two true" line'
    if not 500 <= int(m[-1][1]) <= 1400:
        return f"the write took {m[-1][1]} ms, wanted 500 to 1400"
    return None


def music_volume(ctx) -> str | None:
    m = ctx.matches(r"^media: volume music (\d+) ring (\d+)$")
    if not m or not (0 <= int(m[-1][1]) <= 15 and 0 <= int(m[-1][2]) <= 7):
        return "no music volume within 0 to 15 and ring within 0 to 7"
    return None


# AOSP 10's ids and statuses: samples and streams count from 1, a decoded file's status is 0
SOUNDS = ("^media: sound load 1 2$", "^media: sound loaded wav 0 ogg 0$", "^media: sound play 1 2$",
          "^media: sound unload true true false$")

SCENARIOS = [
    Scenario("main", START, targets=("headless",), serial=True, steps=[
        ends(0),
        logged("^media done$"),
        logged(*SOUNDS, "^media: sound rendered false$"),
        logged(f"^media: out min-buffer {BUFFER * 4}$",
               f"^media: out open state 1 play-state 1 frames {BUFFER} stream 3 session-odd true$",
               "^media: out volume 0$",
               "^media: out head-after-write true$",
               "^media: out rendered false$",
               "^media: out timestamp true near-now true behind-head true$",
               "^media: out paused play-state 2 head-holds true$",
               "^media: out stopped play-state 1 head 0$",
               "^media: out replayed head 0$",
               f"^media: out non-blocking {BUFFER * 2} of {BUFFER * 2}$",
               "^media: out released state 0 write -3$",
               "^media: out play-after-release IllegalStateException$",
               "^media: out float write 480 bytes -3$",
               "^media: out big-pass 0$",
               "^media: out static state 2$",
               "^media: out static write 9600 state 1$",
               r"^media: out marker head-reached true after \d+ ms on-main true$"),
        check(second_write(950, 1300)),
        logged("^media: volume max 15 7 7 7 7 5$",
               "^media: volume min 0 0 1 0 0 1$",
               "^media: volume music 5 ring 2$",
               f"^media: volume rate {RATE} frames 256 other null$",
               "^media: volume music-active false$"),
        logged("^media: none out open$", "^media: none out frames$", "^media: none out write$", "^media: none out wait$", "^media: none out played$",
               "^media: none out start$", "^media: none out timestamp$", "^media: none out pause$", "^media: none out stop$", "^media: none out flush$",
               "^media: none out gain$", "^media: none out close$", "^media: none out rate$",
               "^media: none out frames_per_buffer$", "^media: none volume get$",
               "^media: none sound load$", "^media: none voice play$", "^media: none voice active$",
               "^media: none voice stop$", "^media: none sound unload$"),
    ]),
    # apart from main, as its start differs
    Scenario("main-gtk", Start(START.apk, START.activity, env={"ATL_TEST_MEDIA_SINK": "realtime"}), targets=("gtk",),
             serial=True, steps=[
        ends(0),
        logged("^media done$"),
        logged(*SOUNDS, "^media: sound rendered false$"),
        logged(f"^media: out min-buffer {BUFFER * 4}$", "^media: out head-after-write true$", "^media: out rendered false$",
               "^media: out timestamp true near-now true behind-head true$",
               "^media: out stopped play-state 1 head 0$", "^media: out replayed head 0$", "^media: out big-pass 0$",
               r"^media: out marker head-reached true after \d+ ms on-main true$",
               "^media: volume max 15 7 7 7 7 5$", f"^media: volume rate {RATE} frames 256 other null$"),
        check(second_write(950, 1300)),
        check(music_volume),
    ]),
    # no focus request: a GAIN would pause the phone's music
    Scenario("main-ios", START, targets=("ios",), steps=[
        wait("media done", "nav: container dismissed exit"),
        ends(0),
        logged(*SOUNDS, "^media: sound rendered true$"),
        logged("^media: out head-after-write true$", "^media: out rendered true$",
               "^media: out timestamp true near-now true behind-head true$",
               "^media: out paused play-state 2 head-holds true$", "^media: out stopped play-state 1 head 0$",
               "^media: out replayed head 0$", r"^media: out non-blocking (\d+) of \1$",
               "^media: out released state 0 write -3$", "^media: out static write 9600 state 1$",
               r"^media: out marker head-reached true after \d+ ms on-main true$",
               "^media: volume max 15 7 7 7 7 5$", r"^media: volume rate (44100|48000) frames [1-9]\d* other null$"),
        check(second_write(900, 1500)),
        check(big_pass),
        check(music_volume),
    ]),
]
