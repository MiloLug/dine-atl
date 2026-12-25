/* SPDX-License-Identifier: MIT */
/* The none media backend: every answer (a silent output that plays at its rate on the monotonic
 * clock, heard as played, holds while paused and after a stop's play-out, drops on a flush; no
 * microphone; no player: an ERROR inside the open; sounds loaded with their upcall inside the load, voices ended at once; no speech;
 * AOSP's default music volume), and each call's line printed once per process. */

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/media.h"

static int failures;
static uint64_t loaded_token;
static int loaded_upcalls;
static bool loaded_ok;

void atl_upcall_media_sound_loaded(uint64_t token, bool ok)
{
	loaded_token = token;
	loaded_ok = ok;
	loaded_upcalls++;
}

static int player_errors;

void atl_upcall_media_player(uint64_t token, enum media_player_event event, int a, int b)
{
	if (token == 50 && event == MEDIA_PLAYER_ERROR && a == MEDIA_PLAYER_ERROR_UNKNOWN && b == MEDIA_PLAYER_ERROR_UNSUPPORTED)
		player_errors++;
}

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

static int64_t now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static void sleep_ms(int ms)
{
	struct timespec ts = {ms / 1000, (ms % 1000) * 1000000L};
	nanosleep(&ts, NULL);
}

static short silence[48000 * 2];

static void output(void)
{
	// a second of room at 48 kHz
	struct media_out *out = media_out_open(48000, 2, MEDIA_ENCODING_PCM_16, 48000);
	check(out != NULL, "an output stream opens");
	check(media_out_write(out, silence, 60000) == 48000, "a write takes what fits");
	check(media_out_played(out) == 0, "nothing plays before a start");
	int64_t started = now_ms();
	media_out_start(out);
	sleep_ms(100);
	uint64_t played = media_out_played(out);
	int64_t elapsed = now_ms() - started;
	check(played >= 4700 && played <= (uint64_t)elapsed * 48 + 48, "a started stream plays 48 frames a ms");
	uint64_t frame;
	int64_t time_ns;
	struct timespec before_ts, after_ts;
	clock_gettime(CLOCK_MONOTONIC, &before_ts);
	bool heard = media_out_timestamp(out, &frame, &time_ns);
	clock_gettime(CLOCK_MONOTONIC, &after_ts);
	check(heard && frame >= played && frame <= media_out_played(out)
	          && time_ns >= before_ts.tv_sec * 1000000000LL + before_ts.tv_nsec
	          && time_ns <= after_ts.tv_sec * 1000000000LL + after_ts.tv_nsec,
	      "its timestamp: the frames played, at the call's monotonic time");
	media_out_write(out, silence, 48000);
	int64_t before = now_ms();
	media_out_wait(out, 5000);
	int64_t waited = now_ms() - before;
	check(waited >= 200 && waited < 2500, "a wait on a full playing stream lasts a quarter of its buffer");
	media_out_pause(out);
	media_out_write(out, silence, 48000);
	played = media_out_played(out);
	sleep_ms(30);
	check(media_out_played(out) == played, "a paused stream holds");
	before = now_ms();
	media_out_wait(out, 20);
	check(now_ms() - before >= 15, "a wait on a full paused stream lasts its max_ms");
	media_out_flush(out);
	check(media_out_write(out, silence, 48000) == 48000, "a flush drops what wasn't played");
	media_out_flush(out);
	check(media_out_write(out, silence, 480) == 480, "480 frames, 10 ms, in");
	media_out_start(out);
	media_out_stop(out);
	check(media_out_write(out, silence, 4800) == 4800, "a stopped stream takes frames");
	sleep_ms(60);
	uint64_t at_stop = media_out_played(out);
	check(at_stop == played + 480, "a stop plays out what came before it, then holds");
	sleep_ms(20);
	check(media_out_played(out) == at_stop, "frames after the stop wait");
	sleep_ms(20);
	media_out_start(out);
	check(media_out_played(out) < at_stop + 2400, "a start after the stop's play-out doesn't count the time it held");
	sleep_ms(150);
	check(media_out_played(out) == at_stop + 4800, "until the next start");
	media_out_gain(out, 0.5f, 0.5f);
	media_out_close(out);

	out = media_out_open(1000, 1, MEDIA_ENCODING_PCM_16, 2000);
	media_out_write(out, silence, 2000);
	started = now_ms();
	media_out_start(out);
	sleep_ms(1100);
	played = media_out_played(out);
	elapsed = now_ms() - started;
	check(played >= 1100 && played <= (uint64_t)elapsed + 1, "a credit past a whole second");
	media_out_close(out);
	check(media_out_rate() == 48000 && media_out_frames_per_buffer() == 256, "48 kHz, 256 frames per buffer");
}

