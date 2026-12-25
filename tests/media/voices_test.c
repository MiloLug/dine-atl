/* SPDX-License-Identifier: MIT */
/* The mixer gtk's and the phone's voices share, on sounds of known samples: what a mix writes for
 * each voice's gains, rate, loops, pause and stop, up to a sound's last frame; several voices summed;
 * mono and surround sounds mixed to stereo; the slots running out; a sound unloaded under a voice. */

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/media_voices.h"
#include "src/shared/upcall.h"

static int failures;
static int loads, loaded_ok, started;
static struct media_pcm next; // what the next decode gives
static bool next_ok;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

void atl_upcall_media_sound_loaded(uint64_t token, bool ok)
{
	loads++;
	loaded_ok = ok;
}

void media_voices_queue(void (*load)(void *data), void *data)
{
	load(data);
}

bool media_voices_decode(int fd, struct media_pcm *pcm)
{
	*pcm = next;
	return next_ok;
}

void media_voices_started(void)
{
	started++;
}

// frame i's channel c is (i + 1) / 100, negative in odd channels
static struct media_sound *sound(int frames, int channels, int rate)
{
	next = (struct media_pcm){malloc(frames * channels * sizeof(float)), frames, channels, rate};
	next_ok = true;
	for (int i = 0; i < frames; i++) {
		for (int c = 0; c < channels; c++)
			next.samples[i * channels + c] = (c % 2 ? -1 : 1) * (i + 1) / 100.0f;
	}
	struct media_sound *made = media_sound_load("/dev/null", 1);
	check(loaded_ok, "a sound loads");
	return made;
}

#define FRAMES 16
static float left[FRAMES], right[FRAMES];

static bool mix(int frames)
{
	for (int i = 0; i < FRAMES; i++)
		left[i] = right[i] = 9;
	return media_voices_mix(left, right, 1, frames);
}

// left holds the hundredths given, times gain
static bool lefts(const float *want, int n, float gain)
{
	for (int i = 0; i < n; i++) {
		if (fabsf(left[i] - want[i] * gain / 100) > 1e-5f) {
			fprintf(stderr, "frame %d is %g, not %g\n", i, left[i], want[i] * gain / 100);
			return false;
		}
	}
	return true;
}
#define LEFTS(gain, ...) lefts((float[]){__VA_ARGS__}, sizeof((float[]){__VA_ARGS__}) / sizeof(float), gain)

static void whole(void)
{
	struct media_sound *s = sound(4, 2, MEDIA_VOICES_RATE);
	check(!mix(4) && LEFTS(1, 0, 0, 0, 0), "no voice mixes silence");
	started = 0;
	struct media_voice *v = media_voice_play(s, 1, 1, 0, 1);
	check(started == 1 && media_voices_playing(), "a play starts the output");
	check(mix(3) && LEFTS(1, 1, 2, 3), "a voice plays its frames");
	check(media_voice_active(v), "it is active before its last frame");
	check(mix(3) && LEFTS(1, 4, 0, 0), "its last frame plays, then silence");
	check(!media_voice_active(v) && !media_voices_playing(), "then it has ended");
	media_voice_stop(v);

	v = media_voice_play(s, 0.5f, 0.25f, 0, 1);
	mix(2);
	check(LEFTS(0.5f, 1, 2) && fabsf(right[1] + 0.005f) < 1e-5f, "left and right have their own gain");
	media_voice_gain(v, 1, 0);
	mix(2);
	check(LEFTS(1, 3, 4) && right[0] == 0 && right[1] == 0, "a new gain holds from the next mix");
	media_voice_stop(v);

	v = media_voice_play(s, 1, 1, 0, 1);
	float pairs[8];
	media_voices_mix(pairs, pairs + 1, 2, 4);
	check(fabsf(pairs[6] - 0.04f) < 1e-5f && fabsf(pairs[7] + 0.04f) < 1e-5f, "a stride of 2 interleaves");
	media_voice_stop(v);
	media_sound_unload(s);
}

