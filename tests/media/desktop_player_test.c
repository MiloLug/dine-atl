/* SPDX-License-Identifier: MIT */
/* gtk's player on a fake output stream, silent: each kind of file to its last frame, seeks, loops with
 * no gap, speed, pause, files that fail, a clip without sound, a machine with no output device; http and
 * HLS from a server on 127.0.0.1 that can hang, refuse ranges and break off. */

#define _GNU_SOURCE
#include <arpa/inet.h>
#include <pthread.h>
#include <signal.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#include "src/shared/media_clock.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

#define RATE 48000

static int failures;
static char dir[] = "/tmp/desktop-player-XXXXXX";

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

static void sleep_ms(int ms)
{
	nanosleep(&(struct timespec){ms / 1000, ms % 1000 * 1000000L}, NULL);
}

static int64_t now_ms(void)
{
	struct timespec now;
	clock_gettime(CLOCK_MONOTONIC, &now);
	return now.tv_sec * 1000LL + now.tv_nsec / 1000000;
}

/* The fake stream plays hurry times as fast as a device and keeps the left side of what it played. */

#define LOG_FRAMES (RATE * 20)
static struct media_clock *fake;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static float heard[LOG_FRAMES];
static uint64_t written;
static int fake_rate, fake_channels, starved, hurry = 4;
static float fake_left, fake_right;
static atomic_int opens, closes, lag; // lag: frames the device holds, also once it ran dry, as pulse's
static atomic_int open_ms; // how long the device takes to open
static atomic_bool no_device;

struct media_out *media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	if (no_device)
		return NULL;
	sleep_ms(open_ms);
	check(encoding == MEDIA_ENCODING_PCM_FLOAT, "the stream takes floats");
	opens++;
	pthread_mutex_lock(&lock);
	written = starved = 0;
	fake_rate = rate;
	fake_channels = channels;
	fake = media_clock_open(MEDIA_CLOCK_REAL, rate * hurry, buffer_frames);
	pthread_mutex_unlock(&lock);
	return (struct media_out *)fake;
}

int media_out_write(struct media_out *out, const void *data, int frames)
{
	pthread_mutex_lock(&lock);
	struct media_clock *clock = (struct media_clock *)out;
	if (written && media_clock_played(clock) == written)
		starved++;
	int n = media_clock_write(clock, frames);
	for (int i = 0; i < n && written < LOG_FRAMES; i++)
		heard[written++] = ((const float *)data)[i * fake_channels];
	pthread_mutex_unlock(&lock);
	return n;
}

void media_out_wait(struct media_out *out, int max_ms)
{
	media_clock_wait((struct media_clock *)out, max_ms);
}

uint64_t media_out_played(struct media_out *out)
{
	return media_clock_played((struct media_clock *)out);
}

bool media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns)
{
	media_clock_timestamp((struct media_clock *)out, frame, time_ns);
	bool any = *frame >= (uint64_t)lag;
	*frame = any ? *frame - lag : 0;
	return any;
}

void media_out_start(struct media_out *out)
{
	media_clock_start((struct media_clock *)out);
}

void media_out_pause(struct media_out *out)
{
	media_clock_pause((struct media_clock *)out);
}

void media_out_flush(struct media_out *out)
{
	pthread_mutex_lock(&lock);
	media_clock_flush((struct media_clock *)out);
	// a player that closes late may flush after the next one opened
	if ((struct media_clock *)out == fake)
		written = media_clock_played(fake);
	pthread_mutex_unlock(&lock);
}

void media_out_gain(struct media_out *out, float left, float right)
{
	fake_left = left;
	fake_right = right;
}

void media_out_close(struct media_out *out)
{
	media_clock_close((struct media_clock *)out);
	closes++;
}

/* Events, of the newest player only. */

static uint64_t token;
static _Atomic uint64_t seeked_at; // the frames written then
static atomic_int prepared, seeked, completed, errors, extra, duration, percent;
static atomic_bool ended_early, percent_fell, one_speed;

void atl_upcall_media_player(uint64_t from, enum media_player_event event, int a, int b)
{
	if (from != token)
		return;
	switch (event) {
	case MEDIA_PLAYER_PREPARED:
		duration = a;
		one_speed = b;
		prepared++;
		break;
	case MEDIA_PLAYER_SEEKED:
		pthread_mutex_lock(&lock);
		seeked_at = written;
		pthread_mutex_unlock(&lock);
		seeked++;
		break;
	case MEDIA_PLAYER_COMPLETED:
		pthread_mutex_lock(&lock);
		if (!no_device && opens && written && media_clock_played(fake) < written)
			ended_early = true;
		pthread_mutex_unlock(&lock);
		completed++;
		break;
	case MEDIA_PLAYER_BUFFERED:
		if (a < percent)
			percent_fell = true;
		percent = a;
		break;
	case MEDIA_PLAYER_ERROR:
		check(a == MEDIA_PLAYER_ERROR_UNKNOWN, "an error's what");
		extra = b;
		errors++;
		break;
	}
}

