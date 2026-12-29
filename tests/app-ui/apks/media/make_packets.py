#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Writes the audio packets of a media file as MediaExtractor would give them:

    make_packets.py <media file> <packets_*.bin>

big-endian ints: rate, channels, csd size, csd; then per packet its size and bytes. The csd is
Android's csd-0. ffprobe reads the file. The files in res/raw came from a 1 s, 440 Hz tone,
`-f lavfi -i "sine=frequency=440:sample_rate=44100:duration=1" -ac 2` in ffmpeg:

    packets_aac.bin       tone_m4a.m4a
    packets_aac_mono.bin  -ac 1 -c:a aac mono.m4a
    packets_mp3.bin       tone_mp3.mp3
    packets_opus.bin      -ar 48000 -c:a libopus tone.opus
    packets_flac.bin      -c:a flac -frame_size 20000 tone.flac (a block is 80000 bytes of PCM)
    packets_he_aac.bin    tone.wav, then fdkaac -p 5 -b 48k -o tone_he.m4a tone.wav
    packets_opus_six.bin  -c:a libopus -mapping_family 1 -b:a 96k six.opus, of 0.5 s with a tone per channel:
                          -f lavfi -i "aevalsrc=0.3*sin(2*PI*300*t)|0.3*sin(2*PI*400*t)|0.3*sin(2*PI*500*t)|
                          0.3*sin(2*PI*60*t)|0.3*sin(2*PI*700*t)|0.3*sin(2*PI*800*t):c=5.1:s=48000:d=0.5"

CodecActivity also reads whole files of that tone: tone_he.m4a (above), tone_mov.mov (tone_m4a.m4a with -c copy, then its
ftyp atom cut off and stco's offset lowered by the 20 bytes), tone_opus.mp4 (-ar 48000 -c:a libopus),
tone_flac.mp4 (-c:a flac), blip_wav24.wav (a mono one of 1.4 s: the phone reads it in 8 buffers, -c:a pcm_s24le -bitexact) and
clip_silent.mp4 (clip_mp4.mp4 with -an -c copy).

For MediaMetadataRetriever, 0.2 s of that tone in mono with the same tags, -metadata title="Dine täg"
artist="An Artist" album="An Album" album_artist="Another Artist" genre="Test Genre" date=2019-05-01 track=3/12
(3 in the m4a), and a red 8x8 PNG as cover (-i cover.png -map 0 -map 1 -c:v copy -disposition:v attached_pic;
the ogg's as -metadata METADATA_BLOCK_PICTURE=, FLAC's picture block in base64): tags_mp3.mp3 (-c:a libmp3lame -b:a 64k -id3v2_version 3), tags_m4a.m4a (-c:a aac
-b:a 64k), tags_flac.flac, tags_ogg.ogg (-c:a libvorbis). clip_turned.mp4: 3 pictures of testsrc=size=160x120:rate=10
through libx264, then -display_rotation 270 -i clip.mp4 -c copy -metadata title="A turned clip".
"""
import json
import struct
import subprocess
import sys
from pathlib import Path


def data_of(dump: str) -> bytes:
    """An ffprobe -show_data dump: an offset, up to 8 groups of 4 hex digits, two spaces, the text."""
    return b"".join(bytes.fromhex(line.split(": ", 1)[1][:39]) for line in dump.splitlines() if line)


def main() -> None:
    source, target = sys.argv[1:]
    probe = subprocess.run(["ffprobe", "-v", "error", "-select_streams", "a:0", "-show_packets", "-show_data",
                            "-show_streams", "-of", "json", source], check=True, capture_output=True, text=True)
    found = json.loads(probe.stdout)
    stream = found["streams"][0]
    csd = data_of(stream.get("extradata", ""))
    if stream["codec_name"] == "flac":
        csd = b"fLaC\x80" + len(csd).to_bytes(3, "big") + csd  # the marker, STREAMINFO as the last block
    out = [struct.pack(">iii", int(stream["sample_rate"]), stream["channels"], len(csd)), csd]
    for packet in found["packets"]:
        data = data_of(packet["data"])
        assert len(data) == int(packet["size"])
        out += [struct.pack(">i", len(data)), data]
    Path(target).write_bytes(b"".join(out))
    print(f"{target}: {len(found['packets'])} packets, csd {csd.hex()}")


if __name__ == "__main__":
    main()
