# SPDX-License-Identifier: MIT
"""The media APK (apks/media/): its sections log `media: <feature> <step> <result>`, then `media
done`, and MainActivity finishes, so ATL exits 0 by itself. Its Microphone section asks for
RECORD_AUDIO: headless and gtk answer Allow from the dialog script, the phone row Deny, so iOS's own
microphone prompt never shows; none has no microphone and gtk's host denies it
(ATL_UGLY_ENABLE_MICROPHONE unset), so no row records. Its SoundPool section loads its own
res/raw wav and ogg and plays them at volume 0. headless answers as the `none`
backend, whose clock plays in real time; gtk's output goes to the test sink in real time
(ATL_TEST_MEDIA_SINK), silent, and its volume is the PC's, which the APK only reads. On the phone
the output is the engine's, silent: the tracks play at volume 0. The speech
rows run SpeechActivity: the test sink's speech, a host without any, the phone's voices at volume 0. The
player rows run PlayerActivity: a host without a player, and the test sink in real time, where a
file is its bytes as 48000 Hz stereo. On the phone it runs too, and SourcesActivity plays each kind of
source at volume 0, one of them from an HTTP server of its own. The codec rows run CodecActivity, which
decodes packets, and files through MediaExtractor, to PCM, reads files' metadata and plays nothing: a host
without any of it, gtk's FFmpeg, the phone's AudioConverter and AVFoundation. What this can't show, a tone
heard, `ByHandActivity` (its Start tone and Stop tone buttons) shows a person."""

import re

from scenario import Scenario, Start, absent, activate, away, check, ends, logged, on, source, tap, wait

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
    """A second written while the device takes a bigger pass than before (asked for 4096 frames):
    the room holds two, so the write takes about a second, less what the room holds; one that grew
    no room takes about two. A route that keeps its pass (Bluetooth at 44100 Hz keeps 1024) leaves
    this unexercised: a note in the row's log, not a failure."""
    refused = ctx.matches(r"^media: out big-pass refused (\d+) from (\d+)$")
    if refused:
        if ctx.session:
            ctx.session.note(f"# big-pass not exercised: the device kept {refused[-1][1]} frames a pass (from {refused[-1][2]})")
        return None
    m = ctx.matches(r"^media: out big-pass (\d+) from (\d+) write (\d+) ms holds-two true$")
    if not m:
        return 'no "media: out big-pass N from M write N ms holds-two true" or "media: out big-pass refused" line'
    granted, before, ms = (int(n) for n in m[-1].groups())
    if granted <= before:
        return f"the device's pass went from {before} to {granted} frames: it didn't grow"
    if not 500 <= ms <= 1400:
        return f"the write took {ms} ms, wanted 500 to 1400"
    return None


def music_volume(ctx) -> str | None:
    m = ctx.matches(r"^media: volume music (\d+) ring (\d+)$")
    if not m or not (0 <= int(m[-1][1]) <= 15 and 0 <= int(m[-1][2]) <= 7):
        return "no music volume within 0 to 15 and ring within 0 to 7"
    return None


MICROPHONE_ASKED = (
    "^media: microphone check denied$",
    "^" + re.escape('dialog: show title="Allow media to record audio?" positive="Allow" negative="Deny"') + "$",
)
# the question's answer; no row's host lets the AudioRecord record
def microphone(result: str) -> tuple[str, ...]:
    return (f"^media: microphone result {result}$", "^media: microphone record state 0$")


# AOSP's ids and statuses: samples and streams count from 1, a decoded file's status is 0
SOUNDS = ("^media: sound load 1 2$", "^media: sound loaded wav 0 ogg 0$", "^media: sound play 1 2$",
          "^media: sound unload true true false$")

FOCUS = ("^media: focus request a 1$", "^media: focus request b 1$", "^media: focus a heard -3 on-main true$",
         "^media: focus abandon b 1$", "^media: focus a heard 1 on-main true$", "^media: focus done$")
FOCUS_DROPPED = r"removeFocusStackEntryOnDeath\(\): removing entry for "

SPEECH = Start(START.apk, "dev/dine/media/SpeechActivity", env={"ATL_TEST_MEDIA_SINK": "realtime"})