static bool reaches(atomic_int *count, int n, int ms)
{
	for (int64_t since = now_ms(); *count < n && now_ms() - since < ms;)
		sleep_ms(1);
	return *count >= n;
}

static struct media_player *open_source(const struct media_player_source *source)
{
	token++;
	prepared = seeked = completed = errors = extra = percent = 0;
	duration = -2;
	pthread_mutex_lock(&lock);
	written = starved = 0;
	pthread_mutex_unlock(&lock);
	return media_player_open(token, source);
}

static struct media_player *open_path(const char *path)
{
	return open_source(&(struct media_player_source){.path = path});
}

static struct media_player *prepare(const char *path)
{
	struct media_player *player = open_path(path);
	if (!reaches(&prepared, 1, 10000))
		fprintf(stderr, "%s: errors %d, extra %d\n", path, errors, extra);
	check(prepared == 1, "a source is prepared");
	if (!prepared)
		exit(1); // nothing after it can be told
	return player;
}

static void close_player(struct media_player *player)
{
	media_player_close(player);
	for (int64_t since = now_ms(); closes < opens && now_ms() - since < 5000;)
		sleep_ms(1);
	check(closes == opens, "a closed player's stream closes");
}

static bool near(int64_t value, int64_t want, int64_t by)
{
	bool ok = value >= want - by && value <= want + by;
	if (!ok)
		fprintf(stderr, "%lld, not %lld\n", (long long)value, (long long)want);
	return ok;
}

static void put(FILE *file, unsigned value, int bytes)
{
	for (int i = 0; i < bytes; i++)
		fputc(value >> (8 * i) & 0xff, file);
}

#define STEP 10
// a 16-bit mono wav whose sample tells its frame: frame / STEP + 1
static void wav(const char *path, int frames)
{
	FILE *file = fopen(path, "wb");
	fwrite("RIFF", 1, 4, file);
	put(file, 36 + frames * 2, 4);
	fwrite("WAVEfmt ", 1, 8, file);
	put(file, 16, 4);
	put(file, 1, 2);
	put(file, 1, 2);
	put(file, RATE, 4);
	put(file, RATE * 2, 4);
	put(file, 2, 2);
	put(file, 16, 2);
	fwrite("data", 1, 4, file);
	put(file, frames * 2, 4);
	for (int i = 0; i < frames; i++)
		put(file, i / STEP + 1, 2);
	fclose(file);
}

static int step_at(uint64_t frame)
{
	return (int)(heard[frame] * 32768 + 0.5f);
}

// from frame at on, frames of the wav from frame from on
static bool follows(uint64_t at, int from, int frames)
{
	for (int i = 0; i < frames; i++) {
		if (step_at(at + i) != (from + i) / STEP + 1) {
			fprintf(stderr, "frame %d of %d: %d, not %d\n", i, frames, step_at(at + i), (from + i) / STEP + 1);
			return false;
		}
	}
	return true;
}

static char *in_dir(const char *name)
{
	static char paths[32][128];
	static int next;
	char *path = paths[next++ % 32];
	snprintf(path, sizeof(paths[0]), "%s/%s", dir, name);
	return path;
}

static void make(const char *command)
{
	char line[1024];
	snprintf(line, sizeof(line), "cd %s && ffmpeg -v error -y %s", dir, command);
	check(system(line) == 0, "ffmpeg makes a file");
}

static void plays_whole(const char *path, int ms, int rate, uint64_t frames, int by)
{
	struct media_player *player = prepare(path);
	check(near(duration, ms, 50), "the duration");
	check(media_player_position(player) == 0, "a prepared player is at 0");
	sleep_ms(50);
	check(opens == closes, "nothing plays before the start");
	media_player_start(player);
	check(reaches(&completed, 1, 6000), "it completes");
	check(fake_rate == rate, "the source's rate");
	check(near(written, frames, by), "it plays to its last frame");
	check(!ended_early, "no end before the last frame is heard");
	check(media_player_position(player) == duration, "a completed player is at its duration");
	sleep_ms(50);
	check(prepared == 1 && completed == 1 && !errors && !seeked && !percent, "a file's events, each once");
	close_player(player);
}

static void files(void)
{
	plays_whole(RAW "/tone_m4a.m4a", 1000, 44100, 44100, 1);
	// the encoder's padding with it: 40 frames of 1152
	plays_whole(RAW "/tone_mp3.mp3", 1045, 44100, 46080, 0);
	plays_whole(RAW "/blip_ogg.ogg", 250, 44100, 11025, 1);
	plays_whole(RAW "/blip_wav.wav", 250, 22050, 5512, 1);
	char *path = in_dir("a name #1%.wav");
	wav(path, RATE);
	plays_whole(path, 1000, RATE, RATE, 0);
	check(fake_channels == 1 && follows(0, 0, RATE), "each frame as it is in the file");
	unlink(path);
}

