/* SPDX-License-Identifier: MIT */
/* gtk's audio decoders on the packets of a 1 s, 440 Hz tone (tests/interpreter/apks/media/make_packets.py):
 * every frame of each type, times, frames in parts, a full decoder, broken packets, flush and drain. */

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/slots/media.h"

#define MAX_PACKETS 64
#define MAX_FRAMES (2 * 48000)
#define PACKET_US 1000000 // apart in time, so a frame's time names its packet

static int failures;
static const char *subject = "";

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s: %s\n", subject, what);
	}
}

static struct {
	int rate, channels, csd_size, n;
	uint8_t bytes[64 * 1024];
	const uint8_t *csd;
	struct {
		const uint8_t *data;
		int size;
	} packets[MAX_PACKETS];
} stream;

static int read_int(const uint8_t **at)
{
	const uint8_t *b = *at;
	*at += 4;
	return b[0] << 24 | b[1] << 16 | b[2] << 8 | b[3];
}

static void load(const char *type)
{
	char path[512];
	subject = type;
	snprintf(path, sizeof(path), RAW "/packets_%s.bin", type);
	FILE *file = fopen(path, "rb");
	if (!file) {
		perror(path);
		exit(1);
	}
	size_t size = fread(stream.bytes, 1, sizeof(stream.bytes), file);
	fclose(file);
	const uint8_t *at = stream.bytes, *end = at + size;
	stream.rate = read_int(&at);
	stream.channels = read_int(&at);
	stream.csd_size = read_int(&at);
	stream.csd = at;
	at += stream.csd_size;
	for (stream.n = 0; at < end; stream.n++) {
		stream.packets[stream.n].size = read_int(&at);
		stream.packets[stream.n].data = at;
		at += stream.packets[stream.n].size;
	}
}

static struct {
	int16_t pcm[MAX_FRAMES * 2];
	int frames, rate, channels, calls, failed;
} heard;

static struct media_codec *open_stream(const char *mime)
{
	memset(&heard, 0, sizeof(heard));
	return media_codec_open(mime, stream.rate, stream.channels, stream.csd, stream.csd_size);
}

// what the decoder has now, asked for capacity bytes at a time; the result that ended it
static enum media_codec_result take(struct media_codec *codec, size_t capacity)
{
	static int16_t pcm[128 * 1024 / 2];
	for (;;) {
		struct media_codec_frames frames;
		enum media_codec_result result = media_codec_receive(codec, pcm, capacity, &frames);
		if (result == MEDIA_CODEC_FAILED) {
			heard.failed++;
			continue;
		}
		if (result != MEDIA_CODEC_OK)
			return result;
		check(frames.frames > 0 && frames.frames * frames.channels * sizeof(*pcm) <= capacity, "frames fit the buffer");
		check(frames.channels == 2 && heard.frames + frames.frames <= MAX_FRAMES, "stereo, and no more than was sent");
		memcpy(heard.pcm + 2 * heard.frames, pcm, frames.frames * 4);
		heard.frames += frames.frames;
		heard.rate = frames.rate;
		heard.channels = frames.channels;
		heard.calls++;
	}
}

static void send_packet(struct media_codec *codec, int i)
{
	enum media_codec_result result = media_codec_send(codec, stream.packets[i].data, stream.packets[i].size, (int64_t)i * PACKET_US);
	check(result == MEDIA_CODEC_OK, "a packet is taken after every frame was");
}

// how much of the middle 0.8 s is one 440 Hz sine without a jump: 1 for all
static double tone(void)
{
	int from = heard.rate / 10, n = heard.rate * 8 / 10;
	double re = 0, im = 0, all = 0;
	for (int i = 0; i < n; i++) {
		double x = heard.pcm[2 * (from + i)], turn = 2 * M_PI * 440 * i / heard.rate;
		re += x * cos(turn);
		im += x * sin(turn);
		all += x * x;
	}
	return all / n > 1000 * 1000 ? 2 * (re * re + im * im) / (n * all) : 0;
}

static void whole(const char *type, const char *mime, int rate, int packet_frames, int frames, size_t capacity)
{
	load(type);
	struct media_codec *codec = open_stream(mime);
	if (!codec) {
		check(false, "opens");
		return;
	}
	for (int i = 0; i < stream.n; i++) {
		int before = heard.frames;
		send_packet(codec, i);
		check(take(codec, capacity) == MEDIA_CODEC_WAIT, "wants the next packet");
		check(heard.frames - before == packet_frames || i == stream.n - 1, "a packet's frames come at once");
	}
	media_codec_drain(codec);
	check(take(codec, capacity) == MEDIA_CODEC_END && take(codec, capacity) == MEDIA_CODEC_END, "ends after a drain");
	check(heard.rate == rate, "the stream's rate");
	check(heard.frames == frames, "every frame");
	check(!heard.failed, "no packet fails");
	check(tone() > 0.98, "the tone");
	if (failures)
		fprintf(stderr, "%s: %d Hz, %d frames in %d parts, tone %f\n", type, heard.rate, heard.frames, heard.calls, tone());
	media_codec_close(codec);
}