def speech(cut: str, started: bool = False):
    """The utterances' events in order, on the main thread; cut: what became of the one stopped from its
    onStart; started: the minute behind it may have started by the time of the stop."""
    wanted = ["init 0", "language 1 voice true voices true",
              *(f"{event} {id}" for id in ("one", "blank", "dots", "silence") for event in ("start", "done")),
              "start cut", "stop call 0", *([cut] if cut else []), "stopped minute false", "start last", "done last", "over"]

    def grade(ctx) -> str | None:
        got = [m[1] for m in ctx.matches(r"^media: speech (.*)$")]
        if started and "start minute" in got:
            got.remove("start minute")
            got = ["stopped minute false" if line == "stopped minute true" else line for line in got]
        return None if got == wanted else f"the speech lines are {got}, wanted {wanted}"
    return grade


PLAYER = "dev/dine/media/PlayerActivity"


def played(what: str, duration: str, part: float, late: int):
    """The end `what` came once part of the duration logged by `duration` had passed (up to late ms
    after it), on the main thread, with the position at the file's end."""
    def grade(ctx) -> str | None:
        length = ctx.matches(rf"^media: player {duration} duration (\d+)$")
        m = ctx.matches(rf"^media: player {what} after (\d+) ms at (\d+) playing false on-main true$")
        if len(length) != 1 or len(m) != 1:
            return f'not one "media: player {duration} duration N" and one "media: player {what} after N ms at N" line'
        wanted = int(length[0][1])
        after, at = int(m[0][1]), int(m[0][2])
        if not wanted * part - 2 <= after <= wanted * part + late:
            return f"{what} came after {after} ms, wanted {wanted * part:.0f} to {wanted * part + late:.0f}"
        return None if abs(at - wanted) <= 2 else f"{what} at {at}, wanted {wanted}"
    return grade


SOURCES = {"m4a": 1000, "mp3": 1000, "ogg": 250, "http": 1000}