static void seeks(const char *path)
{
	struct media_player *player = prepare(path);
	enum media_player_seek_mode modes[] = {MEDIA_PLAYER_SEEK_CLOSEST, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC,
	                                       MEDIA_PLAYER_SEEK_NEXT_SYNC, MEDIA_PLAYER_SEEK_CLOSEST_SYNC};
	for (int i = 0; i < 4; i++) {
		media_player_seek(player, 1000 + 100 * i, modes[i]);
		check(reaches(&seeked, i + 1, 2000), "a paused player seeks");
		check(near(media_player_position(player), 1000 + 100 * i, 1), "the place after a seek");
	}
	media_player_seek(player, 1500, MEDIA_PLAYER_SEEK_CLOSEST);
	reaches(&seeked, 5, 2000);
	media_player_start(player);
	sleep_ms(100);
	media_player_pause(player);
	uint64_t n = media_clock_played(fake);
	check(n > RATE / 10 && follows(0, RATE * 3 / 2, n), "it plays from the place it sought");
	check(near(media_player_position(player), 1500 + n * 1000 / RATE, 1), "the position is what was played");
	int at = media_player_position(player);
	sleep_ms(100);
	check(media_player_position(player) == at, "a pause holds the place");

	media_player_start(player);
	sleep_ms(50);
	media_player_seek(player, 200, MEDIA_PLAYER_SEEK_CLOSEST);
	check(media_player_position(player) == 200, "the place while it seeks");
	check(reaches(&seeked, 6, 2000), "a playing player seeks");
	uint64_t from = seeked_at;
	check(reaches(&completed, 1, 4000), "it plays on after a seek");
	check(written - from == RATE * 28 / 10 && follows(from, RATE / 5, RATE * 28 / 10), "from the new place to the end");
	from = written;

	media_player_start(player);
	check(media_player_position(player) < 500, "a start after the end is back at the start");
	check(reaches(&completed, 2, 4000), "it plays again");
	check(written == from + 3 * RATE && follows(from, 0, 3 * RATE), "a start after the end plays from the first frame");

	media_player_seek(player, 3000, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC);
	check(reaches(&seeked, 7, 2000) && media_player_position(player) == 3000, "a seek to the end");
	sleep_ms(50);
	check(completed == 2, "a paused player doesn't end");
	media_player_start(player);
	check(reaches(&completed, 3, 2000), "a start at the end ends");
	media_player_seek(player, 2900, MEDIA_PLAYER_SEEK_CLOSEST);
	reaches(&seeked, 8, 2000);
	from = written;
	media_player_start(player);
	check(reaches(&completed, 4, 2000) && written - from == RATE / 10, "a seek after the end is where a start plays from");
	check(seeked == 8 && completed == 4 && !errors, "one event for each");
	close_player(player);
}

// a compressed file's frames start every 23 ms; GStreamer's mp4 demuxer takes the place itself for the
// one after, and the frame before for the nearest
static void seek_modes(void)
{
	struct media_player *player = prepare(RAW "/tone_m4a.m4a");
	int place[4];
	for (int mode = MEDIA_PLAYER_SEEK_PREVIOUS_SYNC; mode <= MEDIA_PLAYER_SEEK_CLOSEST; mode++) {
		media_player_seek(player, 510, mode);
		check(reaches(&seeked, mode + 1, 2000), "a compressed file seeks");
		place[mode] = media_player_position(player);
	}
	check(place[MEDIA_PLAYER_SEEK_CLOSEST] == 510, "the place itself");
	check(place[MEDIA_PLAYER_SEEK_PREVIOUS_SYNC] < 510 && place[MEDIA_PLAYER_SEEK_PREVIOUS_SYNC] >= 486, "the frame before");
	check(place[MEDIA_PLAYER_SEEK_NEXT_SYNC] >= 510 && place[MEDIA_PLAYER_SEEK_NEXT_SYNC] <= 534, "not before the place");
	check(near(place[MEDIA_PLAYER_SEEK_CLOSEST_SYNC], 510, 24), "a frame near it");
	close_player(player);
}

static void pauses(const char *path)
{
	struct media_player *player = prepare(path);
	media_player_gain(player, 0.5f, 0.25f);
	media_player_start(player);
	int starts = 0;
	for (; completed == 0 && starts < 300; starts++) {
		media_player_pause(player);
		int before = completed;
		sleep_ms(2);
		check(completed == before, "no end comes after a pause");
		media_player_start(player);
		sleep_ms(3);
	}
	check(completed == 1 && written == RATE / 2 && follows(0, 0, RATE / 2), "pauses lose no frame");
	check(fake_left == 0.5f && fake_right == 0.25f, "a gain set before the stream opens counts");
	close_player(player);
}

static long switches(void)
{
	struct rusage usage;
	getrusage(RUSAGE_SELF, &usage);
	return usage.ru_nvcsw;
}