static void times(void)
{
	load("flac");
	struct media_codec *codec = open_stream("audio/flac");
	int16_t pcm[1000 * 2];
	struct media_codec_frames frames;
	send_packet(codec, 0);
	take(codec, sizeof(pcm));
	send_packet(codec, 1);
	for (int part = 0; part < 3; part++) {
		check(media_codec_receive(codec, pcm, sizeof(pcm), &frames) == MEDIA_CODEC_OK, "a part");
		check(frames.frames == 1000, "a full part");
		check(llabs(frames.pts_us - (PACKET_US + part * 1000 * 1000000LL / 44100)) <= part, "a part's time is its packet's plus the parts before");
	}
	check(media_codec_receive(codec, pcm, sizeof(pcm) - 1, &frames) == MEDIA_CODEC_OK && frames.frames == 999, "whole frames only");
	media_codec_close(codec);
}

static void full(void)
{
	load("mp3");
	struct media_codec *codec = open_stream("audio/mpeg");
	int sent = 0, refused = 0;
	while (sent < stream.n) {
		enum media_codec_result result = media_codec_send(codec, stream.packets[sent].data, stream.packets[sent].size, 0);
		if (result == MEDIA_CODEC_OK) {
			sent++;
			continue;
		}
		check(result == MEDIA_CODEC_WAIT, "a full decoder says so");
		refused++;
		take(codec, 4096);
	}
	media_codec_drain(codec);
	take(codec, 4096);
	check(refused > 0 && heard.frames == stream.n * 1152 && tone() > 0.98, "a refused packet, sent again, loses nothing");
	media_codec_close(codec);
}

static void broken(void)
{
	load("aac");
	struct media_codec *codec = open_stream("audio/mp4a-latm");
	uint8_t junk[200];
	memset(junk, 0xff, sizeof(junk));
	send_packet(codec, 0);
	take(codec, 4096);
	int before = heard.frames;
	enum media_codec_result result = media_codec_send(codec, junk, sizeof(junk), 0);
	take(codec, 4096);
	check((result == MEDIA_CODEC_FAILED) + heard.failed == 1 && heard.frames == before, "a broken packet fails once and gives nothing");
	send_packet(codec, 1);
	take(codec, 4096);
	check(heard.frames == before + 1024, "the packet after it plays");
	check(media_codec_send(codec, junk, 0, 0) == MEDIA_CODEC_OK, "an empty packet is no end");
	send_packet(codec, 2);
	media_codec_close(codec);
}

static void flush(void)
{
	load("flac");
	struct media_codec *codec = open_stream("audio/flac");
	int16_t part[2];
	struct media_codec_frames frames;
	send_packet(codec, 0);
	check(media_codec_receive(codec, part, sizeof(part), &frames) == MEDIA_CODEC_OK, "one frame of a packet");
	media_codec_flush(codec);
	check(take(codec, 4096) == MEDIA_CODEC_WAIT && heard.frames == 0, "a flush drops the rest");
	media_codec_drain(codec);
	check(take(codec, 4096) == MEDIA_CODEC_END, "a drain with nothing sent ends");
	media_codec_flush(codec);
	send_packet(codec, 1);
	check(take(codec, 4096) == MEDIA_CODEC_WAIT && heard.frames == 20000, "plays on after a drain and a flush");
	media_codec_close(codec);
}

// no csd: each packet has its own header, 7 bytes for AAC-LC at 44100 Hz in stereo
static void adts(void)
{
	load("aac");
	stream.csd_size = 0;
	struct media_codec *codec = open_stream("audio/mp4a-latm");
	for (int i = 0; i < stream.n; i++) {
		uint8_t packet[4096];
		int size = stream.packets[i].size + 7;
		memcpy(packet, (uint8_t[]){0xff, 0xf1, 0x50, 0x80 | size >> 11, size >> 3 & 0xff, (size & 7) << 5 | 0x1f, 0xfc}, 7);
		memcpy(packet + 7, stream.packets[i].data, size - 7);
		check(media_codec_send(codec, packet, size, 0) == MEDIA_CODEC_OK, "a packet with an ADTS header is taken");
		take(codec, 4096);
	}
	check(heard.frames == stream.n * 1024 && heard.rate == 44100 && tone() > 0.98, "ADTS packets play");
	media_codec_close(codec);
}

int main(void)
{
	alarm(30);
	const struct media_codec_type *types;
	const char *const mimes[] = {"audio/mp4a-latm", "audio/mpeg", "audio/opus", "audio/flac"};
	int n = media_codec_types(&types), found = 0;
	for (int i = 0; i < n; i++)
		for (int k = 0; k < 4; k++)
			found += types[i].name[0] && !strcmp(types[i].mime, mimes[k]);
	check(found == 4, "each audio type listed once");
	check(!media_codec_open("audio/vorbis", 44100, 2, NULL, 0) && !media_codec_open("video/avc", 44100, 2, NULL, 0), "other types don't open");

	whole("aac", "audio/mp4a-latm", 44100, 1024, 45 * 1024, 64 * 1024);
	whole("he_aac", "audio/mp4a-latm", 44100, 2048, 25 * 2048, 64 * 1024);
	whole("mp3", "audio/mpeg", 44100, 1152, 40 * 1152, 64 * 1024);
	whole("opus", "audio/opus", 48000, 960, 51 * 960, 64 * 1024);
	whole("flac", "audio/flac", 44100, 20000, 44100, 128 * 1024);
	whole("flac", "audio/flac", 44100, 20000, 44100, 1000);
	times();
	full();
	broken();
	flush();
	adts();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