static void rates(void)
{
	struct media_sound *s = sound(4, 2, MEDIA_VOICES_RATE);
	struct media_voice *v = media_voice_play(s, 1, 1, 0, 2);
	mix(4);
	check(LEFTS(1, 1, 3, 0, 0), "rate 2 takes every second frame");
	media_voice_stop(v);
	v = media_voice_play(s, 1, 1, 0, 0.5f);
	mix(9);
	check(LEFTS(1, 1, 1.5f, 2, 2.5f, 3, 3.5f, 4, 4, 0), "rate 0.5 goes halfway between frames");
	media_voice_stop(v);
	v = media_voice_play(s, 1, 1, 0, 1);
	mix(1);
	media_voice_rate(v, 2);
	mix(3);
	check(LEFTS(1, 2, 4, 0), "a new rate holds from the next mix");
	media_voice_stop(v);
	media_sound_unload(s);

	s = sound(4, 2, MEDIA_VOICES_RATE / 2);
	v = media_voice_play(s, 1, 1, 0, 1);
	mix(9);
	check(LEFTS(1, 1, 1.5f, 2, 2.5f, 3, 3.5f, 4, 4, 0), "a file at half the mix's rate keeps its speed");
	media_voice_stop(v);
	media_sound_unload(s);
}

static void loops(void)
{
	struct media_sound *s = sound(3, 2, MEDIA_VOICES_RATE);
	struct media_voice *v = media_voice_play(s, 1, 1, 2, 1);
	mix(11);
	check(LEFTS(1, 1, 2, 3, 1, 2, 3, 1, 2, 3, 0, 0), "2 loops play it 3 times with no gap");
	check(!media_voice_active(v), "then it has ended");
	media_voice_stop(v);
	v = media_voice_play(s, 1, 1, -1, 1);
	for (int i = 0; i < 100; i++)
		mix(FRAMES);
	check(media_voice_active(v) && LEFTS(1, 1, 2, 3, 1), "-1 plays until stopped");
	media_voice_loops(v, 0);
	mix(FRAMES);
	check(!media_voice_active(v), "0 loops ends it after the current one");
	media_voice_stop(v);
	media_sound_unload(s);
}

static void several(void)
{
	struct media_sound *s = sound(4, 2, MEDIA_VOICES_RATE);
	struct media_voice *a = media_voice_play(s, 1, 1, 0, 1);
	mix(1);
	struct media_voice *b = media_voice_play(s, 1, 1, 0, 1);
	mix(2);
	check(LEFTS(1, 3, 5), "voices add up");
	media_voice_pause(a);
	mix(1);
	check(LEFTS(1, 3), "a paused voice is silent");
	media_voice_stop(b);
	check(!media_voices_playing() && media_voice_active(a), "paused is active, not playing");
	started = 0;
	media_voice_resume(a);
	check(started == 1, "a resume starts the output");
	media_sound_unload(s);
	mix(2);
	check(LEFTS(1, 4, 0), "it goes on where it paused, its sound unloaded meanwhile");
	media_voice_stop(a);

	s = sound(4, 2, MEDIA_VOICES_RATE);
	struct media_voice *all[129];
	for (int i = 0; i < 129; i++)
		all[i] = media_voice_play(s, 1, 1, 0, 1);
	check(all[127] && !all[128], "128 voices play, the next is refused");
	for (int i = 0; i < 128; i++)
		media_voice_stop(all[i]);
	media_sound_unload(s);
}

static void shapes(void)
{
	struct media_sound *s = sound(2, 1, MEDIA_VOICES_RATE);
	struct media_voice *v = media_voice_play(s, 1, 1, 0, 1);
	mix(2);
	check(LEFTS(1, 1, 2) && fabsf(right[1] - 0.02f) < 1e-5f, "mono goes to both sides");
	media_voice_stop(v);
	media_sound_unload(s);
	s = sound(1, 3, MEDIA_VOICES_RATE);
	v = media_voice_play(s, 1, 1, 0, 1);
	mix(1);
	check(LEFTS(1, 1) && fabsf(right[0]) < 1e-5f, "a third channel goes to both sides, halved with them");
	media_voice_stop(v);
	media_sound_unload(s);

	check(media_voices_fit(48000, 8) && !media_voices_fit(48001, 2) && !media_voices_fit(48000, 9) && !media_voices_fit(0, 1),
	      "48000 Hz and 8 channels are the most");
	check(media_voices_cap(1) == 524288 && media_voices_cap(2) == 262144, "1 MB of 16-bit frames is the most");
	next_ok = false;
	loads = 0;
	media_sound_unload(media_sound_load("/dev/null", 1));
	check(loads == 1 && !loaded_ok, "a failed decode fails the load");
	next_ok = true;
	media_sound_unload(media_sound_load("/nonexistent", 1));
	check(loads == 2 && !loaded_ok, "a missing file fails the load");
}

int main(void)
{
	whole();
	rates();
	loops();
	several();
	shapes();
	return failures != 0;
}