static void rests(const char *path)
{
	struct media_player *player = prepare(path);
	sleep_ms(300);
	long before = switches();
	sleep_ms(1000);
	check(switches() - before < 25, "a prepared player with its stock sleeps");
	media_player_start(player);
	sleep_ms(100);
	media_player_pause(player);
	sleep_ms(300);
	before = switches();
	sleep_ms(1000);
	check(switches() - before < 25, "and so does a paused one");
	media_player_start(player);
	check(reaches(&completed, 1, 5000) && written == 3 * RATE, "a start wakes it");
	close_player(player);
}

static void slow_device(const char *path)
{
	open_ms = 600;
	struct media_player *player = prepare(path);
	media_player_start(player);
	sleep_ms(100);
	int64_t since = now_ms();
	media_player_position(player);
	media_player_pause(player);
	check(now_ms() - since < 200, "calls don't wait for the device to open");
	sleep_ms(800);
	check(written == 0, "nothing plays after the pause");
	media_player_start(player);
	check(reaches(&completed, 1, 5000) && written == RATE / 2 && follows(0, 0, RATE / 2), "it plays whole on the device that opened meanwhile");
	close_player(player);
	open_ms = 0;
}

static void loops(const char *path)
{
	hurry = 1;
	struct media_player *player = open_path(path);
	media_player_loop(player, true);
	check(reaches(&prepared, 1, 10000), "prepared");
	media_player_start(player);
	int last = 0, wraps = 0;
	for (int64_t since = now_ms(); (wraps < 3 || last < 100) && now_ms() - since < 5000; sleep_ms(1)) {
		int at = media_player_position(player);
		wraps += at < last - 250;
		last = at;
	}
	check(wraps == 3 && last < 400, "the position wraps at each round's end");
	check(!completed && starved == 0, "a loop has no end and no gap");
	media_player_loop(player, false);
	check(reaches(&completed, 1, 2000), "it ends once it loops no more");
	check(written == 4 * RATE / 2, "after the round it was in");
	for (int i = 0; i < 4; i++)
		check(follows(i * RATE / 2, 0, RATE / 2), "every round is whole");
	close_player(player);

	player = prepare(path);
	media_player_loop(player, true);
	media_player_start(player);
	for (int64_t since = now_ms(); media_player_position(player) < 400 && now_ms() - since < 5000;)
		sleep_ms(1);
	check(written > RATE / 2, "the next round is queued");
	media_player_loop(player, false);
	check(reaches(&completed, 1, 2000) && near(written, RATE / 2, 2), "a round that is only queued doesn't play");
	close_player(player);

	player = prepare(path);
	media_player_loop(player, true);
	media_player_seek(player, 500, MEDIA_PLAYER_SEEK_CLOSEST);
	reaches(&seeked, 1, 2000);
	media_player_start(player);
	sleep_ms(200);
	check(!completed && media_player_position(player) > 50 && media_player_position(player) < 450, "a loop goes on from a seek to the end");
	close_player(player);

	char *blink = in_dir("blink.wav");
	wav(blink, RATE / 25);
	player = prepare(blink);
	media_player_loop(player, true);
	media_player_start(player);
	wraps = last = 0;
	int64_t began = now_ms();
	for (; now_ms() - began < 400; sleep_ms(1)) {
		int at = media_player_position(player);
		wraps += at < last;
		last = at;
	}
	check(wraps >= 5 && wraps <= (now_ms() - began) / 40 + 1 && starved == 0, "a loop shorter than the queue");
	media_player_loop(player, false);
	check(reaches(&completed, 1, 2000) && media_player_position(player) == 40, "it ends too");
	close_player(player);

	// GStreamer now and then lost a round's seek, in one player of some twenty
	bool all_end = true;
	for (int i = 0; i < 30 && all_end; i++) {
		player = prepare(blink);
		media_player_loop(player, true);
		media_player_start(player);
		sleep_ms(200 + i);
		media_player_loop(player, false);
		all_end = reaches(&completed, 1, 2000);
		close_player(player);
	}
	check(all_end, "no round is lost");
	hurry = 4;
}