def sources(ctx) -> str | None:
    """Every source of SourcesActivity is prepared, plays its first third in about its time, seeks to
    two thirds and ends at its end, about a third later; its loop, two and a half rounds, completes
    once."""
    for name, wanted in SOURCES.items():
        line = [ctx.matches(rf"^media: source {name} {rest}$") for rest in (
            r"duration (\d+)", r"advanced to (\d+) after (\d+) ms", r"seeked to (\d+) playing true",
            r"completed after (\d+) ms at (\d+) playing false")]
        if any(len(found) != 1 for found in line):
            return f"{name}: not one each of its duration, advanced, seeked and completed lines"
        (duration,), (at, took), (seeked,), (rest, end) = ([int(n) for n in found[0].groups()] for found in line)
        if abs(duration - wanted) > 60:
            return f"{name}: duration {duration}, wanted {wanted}"
        if not at - 60 <= took <= at + 1000:
            return f"{name}: at {at} after {took} ms"
        if abs(seeked - duration * 2 // 3) > 60:
            return f"{name}: seeked to {seeked} of {duration}"
        if not duration / 3 - 100 <= rest <= duration / 3 + 1000:
            return f"{name}: the last third of {duration} took {rest} ms"
        if end != duration:
            return f"{name}: completed at {end}, not {duration}"
        loop = ctx.matches(rf"^media: source {name} loop seeked then completed after (\d+) ms at {duration} playing false$")
        if len(loop) != 1 or not duration * 2.5 - 100 <= int(loop[0][1]) <= duration * 2.5 + 2000:
            return f"{name}: the loop didn't complete once, at {duration} after about {duration * 5 // 2} ms"
        if not ctx.matches(rf"^media: source {name} loop over at {duration} more events 0$"):
            return f"{name}: the loop went on or completed again"
    return None


def stood(ctx) -> str | None:
    """Both players stopped as Dine left the screen, before iOS put its process to sleep."""
    for name in ("m4a", "ogg"):
        m = ctx.matches(rf"^media: away {name} stood for (\d+) ms$")
        if len(m) != 1:
            return f'{name}: not one "stood for N ms" line'
        if int(m[0][1]) < 150:
            return f"{name}: moved until {m[0][1]} ms before the process slept"
    return None


def paused(ctx) -> str | None:
    """The tone, a second long, ended later than it would have without a pause."""
    m = ctx.matches(r"^media: player completed after (\d+) ms at 975 playing false on-main true$")
    if len(m) != 1:
        return 'not one "media: player completed after N ms at 975" line'
    return None if 1400 <= int(m[0][1]) <= 3000 else f"completed after {m[0][1]} ms, wanted 1400 to 3000"


CODEC = "dev/dine/media/CodecActivity"
# frames (MediaCodecTest's), those of the packet in the middle, rate, and each channel's tone
CODECS = {
    "aac": (45 * 1024, 1024, 44100, [440, 440]),
    "he-aac": (25 * 2048, 2048, 44100, [440, 440]),
    "he-aac-implicit": (25 * 2048, 2048, 44100, [440, 440]),
    "he-aac-adts": (25 * 2048, 2048, 44100, [440, 440]),
    "aac-adts": (45 * 1024, 1024, 44100, [440, 440]),
    "mp3": (40 * 1152, 1152, 44100, [440, 440]),
    "opus": (51 * 960 - 312, 960, 48000, [440, 440]),
    "opus-six": (26 * 960 - 312, 960, 48000, [300, 400, 500, 60, 700, 800]),  # AudioFormat's order: left, right, center, LFE, back pair
    "flac": (44100, 20000, 44100, [440, 440]),
}
# files through MediaExtractor: type, rate, csd-0 and csd-1, duration (None: the host's guess), frames in all and from 0.5 s on, where the
# seek modes (previous, next, closest) land for 0.5 s
FILES = {
    "m4a": ("audio/mp4a-latm", 44100, "121056e500 -", 1044898, 45 * 1024, 24 * 1024, "487619 510839 510839"),
    "mp3-file": ("audio/mpeg", 44100, "- -", None, 40 * 1152, 21 * 1152, "496326 522448 496326"),
    "mp4": ("audio/mp4a-latm", 44100, "121056e500 -", 1044898, 45 * 1024, 24 * 1024, "487619 510839 510839"),
    "he-aac-file": ("audio/mp4a-latm", 44100, "139056e5a0 -", 1160998, 25 * 2048, 15 * 2048, "464399 510839 510839"),
    "opus-file": ("audio/opus", 48000, "4f707573486561640102380180bb0000000000 a02e630000000000", 1020000, 51 * 960 - 312, 22 * 960, "500000 500000 500000"),  # 80 ms of preroll left out
    "flac-file": ("audio/flac", 44100, "664c6143800000221000100000038a00048a0ac442f00000ac44e3d5a52400c85f978eebd475ec8a10bf -", 1000000, 44100, 44100 - 5 * 4096, "464399 557278 464399"),
}
RAW_FILES = {"wav": 5512, "wav-24": 61740}  # their frames
# files whose first bytes aren't their type's usual ones: samples, type
ODD_STARTS = {
    **{f"first-{atom}": (45, "audio/mp4a-latm") for atom in ("free", "skip", "wide", "mdat", "moov")},
    "id3-flac": (9, "audio/flac"),
    "id3-aac": (45, "audio/mp4a-latm"),
}


def tone(ctx, name: str, what: str, frames: int, rate: int, tones: list[int]) -> str | None:
    m = ctx.matches(rf"^media: codec {name} {what} frames (\d+) rate (\d+) hz ([\d. ]+) tone (\d+) times-off 0$")
    if len(m) != 1:
        return f'{name}: not one "{what} frames N rate N hz N... tone N times-off 0" line'
    got = int(m[0][1]), int(m[0][2])
    if got != (frames, rate):
        return f"{name} {what}: {got[0]} frames at {got[1]} Hz, wanted {frames} at {rate}"
    hz = [float(n) for n in m[0][3].split()]
    if len(hz) != len(tones) or any(abs(a - b) > 1 for a, b in zip(hz, tones)):
        return f"{name} {what}: the channels' tones are {hz} Hz, wanted {tones}"
    if tones[0] == 440 and int(m[0][4]) < 98:
        return f"{name} {what}: only {m[0][4]}% is one 440 Hz tone"
    return None


def extracted(mp4_tracks: int):
    """A file's packets decode to its tone, from the start and after a seek."""
    def grade(ctx) -> str | None:
        for name, (mime, rate, csd, duration, whole, half, seeks) in FILES.items():
            tracks = mp4_tracks if name == "mp4" else 1
            if not ctx.matches(rf"^media: codec {name} tracks {tracks} type {mime} rate {rate} csd {csd} duration {duration or '1[0-9]{6}'}$"):
                return f'{name}: no "tracks {tracks} type {mime} rate {rate} csd {csd} duration {duration or "about 1000000"}" line'
            if not ctx.matches(rf"^media: codec {name} seeks {seeks} -1$"):
                return f'{name}: no "seeks {seeks} -1" line'
            if not ctx.matches(rf"^media: codec {name} seeks off 0$"):
                return f'{name}: no "seeks off 0" line'
            if failed := tone(ctx, name, "whole", whole, rate, [440, 440]) or tone(ctx, name, "half", half, rate, [440, 440]):
                return failed
        for name, frames in RAW_FILES.items():
            if not ctx.matches(rf"^media: codec {name} frames {frames} different 0 left [01] on-time true$"):  # 1: the chunk's padding
                return f"{name}: not the file's {frames} frames"
        for name, (samples, mime) in ODD_STARTS.items():
            if not ctx.matches(rf"^media: codec {name} samples {samples} type {mime}$"):
                return f'{name}: no "samples {samples} type {mime}" line'
        # the title is the ID3 tag's or the FLAC file's own
        if not ctx.matches(r"^media: codec id3-flac metadata audio/flac\|(Another tone|Dine täg)\|.*\|cover 96 PNG$"):
            return 'id3-flac: no "metadata audio/flac|title|...|cover 96 PNG" line'
        return None
    return grade


TAGS = "Dine täg|An Artist|An Album|Another Artist|Test Genre"
# type, title, artist, album, its artist, genre, year, track; has audio, video, width, height, rotation; then duration's and the bit
# rate's ranges, since the hosts count a short MP3's or AAC's padding differently; the cover
METADATA = {
    "m4a": ("audio/mp4|Dine tone|null|null|null|null|null|null|yes|null|null|null|null", (1045, 1045), (75000, 90000), "no cover"),
    "tags-mp3": (f"audio/mpeg|{TAGS}|2019|3/12|yes|null|null|null|null", (200, 270), (63000, 84000), "cover 96 PNG"),
    "tags-m4a": (f"audio/mp4|{TAGS}|2019-05-01|3/0|yes|null|null|null|null", (200, 260), (40000, 70000), "cover 96 PNG"),
    "tags-flac": (f"audio/flac|{TAGS}|2019-05-01|3/12|yes|null|null|null|null", (200, 200), (100000, 470000), "cover 96 PNG"),
    "tags-ogg": (f"audio/ogg|{TAGS}|2019-05-01|3/12|yes|null|null|null|null", (200, 200), (80000, 80000), "cover 96 PNG"),
    "mp4": ("video/mp4|null|null|null|null|null|null|null|yes|yes|160|120|0", (1045, 1045), (100000, 1000000), "no cover"),
    "turned": ("video/mp4|A turned clip|null|null|null|null|null|null|null|yes|160|120|90", (300, 300), (99546, 99546), "no cover"),
}


def described(ctx) -> str | None:
    """MediaMetadataRetriever's answers for each file."""
    for name, (texts, duration, bit_rate, cover) in METADATA.items():
        m = ctx.matches(rf"^media: codec {name} metadata {re.escape(texts)}\|(\d+)\|(\d+)\|{cover}$")
        if len(m) != 1:
            return f'{name}: not one "metadata {texts}|duration|bit rate|{cover}" line'
        for what, got, (low, high) in zip(("duration", "bit rate"), m[0].groups(), (duration, bit_rate)):
            if not low <= int(got) <= high:
                return f"{name}: {what} {got}, wanted {low} to {high}"
    return None


def codecs(ctx) -> str | None:
    """Every type decodes to its frames with each channel's tone, at first, after a flush at the end and after one in the middle;
    a broken packet costs its own frames only."""
    for name, (frames, broken, rate, tones) in CODECS.items():
        for what in ("whole", "flushed", "cut"):
            if failed := tone(ctx, name, what, frames, rate, tones):
                return failed
        if len(ctx.matches(rf"^media: codec {name} with a broken packet frames {frames - broken}$")) != 3:
            return f'{name}: not three "with a broken packet frames {frames - broken}" lines'
    # a packet of the first part is broken
    return None if ctx.matches(rf"^media: codec aac-change frames by channels 2:{24 * 2048} 1:{45 * 1024} 2:{45 * 1024}$") else "aac-change: a part lost"


SCENARIOS = [
    Scenario("main", Start(START.apk, START.activity, env={"ATL_DIALOG_ANSWERS": "Allow"}), targets=("headless",), serial=True, steps=[
        ends(0),
        logged("^media done$"),
        logged(*MICROPHONE_ASKED, *microphone("granted"), "^media: none in open$"),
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
    Scenario("main-gtk", Start(START.apk, START.activity, env={"ATL_TEST_MEDIA_SINK": "realtime", "ATL_DIALOG_ANSWERS": "Allow"}),
             targets=("gtk",), serial=True, steps=[
        ends(0),
        logged("^media done$"),
        logged("^media: microphone check denied$", *microphone("denied")),
        logged(*SOUNDS, "^media: sound rendered false$"),
        logged(f"^media: out min-buffer {BUFFER * 4}$", "^media: out head-after-write true$", "^media: out rendered false$",
               "^media: out timestamp true near-now true behind-head true$",
               "^media: out stopped play-state 1 head 0$", "^media: out replayed head 0$", "^media: out big-pass 0$",
               r"^media: out marker head-reached true after \d+ ms on-main true$",
               "^media: volume max 15 7 7 7 7 5$", f"^media: volume rate {RATE} frames 256 other null$"),
        check(second_write(950, 1300)),
        check(music_volume),
    ]),
    Scenario("focus", Start(START.apk, "dev/dine/media/FocusActivity"), targets=("headless",), serial=True, steps=[
        ends(0),
        # the app's end drops a's entry; gtk's ends with the process
        logged(*FOCUS, FOCUS_DROPPED, "^media: none session set$"),
    ], one_process=False),
    # with several apps the process may exit before its last app's end has got there (:=MA3::T12=:)
    Scenario("focus-beside", (Start(START.apk, "dev/dine/media/FocusActivity"), Start(source("watch"), "dev/dine/watch/MainActivity")),
             targets=("headless-one",), serial=True, steps=[
        wait(FOCUS_DROPPED, "^watch ready$"), on(1, ends(0)), logged(*FOCUS, "^media: none session set$"), on(2, tap("finish")), on(2, ends(0)), ends(0),
    ]),
    Scenario("focus-gtk", Start(START.apk, "dev/dine/media/FocusActivity"), targets=("gtk",), serial=True, steps=[
        ends(0),
        logged(*FOCUS),
    ]),
    # the none backend
    Scenario("player", Start(START.apk, PLAYER), targets=("headless",), serial=True, steps=[
        ends(0),
        logged("^media: player prepare IOException$", "^media: player async preparing$", "^media: player async error 1 -1010$",
               "^media: player done$", "^media: none player open$"),
        absent("^media: player (started|completed|async duration)"),
    ]),
    Scenario("player-gtk", Start(START.apk, PLAYER, env={"ATL_TEST_MEDIA_SINK": "realtime"}), targets=("gtk",), serial=True, steps=[
        ends(0),
        # 11514 and 12897 bytes, 4 a frame
        logged("^media: player prepare duration 59$", "^media: player seeked to 29$",
               r"^media: player started at (29|[3-5]\d) playing (true|false)$", "^media: player looped 2 playing true$", "^media: player async duration 67$", "^media: player done$"),
        absent("^media: player a loop completed$", "^media: player async error"),
        check(played("completed", "prepare", 1, 1000)),
        check(played("completed-from-middle", "prepare", 0.5, 1000)),
        check(played("async-completed", "async", 1, 1000)),
    ]),
    # the none backend
    Scenario("codec", Start(START.apk, CODEC), targets=("headless",), steps=[
        ends(0),
        logged(*(f"^media: codec {name} IOException$" for name in (*CODECS, *FILES, *RAW_FILES, *ODD_STARTS)), *(f"^media: codec {name} metadata RuntimeException$" for name in (*METADATA, "id3-flac")),
               "^media: codec done$", "^media: none codec types$", "^media: none extractor open$", "^media: none metadata open$"),
    ]),
    Scenario("codec-gtk", Start(START.apk, CODEC), targets=("gtk",), steps=[ends(0), check(codecs), check(extracted(mp4_tracks=2)), check(described)]),
    Scenario("codec-ios", Start(START.apk, CODEC, env={"ATL_TEST_EXTRACTOR_INTERRUPTS": "0"}), targets=("ios",), steps=[
        wait("media: codec done", "nav: container dismissed exit"),
        ends(0),
        check(codecs),
        check(extracted(mp4_tracks=1)),  # the phone lists sound only
        check(described),
        logged("^media: codec ogg IOException$", "^media: codec silent tracks 0$"),
    ]),
    # a trip to the background ends iOS's readers: the extractor goes on where it was. The variable stays in Dine's
    # process for the rows behind
    Scenario("extractor-interrupted-ios", Start(START.apk, CODEC, env={"ATL_TEST_EXTRACTOR_INTERRUPTS": "7"}), targets=("ios",), steps=[
        wait("media: codec done", "nav: container dismissed exit"),
        ends(0),
        logged("^media: ios extractor interrupted$"),
        check(extracted(mp4_tracks=1)),
    ]),
    # no reader opens again: only the release and the app's end stop the reads
    Scenario("extractor-waits-ios", Start(START.apk, "dev/dine/media/WaitingActivity", env={"ATL_TEST_EXTRACTOR_INTERRUPTS": "1"}), targets=("ios",), steps=[
        wait("media: waiting done", "nav: container dismissed exit"),
        ends(0),
        logged("^media: waiting released read -1$", r"^media: waiting release took \d{1,3} ms$"),
        absent("Dine is away for too long"),  # a read that gave up by itself, after a minute
    ]),
    # a read that gave up for the host's sake is no end: the next ones go on from its place
    Scenario("extractor-gives-up-ios", Start(START.apk, "dev/dine/media/GivingUpActivity", env={"ATL_TEST_EXTRACTOR_INTERRUPTS": "1", "ATL_TEST_EXTRACTOR_TRIES": "3"}),
             targets=("ios",), steps=[
        wait("media: giving-up done", "nav: container dismissed exit"),
        ends(0),
        logged("^media: giving-up read -1 -1 false then 45 from 0 end -1$"),
    ]),
    # the test sink ends each text at once, so the stop finds the minute behind it, started or not
    Scenario("speech", SPEECH, targets=("headless",), serial=True, steps=[ends(0), check(speech("done cut", started=True))]),
    Scenario("speech-gtk", SPEECH, targets=("gtk",), serial=True, steps=[ends(0), check(speech("done cut", started=True))]),
    # the none backend; the harness's gtk has no speech-dispatcher
    Scenario("speech-none", Start(START.apk, "dev/dine/media/SpeechActivity"), targets=("headless", "gtk"), serial=True, steps=[
        ends(0),
        logged("^media: speech init -1$"),
    ]),
    # the phone's own voices, at volume 0
    Scenario("speech-ios", Start(START.apk, "dev/dine/media/SpeechActivity"), targets=("ios",), steps=[
        wait("media: speech over", "nav: container dismissed exit"),
        ends(0),
        check(speech("stopped cut true")),
    ]),
    Scenario("player-ios", Start(START.apk, "dev/dine/media/SourcesActivity"), targets=("ios",), steps=[
        wait("media: sources done", "nav: container dismissed exit"),
        ends(0),
        check(sources),
        logged("^media: source webm error 1 -1010$", "^media: source live speed 1.0$", "^media: source live prepared duration -1 then completed playing false$",
               "^media: source many released$"),
    ]),
    # Dine behind another app for 12 s, longer than a wait for data may take here: players keep their place and play on, and the
    # http one's wait starts anew
    Scenario("away-ios", Start(START.apk, "dev/dine/media/AwayActivity", env={"ATL_TEST_PLAYER_STALL_MS": "8000"}), targets=("ios",), steps=[
        wait("media: away playing"),
        away(12),
        wait("media: away done", "nav: container dismissed exit"),
        ends(0),
        check(stood),
        logged("^media: away m4a played on true$", "^media: away ogg played on true$", "^media: away http prepared$"),
    ]),
    # iOS stopping an AVPlayer by itself, 300 ms after each start
    Scenario("player-paused-ios", Start(START.apk, PLAYER, env={"ATL_TEST_PLAYER_PAUSES_MS": "300"}), targets=("ios",), steps=[
        wait("media: player done", "nav: container dismissed exit"),
        ends(0),
        check(paused),
    ]),
    Scenario("player-loop-ios", Start(START.apk, PLAYER), targets=("ios",), steps=[
        wait("media: player done", "nav: container dismissed exit"),
        ends(0),
        logged(r"^media: player seeked to \d+$", "^media: player looped 2 playing true$"),
        absent("^media: player a loop completed$", "^media: player async error"),
        check(played("completed", "prepare", 1, 1000)),
        check(played("completed-from-middle", "prepare", 0.5, 1000)),
        check(played("async-completed", "async", 1, 1000)),
    ]),
    # no focus request: a GAIN would pause the phone's music
    # Deny: iOS's own microphone prompt never shows
    Scenario("main-ios", START, targets=("ios",), steps=[
        wait("dialog: presented"),
        activate("Deny"),
        wait("media done", "nav: container dismissed exit"),
        ends(0),
        logged("^media: microphone check denied$", *microphone("denied")),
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