// each call twice
static void call_all(void)
{
	for (int i = 0; i < 2; i++) {
		if (i == 0)
			output();
		struct media_out *out = media_out_open(8000, 1, MEDIA_ENCODING_PCM_FLOAT, 80);
		media_out_write(out, silence, 1);
		media_out_played(out);
		uint64_t frame;
		int64_t time_ns;
		media_out_timestamp(out, &frame, &time_ns);
		media_out_start(out);
		media_out_wait(out, 1);
		media_out_pause(out);
		media_out_stop(out);
		media_out_flush(out);
		media_out_gain(out, 1, 1);
		media_out_close(out);
		media_out_rate();
		media_out_frames_per_buffer();

		check(!media_in_open(8000, 1, MEDIA_ENCODING_PCM_16, 800), "no microphone: no input stream");
		media_in_read(NULL, silence, 1);
		media_in_wait(NULL, 1);
		media_in_start(NULL);
		media_in_stop(NULL);
		media_in_close(NULL);

		int upcalls = loaded_upcalls;
		struct media_sound *sound = media_sound_load("/nowhere.ogg", 40 + i);
		check(sound && loaded_upcalls == upcalls + 1 && loaded_token == (uint64_t)(40 + i) && loaded_ok,
		      "a sound loads, its upcall inside the load");
		struct media_voice *voice = media_voice_play(sound, 1, 1, -1, 1);
		check(voice && !media_voice_active(voice), "a voice plays and has ended");
		media_voice_pause(voice);
		media_voice_resume(voice);
		media_voice_gain(voice, 0, 0);
		media_voice_rate(voice, 2);
		media_voice_loops(voice, 0);
		media_voice_stop(voice);
		media_sound_unload(sound);

		struct media_player *player = media_player_open(50, &(struct media_player_source){.path = "/nowhere.mp3"});
		check(player && player_errors == i + 1, "a player fails inside the open");
		media_player_start(player);
		media_player_pause(player);
		media_player_seek(player, 0, MEDIA_PLAYER_SEEK_CLOSEST);
		media_player_loop(player, true);
		media_player_gain(player, 1, 1);
		check(!media_player_speed(player, 1), "no speed");
		check(media_player_position(player) == 0, "at 0");
		media_player_close(player);

		struct media_speech_voice *voices = NULL;
		int n_voices = 0;
		check(!media_speech_open(NULL, &voices, &n_voices), "no speech");
		check(!media_speech_say(NULL, 1, "text", NULL), "nothing said");
		media_speech_stop(NULL);
		check(!media_speech_alive(NULL), "nothing alive");
		media_speech_close(NULL);

		const struct media_codec_type *types;
		check(media_codec_types(&types) == 0, "no codec");
		check(!media_codec_open("audio/mpeg", 44100, 2, NULL, 0), "no codec opens");
		check(media_codec_send(NULL, "", 0, 0) == MEDIA_CODEC_FAILED, "no packet taken");
		check(media_codec_receive(NULL, NULL, 0, NULL) == MEDIA_CODEC_FAILED, "no frame given");
		media_codec_drain(NULL);
		media_codec_flush(NULL);
		media_codec_close(NULL);

		const struct media_track_format *formats;
		struct media_sample sample;
		check(!media_extractor_open("/dev/null"), "no file opens");
		check(media_extractor_tracks(NULL, &formats) == 0 && !formats, "no track");
		check(!media_track_open(NULL, 0), "no track opens");
		media_track_seek(NULL, 0, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC);
		check(media_track_read(NULL, &sample) == MEDIA_TRACK_END, "no sample");
		media_track_close(NULL);
		media_extractor_cancel(NULL);
		media_extractor_close(NULL);
		check(!media_metadata_open("/dev/null"), "no file tells of itself");
		media_metadata_close(NULL);

		media_session_set(MEDIA_SESSION_TAKE, true);
		check(media_session_try(MEDIA_SESSION_TAKE, false) == MEDIA_SESSION_KEPT, "no host gives way");
		check(media_volume_get() == 5.0f / 15, "AOSP's default music volume, 5 of 15");
		media_volume_set(1);
		check(media_volume_get() == 5.0f / 15, "a volume set changes nothing");
	}
}

static const char *const LINES[] = {
	"media: none out open",
	"media: none out write",
	"media: none out played",
	"media: none out start",
	"media: none out timestamp",
	"media: none out wait",
	"media: none out pause",
	"media: none out flush",
	"media: none out stop",
	"media: none out gain",
	"media: none out close",
	"media: none out rate",
	"media: none out frames_per_buffer",
	"media: none in open",
	"media: none in read",
	"media: none in wait",
	"media: none in start",
	"media: none in stop",
	"media: none in close",
	"media: none sound load",
	"media: none voice play",
	"media: none voice active",
	"media: none voice pause",
	"media: none voice resume",
	"media: none voice gain",
	"media: none voice rate",
	"media: none voice loops",
	"media: none voice stop",
	"media: none sound unload",
	"media: none player open",
	"media: none player start",
	"media: none player pause",
	"media: none player seek",
	"media: none player loop",
	"media: none player gain",
	"media: none player speed",
	"media: none player position",
	"media: none player close",
	"media: none speech open",
	"media: none speech say",
	"media: none speech stop",
	"media: none speech alive",
	"media: none speech close",
	"media: none codec types",
	"media: none codec open",
	"media: none codec send",
	"media: none codec receive",
	"media: none codec drain",
	"media: none codec flush",
	"media: none codec close",
	"media: none extractor open",
	"media: none extractor tracks",
	"media: none track open",
	"media: none track seek",
	"media: none track read",
	"media: none track close",
	"media: none extractor cancel",
	"media: none extractor close",
	"media: none metadata open",
	"media: none metadata close",
	"media: none session set",
	"media: none session try",
	"media: none volume get",
	"media: none volume set",
};

int main(void)
{
	alarm(30);
	FILE *out = tmpfile();
	int saved = dup(STDOUT_FILENO);
	fflush(stdout);
	dup2(fileno(out), STDOUT_FILENO);
	call_all();
	fflush(stdout);
	dup2(saved, STDOUT_FILENO);

	rewind(out);
	char line[256];
	size_t n = 0, wanted = sizeof(LINES) / sizeof(*LINES);
	while (fgets(line, sizeof(line), out)) {
		line[strcspn(line, "\n")] = '\0';
		if (n < wanted && strcmp(line, LINES[n])) {
			fprintf(stderr, "FAIL: line %zu: \"%s\", wanted \"%s\"\n", n + 1, line, LINES[n]);
			failures++;
		}
		n++;
	}
	if (n != wanted) {
		fprintf(stderr, "FAIL: %zu lines for two rounds of calls, wanted %zu: one per call\n", n, wanted);
		failures++;
	}
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