static void speeds(const char *path)
{
	struct media_player *player = open_path(path);
	check(media_player_speed(player, 2), "a speed before the prepare");
	reaches(&prepared, 1, 5000);
	media_player_start(player);
	bool right = true;
	for (int i = 0; i < 20; i++) {
		sleep_ms(5);
		media_player_pause(player);
		right &= opens == closes || near(media_player_position(player), media_clock_played(fake) * 2000 / RATE, 40);
		media_player_start(player);
	}
	check(right, "the position at twice the speed");
	check(reaches(&completed, 1, 5000) && near(written, 3 * RATE / 2, RATE / 20), "twice as fast");
	check(media_player_speed(player, 0.5f) && media_player_speed(player, 1), "a speed after the end");
	uint64_t from = written;
	media_player_start(player);
	for (int64_t since = now_ms(); media_player_position(player) < 600 && now_ms() - since < 5000;)
		sleep_ms(1);
	int before = media_player_position(player);
	check(media_player_speed(player, 0.5f), "a speed while it plays");
	int after = media_player_position(player);
	check(near(after, before, 150), "it plays on from where it is");
	int64_t since = now_ms();
	sleep_ms(200);
	int moved = media_player_position(player) - after;
	int64_t took = now_ms() - since;
	check(moved > 150 && moved < took * 2 + 150, "the position goes at the new speed");
	check(reaches(&completed, 2, 8000), "it ends");
	uint64_t fast = before * (uint64_t)RATE / 1000;
	check(near(written - from, fast + 2 * (3 * RATE - fast), RATE / 5), "the rest takes twice as long");
	check(prepared == 1 && !seeked && !errors, "a speed has no event");
	close_player(player);
}

static void fails(const char *path, int why)
{
	struct media_player *player = open_path(path);
	check(reaches(&errors, 1, 20000), "a bad source fails");
	if (extra != why)
		fprintf(stderr, "%s: extra %d\n", path, extra);
	check(extra == why, "the error's extra");
	sleep_ms(30);
	check(errors == 1 && !prepared, "once, and it isn't prepared");
	check(media_player_position(player) == 0, "a failed player's place");
	close_player(player);
}

static void broken(void)
{
	char *path = in_dir("broken");
	fails(in_dir("missing.mp3"), MEDIA_PLAYER_ERROR_IO);
	FILE *file = fopen(path, "wb");
	fputs("not a sound, only some text that no decoder takes", file);
	fclose(file);
	fails(path, MEDIA_PLAYER_ERROR_UNSUPPORTED);
	fclose(fopen(path, "wb"));
	fails(path, MEDIA_PLAYER_ERROR_UNSUPPORTED);
	// a wav that ends before its data: GStreamer gives no frame of it, no error and no end
	wav(path, 0);
	file = fopen(path, "r+b");
	fseek(file, 36, SEEK_SET);
	fwrite("LIST", 1, 4, file);
	put(file, 26, 4);
	fclose(file);
	fails(path, MEDIA_PLAYER_ERROR_MALFORMED);
	wav(path, RATE);
	file = fopen(path, "r+b");
	fseek(file, 22, SEEK_SET);
	put(file, 0, 2); // no channels
	fclose(file);
	fails(path, MEDIA_PLAYER_ERROR_MALFORMED);

	unlink(path);
}

static void odd(const char *path)
{
	// no length in the file
	make("-f lavfi -i sine=frequency=440:sample_rate=44100:duration=3 -c:a libmp3lame -b:a 96k -write_xing 0 plain.mp3");
	plays_whole(in_dir("plain.mp3"), 3030, 44100, 133632, 1152);
	// the guess from its loud start is too short
	make("-f lavfi -i 'aevalsrc=if(lt(t\\,1)\\,random(0)\\,0):s=44100:d=6' -c:a libmp3lame -q:a 0 -write_xing 0 guessed.mp3");
	struct media_player *guessed = prepare(in_dir("guessed.mp3"));
	check(duration > 0 && duration < 5000, "a guessed length");
	media_player_start(guessed);
	int furthest = 0;
	for (int64_t since = now_ms(); !completed && now_ms() - since < 5000; sleep_ms(1)) {
		int at = media_player_position(guessed);
		furthest = at > furthest ? at : furthest;
	}
	check(completed && furthest == duration, "the place never passes the length");
	close_player(guessed);
	make("-f lavfi -i testsrc=size=160x120:rate=10:duration=1 -c:v libx264 -pix_fmt yuv420p mute.mp4");
	plays_whole(in_dir("mute.mp4"), 1000, 48000, 48000, 0);
	make("-f lavfi -i testsrc=size=160x120 -frames:v 1 picture.png");
	fails(in_dir("picture.png"), MEDIA_PLAYER_ERROR_UNSUPPORTED);
	make("-f lavfi -i testsrc=size=160x120:rate=10:duration=1 -i " RAW "/tone_m4a.m4a -c:v libx264 -pix_fmt yuv420p"
	     " -c:a copy clip.mp4");
	plays_whole(in_dir("clip.mp4"), 1000, 44100, 44100, 1);

	// streams with no decoder beside the sound: a subtitle, and a picture's codec
	FILE *subtitle = fopen(in_dir("clip.srt"), "w");
	fputs("1\n00:00:00,000 --> 00:00:00,900\nHello\n", subtitle);
	fclose(subtitle);
	make("-i clip.mp4 -i clip.srt -map 0 -map 1 -c copy -c:s mov_text subtitles.mp4");
	plays_whole(in_dir("subtitles.mp4"), 1000, 44100, 44100, 1);
	make("-i clip.mp4 -c:v snow -strict -2 -c:a copy snow.mkv");
	// matroska keeps the aac's padding
	plays_whole(in_dir("snow.mkv"), 1000, 44100, 46080, 1024);
	make("-f lavfi -i sine=duration=1 -c:a g723_1 -ar 8000 -ac 1 -b:a 6300 undecoded.mkv");
	fails(in_dir("undecoded.mkv"), MEDIA_PLAYER_ERROR_UNSUPPORTED);

	lag = RATE / 5;
	struct media_player *player = prepare(path);
	int before = opens;
	media_player_start(player);
	int64_t last = now_ms();
	while ((opens == before || media_clock_played(fake) < RATE / 2) && now_ms() - last < 5000)
		sleep_ms(1);
	check(!completed && media_player_position(player) <= 300, "the position trails by what the device holds");
	last = now_ms();
	check(reaches(&completed, 1, 2000) && now_ms() - last > 160, "the end comes once it played that out");
	close_player(player);
	// seeks while the last frames are still to be heard: each short rest is waited for anew
	hurry = 200;
	lag = RATE;
	player = prepare(in_dir("long.wav"));
	for (int i = 0; i < 3; i++) {
		media_player_start(player);
		last = now_ms();
		while (media_player_position(player) < 2000 && now_ms() - last < 5000)
			sleep_ms(1);
		sleep_ms(400);
		int ends = completed;
		last = now_ms();
		media_player_seek(player, 2999, MEDIA_PLAYER_SEEK_CLOSEST);
		media_player_start(player);
		check(reaches(&completed, ends + 1, 5000) && now_ms() - last > 800, "a seek at the end isn't cut");
	}
	lag = RATE / 5;
	hurry = 4;
	close_player(player);
	// shorter than what the device holds, which then never says that a frame is heard
	char *tick = in_dir("tick.wav");
	wav(tick, RATE / 50);
	player = prepare(tick);
	media_player_start(player);
	last = now_ms();
	check(reaches(&completed, 1, 3000) && now_ms() - last > 200, "a sound shorter than the device's queue isn't cut");
	close_player(player);
	lag = 0;

	no_device = true;
	player = prepare(path);
	int64_t since = now_ms();
	media_player_start(player);
	sleep_ms(250);
	int at = media_player_position(player);
	check(at > 50 && at <= now_ms() - since, "with no device the position moves");
	check(reaches(&completed, 1, 3000) && now_ms() - since > 480, "and the end comes on time");
	close_player(player);
	no_device = false;
}

/* The server: files of dir. */

static int port;
static atomic_bool hang;          // it takes requests and answers none
static atomic_bool no_ranges;     // it doesn't know them
static atomic_bool silent_ranges; // it honours them and says so nowhere
static atomic_bool slow;          // a body comes at 80 % of the wav's own pace
static atomic_int cut;            // bytes of a body after which it breaks off, and refuses what comes then
static atomic_int hung, left_hung, requests;
static char last_request[4096]; // under lock

static void answer(int peer)
{
	char request[4096] = "";
	size_t n = 0;
	while (!strstr(request, "\r\n\r\n")) {
		ssize_t got = recv(peer, request + n, sizeof(request) - 1 - n, 0);
		if (got <= 0)
			return;
		request[n += got] = 0;
	}
	requests++;
	pthread_mutex_lock(&lock);
	strcpy(last_request, request);
	pthread_mutex_unlock(&lock);
	if (hang) {
		hung++;
		char byte;
		while (recv(peer, &byte, 1, 0) > 0)
			;
		left_hung++;
		return;
	}
	char name[64] = "", header[512];
	sscanf(request, "GET /%63s", name);
	FILE *file = cut < 0 ? NULL : fopen(in_dir(name), "rb");
	if (!file) {
		strcpy(header, "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
		send(peer, header, strlen(header), MSG_NOSIGNAL);
		return;
	}
	fseek(file, 0, SEEK_END);
	long size = ftell(file), from = 0, to = size - 1;
	char *range = strcasestr(request, "\r\nRange: bytes=");
	if (range && !no_ranges) {
		sscanf(range + 15, "%ld-%ld", &from, &to);
		snprintf(header, sizeof(header), "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes %ld-%ld/%ld\r\n"
		         "%sContent-Length: %ld\r\nConnection: close\r\n\r\n", from, to, size, silent_ranges ? "" : "Accept-Ranges: bytes\r\n", to - from + 1);
	} else {
		snprintf(header, sizeof(header), "HTTP/1.1 200 OK\r\n%sContent-Length: %ld\r\nConnection: close\r\n\r\n",
		         no_ranges || silent_ranges ? "" : "Accept-Ranges: bytes\r\n", size);
	}
	send(peer, header, strlen(header), MSG_NOSIGNAL);
	fseek(file, from, SEEK_SET);
	char bytes[4096];
	for (long left = to - from + 1; left > 0;) {
		size_t got = fread(bytes, 1, left < 4096 ? left : 4096, file);
		if (!got || send(peer, bytes, got, MSG_NOSIGNAL) < 0)
			break;
		left -= got;
		if (slow)
			sleep_ms(got * 1000 / (RATE * 2 * 8 / 10));
		if (cut && size - left >= cut) {
			// what came is played meanwhile
			reaches(&prepared, 1, 10000);
			cut = -1;
			break;
		}
	}
	fclose(file);
}

static void *serve_one(void *arg)
{
	int peer = (int)(intptr_t)arg;
	answer(peer);
	shutdown(peer, SHUT_WR);
	close(peer);
	return NULL;
}

static void *serve(void *arg)
{
	int listener = (int)(intptr_t)arg;
	for (;;) {
		int peer = accept(listener, NULL, NULL);
		pthread_t thread;
		pthread_create(&thread, NULL, serve_one, (void *)(intptr_t)peer);
		pthread_detach(thread);
	}
	return NULL;
}

static void start_server(void)
{
	int listener = socket(AF_INET, SOCK_STREAM, 0);
	struct sockaddr_in at = {.sin_family = AF_INET, .sin_addr.s_addr = htonl(INADDR_LOOPBACK)};
	socklen_t size = sizeof(at);
	if (bind(listener, (struct sockaddr *)&at, size) || listen(listener, 16) || getsockname(listener, (struct sockaddr *)&at, &size))
		abort();
	port = ntohs(at.sin_port);
	pthread_t thread;
	pthread_create(&thread, NULL, serve, (void *)(intptr_t)listener);
}

static const char *url(const char *name)
{
	static char text[128];
	snprintf(text, sizeof(text), "http://127.0.0.1:%d/%s", port, name);
	return text;
}

static bool requested(const char *header)
{
	pthread_mutex_lock(&lock);
	bool found = strstr(last_request, header) != NULL;
	pthread_mutex_unlock(&lock);
	return found;
}

static void http(void)
{
	const char *cookies[] = {"id=7; path=/", "elsewhere=1; domain=example.org", "deep=1; path=/deep", "b=2", NULL};
	// qtdemux jumps over a sound this large to the index behind it
	make("-f lavfi -i anoisesrc=sample_rate=48000:duration=5 -ac 2 -c:a aac -b:a 512k noise.m4a");
	make("-stream_loop 45 -i noise.m4a -c copy index_last.mp4");
	struct media_player *player = open_source(&(struct media_player_source){url("long.wav"), "Dine test", cookies});
	check(reaches(&prepared, 1, 10000), "http is prepared");
	check(near(duration, 3000, 1), "an http file's duration");
	check(!one_speed, "and that it plays at others");
	check(requested("\r\nUser-Agent: Dine test\r\n"), "the app's user agent");
	check(requested("id=7") && requested("b=2") && !requested("path") && !requested("elsewhere") && !requested("deep"),
	      "the cookies of this place, as a request has them");
	media_player_start(player);
	check(reaches(&completed, 1, 6000) && written == 3 * RATE && follows(0, 0, 3 * RATE), "http plays to its last frame");
	media_player_seek(player, 2000, MEDIA_PLAYER_SEEK_CLOSEST);
	check(reaches(&seeked, 1, 5000), "http seeks");
	uint64_t from = written;
	media_player_start(player);
	check(reaches(&completed, 2, 5000) && written - from == RATE && follows(from, 2 * RATE, RATE), "and plays from there");
	check(percent == 100 && !percent_fell, "the buffered percent grows to 100 and stays");
	close_player(player);

	no_ranges = true;
	player = prepare(url("half.wav"));
	check(one_speed, "a source with no seek tells of its one speed");
	check(!media_player_speed(player, 2) && media_player_speed(player, 1), "a source with no seek plays at speed 1 only");
	media_player_start(player);
	check(reaches(&completed, 1, 5000), "a server without ranges plays");
	from = written;
	media_player_start(player);
	check(reaches(&completed, 2, 5000) && written - from == RATE / 2 && follows(from, 0, RATE / 2), "and plays again");
	media_player_seek(player, 100, MEDIA_PLAYER_SEEK_CLOSEST);
	check(reaches(&seeked, 1, 2000) && !errors, "a seek it can't do still ends");
	close_player(player);
	no_ranges = false;

	silent_ranges = true;
	player = prepare(url("half.wav"));
	check(one_speed, "no word of ranges, and none was asked for");
	close_player(player);
	player = prepare(url("index_last.mp4"));
	check(!one_speed, "an answered range shows that it can seek");
	media_player_seek(player, 500, MEDIA_PLAYER_SEEK_CLOSEST);
	check(reaches(&seeked, 1, 5000) && near(media_player_position(player), 500, 2), "and it does");
	close_player(player);
	silent_ranges = false;

	fails(url("missing.wav"), MEDIA_PLAYER_ERROR_IO);
	make("-f lavfi -i sine=duration=1 -c:a g723_1 -ar 8000 -ac 1 -b:a 6300 undecoded.mkv");
	fails(url("undecoded.mkv"), MEDIA_PLAYER_ERROR_UNSUPPORTED);
}

// the pitch of the ms heard from frame at on
static int pitch(uint64_t at, int ms)
{
	int rises = 0;
	for (uint64_t i = at + 1; i < at + (uint64_t)fake_rate * ms / 1000; i++)
		rises += heard[i - 1] < 0 && heard[i] >= 0;
	return rises * 1000 / ms;
}

static void underruns(void)
{
	slow = true;
	hurry = 1;
	struct media_player *player = prepare(url("long.wav"));
	media_player_start(player);
	check(reaches(&completed, 1, 15000) && follows(0, 0, 3 * RATE), "a slow source plays whole");
	check(starved <= 45, "it waits for a stock instead of playing in scraps");
	close_player(player);
	hurry = 4;
	slow = false;
}

static void hls(void)
{
	// each second at a pitch of its own: 400, 800 and 1200 Hz
	make("-f lavfi -i 'aevalsrc=0.5*sin(2*PI*(400+400*floor(t))*t):s=44100:d=3' -c:a aac -f hls -hls_time 0.5"
	     " -hls_list_size 0 tone.m3u8");
	no_ranges = true; // its segments need none
	struct media_player *player = open_source(&(struct media_player_source){url("tone.m3u8"), "Dine test", NULL});
	check(reaches(&prepared, 1, 15000), "HLS is prepared");
	check(near(duration, 3000, 100), "its duration");
	int before = requests;
	media_player_start(player);
	check(reaches(&completed, 1, 15000) && near(written, 3 * 44100, 3000), "HLS plays all its segments");
	check(near(pitch(44100 / 4, 500), 400, 10) && near(pitch(44100 * 9 / 4, 500), 1200, 10), "each in its place");
	check(before >= 2 && requested(".ts ") && requested("\r\nUser-Agent: Dine test\r\n"), "a segment's request");
	media_player_seek(player, 1200, MEDIA_PLAYER_SEEK_CLOSEST);
	check(reaches(&seeked, 1, 5000) && near(media_player_position(player), 1200, 50), "HLS seeks");
	uint64_t from = seeked_at;
	media_player_start(player);
	check(reaches(&completed, 2, 15000) && near(written - from, 44100 * 18 / 10, 3000), "HLS plays on from there");
	check(near(pitch(from + 44100 / 10, 500), 800, 10), "with the sound of that place");
	close_player(player);
	no_ranges = false;
}

static void breaks_off(void)
{
	struct stat file;
	stat(in_dir("long.wav"), &file);
	cut = file.st_size / 2;
	struct media_player *player = prepare(url("long.wav"));
	media_player_start(player);
	check(reaches(&errors, 1, 30000), "a stream that breaks off fails");
	check(extra == MEDIA_PLAYER_ERROR_IO && errors == 1 && !completed, "with an error, not an end");
	check(near(written, 3 * RATE / 2, RATE / 10) && follows(0, 0, RATE), "after what came");
	check(percent > 0 && percent < 60, "and is never told as buffered whole");
	close_player(player);
	cut = 0;
}

static void closes_early(const char *path)
{
	hang = true;
	struct media_player *player = open_path(url("long.wav"));
	check(reaches(&hung, 1, 5000), "the server has the request");
	int64_t since = now_ms();
	media_player_close(player);
	check(now_ms() - since < 250, "a close while it prepares doesn't wait");
	check(reaches(&left_hung, 1, 5000), "and lets go of the source");
	fails(url("long.wav"), MEDIA_PLAYER_ERROR_TIMED_OUT);
	hang = false;
	int before = opens;
	for (int i = 0; i < 40; i++) {
		player = open_path(path);
		sleep_ms(i * 2);
		if (prepared)
			media_player_start(player);
		sleep_ms(i % 7);
		media_player_close(player);
	}
	for (int64_t from = now_ms(); closes < opens && now_ms() - from < 5000;)
		sleep_ms(1);
	check(opens > before && closes == opens, "closed at any time, each stream closes");
	check(!errors, "a close is no error");
}

static void clean(void)
{
	char line[64];
	snprintf(line, sizeof(line), "rm -r -- %s", dir);
	if (system(line))
		fprintf(stderr, "%s stays\n", dir);
}

int main(void)
{
	if (!mkdtemp(dir))
		return 1;
	atexit(clean);
	wav(in_dir("long.wav"), 3 * RATE);
	wav(in_dir("half.wav"), RATE / 2);
	start_server();
	files();
	seeks(in_dir("long.wav"));
	seek_modes();
	pauses(in_dir("half.wav"));
	rests(in_dir("long.wav"));
	slow_device(in_dir("half.wav"));
	loops(in_dir("half.wav"));
	speeds(in_dir("long.wav"));
	broken();
	odd(in_dir("half.wav"));
	http();
	underruns();
	hls();
	breaks_off();
	closes_early(in_dir("half.wav"));

	return failures != 0;
}
