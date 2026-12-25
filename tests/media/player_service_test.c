/* SPDX-License-Identifier: MIT */
/* The shared player service on a fake backend whose events the test sends: every call in every state
 * against mediaplayer.cpp's rules; a prepare in both forms, ended by the source, a failure, a reset,
 * a release or the app's end; queued seeks; an end that crosses a seek, a setLooping or a stop; the
 * next player; gain and duck; an app's wrong call while its player plays; events that come late.
 * The fake counts overlapping calls on one player, calls on a closed one and calls made while the
 * service would block an upcall. */

#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "src/shared/media_player_service.h"
#include "src/shared/media_service.h"
#include "src/shared/upcall.h"

#define LENGTH(array) ((int)(sizeof(array) / sizeof(*(array))))

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static void sleep_ms(int ms)
{
	struct timespec ts = {ms / 1000, (ms % 1000) * 1000000L};
	nanosleep(&ts, NULL);
}

static char apps[8];
#define APP(i) ((struct atl_app *)&apps[i])
static atomic_bool app_ended[8];
static float ducks[8] = {1, 1, 1, 1, 1, 1, 1, 1};

bool media_service_app_ended(struct atl_app *app)
{
	return app && app_ended[(char *)app - apps];
}

float media_service_app_duck_factor(struct atl_app *app)
{
	return app ? ducks[(char *)app - apps] : 1;
}

struct media_player {
	uint64_t token;
	char path[32];
	atomic_int busy;
	bool playing, loop, closed;
	int starts, pauses, seeks;
	int seek_ms;
	enum media_player_seek_mode seek_mode;
	float left, right, speed;
	int position;
};
static struct media_player *_Atomic last; // the last opened; never freed: a call after its close stays safe to count
static atomic_int overlaps, after_close, closes;
static bool refuse_speed;
static bool prepared_in_speed; // the end of a prepare comes during the speed call, for a source of one speed
static atomic_bool upcall_in_open;
static atomic_bool slow_open, in_open;

static void enter(struct media_player *player)
{
	if (atomic_fetch_add(&player->busy, 1))
		overlaps++;
	if (player->closed)
		after_close++;
	// of no player: hangs a service that calls the slot under its lock
	atl_upcall_media_player(UINT64_MAX, MEDIA_PLAYER_BUFFERED, 0, 0);
}

static void leave(struct media_player *player)
{
	atomic_fetch_sub(&player->busy, 1);
}

struct media_player *media_player_open(uint64_t token, const struct media_player_source *source)
{
	struct media_player *player = calloc(1, sizeof(*player));
	player->token = token;
	snprintf(player->path, sizeof(player->path), "%s", source->path);
	player->left = player->right = player->speed = 1;
	last = player;
	if (upcall_in_open)
		atl_upcall_media_player(token, MEDIA_PLAYER_PREPARED, 1000, 0);
	in_open = true;
	while (slow_open)
		sleep_ms(1);
	in_open = false;
	return player;
}

void media_player_start(struct media_player *player)
{
	enter(player);
	player->starts++;
	player->playing = true;
	leave(player);
}

void media_player_pause(struct media_player *player)
{
	enter(player);
	player->pauses++;
	player->playing = false;
	leave(player);
}

void media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode)
{
	enter(player);
	player->seeks++;
	player->seek_ms = ms;
	player->seek_mode = mode;
	leave(player);
}

void media_player_loop(struct media_player *player, bool loop)
{
	enter(player);
	player->loop = loop;
	leave(player);
}

void media_player_gain(struct media_player *player, float left, float right)
{
	enter(player);
	player->left = left;
	player->right = right;
	leave(player);
}

bool media_player_speed(struct media_player *player, float speed)
{
	enter(player);
	if (!refuse_speed)
		player->speed = speed;
	leave(player);
	if (prepared_in_speed)
		atl_upcall_media_player(player->token, MEDIA_PLAYER_PREPARED, -1, 1);
	return !refuse_speed;
}

int media_player_position(struct media_player *player)
{
	enter(player);
	int position = player->position;
	leave(player);
	return position;
}

void media_player_close(struct media_player *player)
{
	enter(player);
	player->closed = true;
	closes++;
	leave(player);
}

static void event(struct media_player *player, enum media_player_event event, int a)
{
	atl_upcall_media_player(player->token, event, a, event == MEDIA_PLAYER_ERROR ? MEDIA_PLAYER_ERROR_IO : 0);
}

static atomic_int readies;

static void ready(void *data)
{
	(*(atomic_int *)data)++;
}

static struct media_service_player *create(int app)
{
	return media_player_service_create(APP(app), ready, &readies);
}

// the messages waiting, as "what,arg1 " each
static const char *messages(struct media_service_player *player)
{
	static char text[256];
	struct media_player_message message;
	text[0] = '\0';
	while (media_player_service_next(player, &message))
		snprintf(text + strlen(text), sizeof(text) - strlen(text), "%d,%d ", message.what, message.arg1);
	return text;
}

static bool said(struct media_service_player *player, const char *wanted)
{
	const char *text = messages(player);
	if (strcmp(text, wanted))
		printf("messages \"%s\", wanted \"%s\"\n", text, wanted);
	return !strcmp(text, wanted);
}

static const struct media_player_source SOURCE = {.path = "/tone"};

static int prepare_async(struct media_service_player *player)
{
	uint64_t prepare;
	bool wants_source;
	int status = media_player_service_prepare(player, false, &prepare, &wants_source);
	if (wants_source)
		media_player_service_open(player, prepare, &SOURCE);
	return status;
}

static int prepare_sync(struct media_service_player *player)
{
	uint64_t prepare;
	bool wants_source;
	int status = media_player_service_prepare(player, true, &prepare, &wants_source);
	if (status != MEDIA_PLAYER_OK)
		return status;
	if (wants_source)
		media_player_service_open(player, prepare, &SOURCE);
	return media_player_service_wait(player, prepare);
}

static struct media_service_player *playing(int app)
{
	struct media_service_player *player = create(app);
	media_player_service_set_source(player);
	prepare_async(player);
	event(last, MEDIA_PLAYER_PREPARED, 1000);
	media_player_service_start(player);
	messages(player);
	return player;
}

static const enum media_player_state STATES[] = {
	MEDIA_PLAYER_STATE_ERROR, MEDIA_PLAYER_STATE_IDLE, MEDIA_PLAYER_STATE_INITIALIZED,
	MEDIA_PLAYER_STATE_PREPARING, MEDIA_PLAYER_STATE_PREPARED, MEDIA_PLAYER_STATE_STARTED,
	MEDIA_PLAYER_STATE_PAUSED, MEDIA_PLAYER_STATE_STOPPED, MEDIA_PLAYER_STATE_COMPLETE,
};
static const char *const NAMES[] = {"error", "idle", "initialized", "preparing", "prepared", "started", "paused", "stopped", "complete"};

static struct media_service_player *in_state(int state)
{
	struct media_service_player *player = create(0);
	if (state == 1)
		return player;
	media_player_service_set_source(player);
	if (state == 2)
		return player;
	prepare_async(player);
	if (state == 3)
		return player;
	if (state == 0) {
		event(last, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN);
		messages(player);
		return player;
	}
	event(last, MEDIA_PLAYER_PREPARED, 1000);
	if (state != 4)
		media_player_service_start(player);
	if (state == 6)
		media_player_service_pause(player);
	else if (state == 7)
		media_player_service_stop(player);
	else if (state == 8)
		event(last, MEDIA_PLAYER_COMPLETED, 0);
	messages(player);
	return player;
}

static int a_reset(struct media_service_player *player) { return media_player_service_reset(player); }
static int a_seek(struct media_service_player *player) { return media_player_service_seek(player, 10, MEDIA_PLAYER_SEEK_CLOSEST); }
static int a_position(struct media_service_player *player) { int ms; return media_player_service_position(player, &ms); }
static int a_duration(struct media_service_player *player) { int ms; return media_player_service_duration(player, &ms); }
static int a_speed(struct media_service_player *player) { return media_player_service_set_speed(player, 1.5f, 1); }
static int a_zero_speed(struct media_service_player *player) { return media_player_service_set_speed(player, 0, 1); }
static int a_get_speed(struct media_service_player *player) { float speed; return media_player_service_speed(player, &speed); }
static int no_next(struct media_service_player *player) { return media_player_service_set_next(player, NULL); }
static int as_next(struct media_service_player *player)
{
	struct media_service_player *other = in_state(5);
	int status = media_player_service_set_next(other, player);
	media_player_service_release(other);
	return status;
}

/* Per state above, the state a call leads to, as its letter; '.': the same one; '-': refused with
 * INVALID_OPERATION, 'n': with NO_INIT, both changing nothing. */
static const char LETTERS[] = "eiIPpsShc";
static const struct {
	const char *name;
	int (*call)(struct media_service_player *player);
	const char *leads;
} CALLS[] = {
	//                                                         eiIPpsShc
	{"setDataSource", media_player_service_set_source,        "II-------"},
	{"prepareAsync", prepare_async,                           "--P----P-"},
	{"start", media_player_service_start,                     "----s.s-s"},
	{"stop", media_player_service_stop,                       "----hhh.h"},
	{"pause", media_player_service_pause,                     "-----S.-."},
	{"seekTo", a_seek,                                        "----...-."},
	{"reset", a_reset,                                        "i.iiiiiii"},
	{"getCurrentPosition", a_position,                        ".-......."},
	{"getDuration", a_duration,                               "----....."},
	{"setPlaybackParams", a_speed,                            ".-..s.s-s"},
	{"setPlaybackParams(0)", a_zero_speed,                    ".-...S.-."},
	{"getPlaybackParams", a_get_speed,                        ".-......."},
	{"setNextMediaPlayer(null)", no_next,                     ".n......."},
	{"being the next player", as_next,                        "----.-.-."},
};

static void every_call_in_every_state(void)
{
	for (int c = 0; c < LENGTH(CALLS); c++) {
		for (int s = 0; s < LENGTH(STATES); s++) {
			struct media_service_player *player = in_state(s);
			char what[128];
			snprintf(what, sizeof(what), "%s while %s", CALLS[c].name, NAMES[s]);
			check(media_player_service_state(player) == STATES[s], NAMES[s]);
			int status = CALLS[c].call(player);
			char lead = CALLS[c].leads[s];
			int wanted = lead == '-' ? MEDIA_PLAYER_INVALID_OPERATION : lead == 'n' ? MEDIA_PLAYER_NO_INIT : MEDIA_PLAYER_OK;
			const char *to = strchr(LETTERS, lead);
			enum media_player_state state = STATES[to ? to - LETTERS : s];
			if (status != wanted || media_player_service_state(player) != state)
				printf("status %d, state %#x: wanted %d, %#x\n", status, media_player_service_state(player), wanted, state);
			check(status == wanted && media_player_service_state(player) == state, what);
			check(media_player_service_playing(player) == (state == MEDIA_PLAYER_STATE_STARTED), "only a started player plays");
			media_player_service_set_looping(player, true);
			check(media_player_service_looping(player) == (state != MEDIA_PLAYER_STATE_IDLE), "isLooping: false while idle");
			media_player_service_release(player);
		}
	}
	check(closes > 0, "a release closes the slot's player");
}

static void preparing(void)
{
	struct media_service_player *player = create(0);
	int before = readies;
	media_player_service_set_source(player);
	check(prepare_async(player) == MEDIA_PLAYER_OK && !strcmp(last->path, "/tone") && said(player, ""), "a prepareAsync only begins");
	int ms;
	check(media_player_service_position(player, &ms) == MEDIA_PLAYER_OK && ms == 0, "at 0 meanwhile");
	event(last, MEDIA_PLAYER_BUFFERED, 10);
	event(last, MEDIA_PLAYER_BUFFERED, 20);
	event(last, MEDIA_PLAYER_PREPARED, 1234);
	check(readies > before && said(player, "3,20 1,0 "), "the last buffered percent, then prepared");
	check(media_player_service_duration(player, &ms) == MEDIA_PLAYER_OK && ms == 1234, "the duration");
	event(last, MEDIA_PLAYER_PREPARED, 9);
	check(said(player, ""), "one PREPARED per prepare");
	media_player_service_reset(player);
	check(last->closed, "a reset closes the slot's player");

	media_player_service_set_source(player);
	prepare_async(player);
	event(last, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN);
	event(last, MEDIA_PLAYER_PREPARED, 1);
	check(said(player, "100,1 ") && media_player_service_state(player) == MEDIA_PLAYER_STATE_ERROR, "a failed prepareAsync: the error, once");

	upcall_in_open = true;
	struct media_player *failed = last;
	check(media_player_service_set_source(player) == MEDIA_PLAYER_OK && failed->closed, "a new source after an error closes the old player");
	check(prepare_sync(player) == MEDIA_PLAYER_OK && media_player_service_state(player) == MEDIA_PLAYER_STATE_PREPARED,
	      "a prepare() whose end comes inside the open");
	check(said(player, "1,0 "), "its success is a message too");
	upcall_in_open = false;

	media_player_service_reset(player);
	media_player_service_set_source(player);
	uint64_t prepare, second;
	bool wants_source;
	media_player_service_prepare(player, false, &prepare, &wants_source);
	check(wants_source, "the source is asked for");
	check(media_player_service_open(player, prepare, NULL) && said(player, "100,1 "), "without one the prepare fails");
	media_player_service_reset(player);
	media_player_service_set_source(player);
	prepare_async(player);
	struct media_player *before_reset = last, *opened = last;
	media_player_service_reset(player);
	media_player_service_set_source(player);
	media_player_service_prepare(player, false, &prepare, &wants_source);
	media_player_service_reset(player);
	check(!media_player_service_open(player, prepare, &SOURCE) && last == opened, "a source that comes after a reset isn't opened");
	media_player_service_set_source(player);
	media_player_service_prepare(player, false, &second, &wants_source);
	event(before_reset, MEDIA_PLAYER_PREPARED, 1);
	check(media_player_service_state(player) == MEDIA_PLAYER_STATE_PREPARING && said(player, ""), "a late event of the player before a reset");
	check(!media_player_service_open(player, prepare, &SOURCE) && media_player_service_open(player, second, &SOURCE)
	          && !media_player_service_open(player, second, &SOURCE),
	      "each prepare takes its own source, once");
	struct media_player *late = last;
	media_player_service_hold(player);
	media_player_service_release(player);
	check(media_player_service_set_source(player) == MEDIA_PLAYER_OK && prepare_sync(player) == MEDIA_PLAYER_FAILED && last == late,
	      "a call that comes after the release opens nothing");
	media_player_service_drop(player);
	event(late, MEDIA_PLAYER_PREPARED, 1);
	check(late->closed, "a release while it prepares closes it; its late event finds nobody");
}

struct waiter {
	struct media_service_player *player;
	int status;
	atomic_bool done;
	pthread_t thread;
};

static void *wait_thread(void *arg)
{
	struct waiter *w = arg;
	w->status = prepare_sync(w->player);
	w->done = true;
	return NULL;
}

static void *end_thread(void *arg)
{
	media_player_service_app_end(arg);
	return NULL;
}

// a prepare() waiting on a thread of its own, the player held for it
static struct waiter *waiting(struct media_service_player *player)
{
	struct waiter *w = calloc(1, sizeof(*w));
	struct media_player *before = last;
	w->player = player;
	media_player_service_hold(player);
	media_player_service_set_source(player);
	pthread_create(&w->thread, NULL, wait_thread, w);
	for (int i = 0; i < 5000 && (last == before || media_player_service_state(player) != MEDIA_PLAYER_STATE_PREPARING); i++)
		sleep_ms(1);
	sleep_ms(20);
	check(!w->done, "a prepare() waits for the source");
	return w;
}

static bool returns(struct waiter *w, int status)
{
	for (int i = 0; i < 3000 && !w->done; i++)
		sleep_ms(1);
	if (!w->done)
		return false; // its thread, and what it holds, stay
	pthread_join(w->thread, NULL);
	bool ok = w->status == status;
	media_player_service_drop(w->player);
	free(w);
	return ok;
}

static void waiting_prepares(void)
{
	struct media_service_player *player = create(1);
	struct waiter *w = waiting(player);
	uint64_t prepare;
	bool wants_source;
	check(media_player_service_prepare(player, true, &prepare, &wants_source) == MEDIA_PLAYER_BUSY, "one prepare() at a time");
	int ms;
	check(media_player_service_position(player, &ms) == MEDIA_PLAYER_OK, "other calls don't wait for it");
	event(last, MEDIA_PLAYER_PREPARED, 5);
	check(returns(w, MEDIA_PLAYER_OK), "PREPARED ends it");
	media_player_service_reset(player);

	w = waiting(player);
	event(last, MEDIA_PLAYER_ERROR, -1010);
	check(returns(w, -1010) && said(player, "") && media_player_service_state(player) == MEDIA_PLAYER_STATE_ERROR,
	      "a failure is its status, not a message");

	w = waiting(player);
	media_player_service_reset(player);
	check(returns(w, MEDIA_PLAYER_FAILED) && last->closed, "a reset ends it");

	w = waiting(player);
	media_player_service_release(player);
	check(returns(w, MEDIA_PLAYER_FAILED) && last->closed, "so does a release");

	player = create(1);
	w = waiting(player);
	app_ended[1] = true;
	media_player_service_app_end(APP(1));
	check(returns(w, MEDIA_PLAYER_FAILED) && last->closed, "and the app's end");
	check(media_player_service_set_source(player) == MEDIA_PLAYER_OK && media_player_service_start(player) == MEDIA_PLAYER_OK
	          && prepare_sync(player) == MEDIA_PLAYER_FAILED && prepare_async(player) == MEDIA_PLAYER_OK
	          && media_player_service_seek(player, 1, 0) == MEDIA_PLAYER_OK,
	      "an ended app's player: calls do nothing");
	media_player_service_error(player, MEDIA_PLAYER_INVALID_OPERATION);
	check(said(player, "") && !create(1), "no messages, and no new player");
	media_player_service_release(player);

	// the end comes while another thread is in the slot's open
	player = create(2);
	media_player_service_hold(player);
	media_player_service_set_source(player);
	slow_open = true;
	w = calloc(1, sizeof(*w));
	w->player = player;
	pthread_create(&w->thread, NULL, wait_thread, w);
	while (!in_open)
		sleep_ms(1);
	app_ended[2] = true;
	pthread_t thread;
	pthread_create(&thread, NULL, end_thread, APP(2));
	sleep_ms(20);
	slow_open = false;
	pthread_join(thread, NULL);
	check(returns(w, MEDIA_PLAYER_FAILED) && last->closed, "an app's end during the open closes what it opened");
	media_player_service_release(player);
}

static void seeks(void)
{
	struct media_service_player *player = playing(0);
	last->position = 40;
	media_player_service_seek(player, 100, MEDIA_PLAYER_SEEK_CLOSEST);
	media_player_service_seek(player, 200, MEDIA_PLAYER_SEEK_CLOSEST);
	media_player_service_seek(player, 5000, MEDIA_PLAYER_SEEK_NEXT_SYNC);
	int ms;
	media_player_service_position(player, &ms);
	check(last->seeks == 1 && last->seek_ms == 100 && ms == 1000, "one seek at a time; the position is the last wanted, at most the duration");
	event(last, MEDIA_PLAYER_SEEKED, 0);
	check(said(player, "4,0 ") && last->seeks == 2 && last->seek_ms == 1000 && last->seek_mode == MEDIA_PLAYER_SEEK_NEXT_SYNC,
	      "then the last one wanted, and an event for the first");
	event(last, MEDIA_PLAYER_SEEKED, 0);
	media_player_service_position(player, &ms);
	check(said(player, "4,0 ") && last->seeks == 2 && ms == 40, "and one for it; the position is the slot's again");
	event(last, MEDIA_PLAYER_SEEKED, 0);
	check(said(player, ""), "a SEEKED nobody asked for");
	media_player_service_seek(player, -5, MEDIA_PLAYER_SEEK_CLOSEST);
	check(last->seek_ms == 0, "a negative place is the start");

	// that seek crosses the end
	int starts = last->starts;
	event(last, MEDIA_PLAYER_COMPLETED, 0);
	check(said(player, "") && media_player_service_playing(player), "an end from before a seek doesn't count");
	event(last, MEDIA_PLAYER_SEEKED, 0);
	check(said(player, "4,0 ") && last->starts == starts + 1, "it plays on from the seek's place");

	media_player_service_seek(player, 300, MEDIA_PLAYER_SEEK_CLOSEST);
	int before = last->seeks;
	media_player_service_stop(player);
	check(prepare_async(player) == MEDIA_PLAYER_OK && last->seeks == before, "a prepare after a stop waits for the seek under way");
	event(last, MEDIA_PLAYER_SEEKED, 0);
	check(said(player, "") && last->seeks == before + 1 && last->seek_ms == 0, "then goes back to the start");
	event(last, MEDIA_PLAYER_SEEKED, 0);
	check(said(player, "1,0 ") && media_player_service_state(player) == MEDIA_PLAYER_STATE_PREPARED, "and is prepared there");
	media_player_service_stop(player);
	check(prepare_async(player) == MEDIA_PLAYER_OK && last->seeks == before + 2, "with none under way at once");
	event(last, MEDIA_PLAYER_SEEKED, 0);
	check(said(player, "1,0 "), "prepared again");
	check(media_player_service_seek(player, 10, MEDIA_PLAYER_SEEK_CLOSEST) == MEDIA_PLAYER_OK && last->seek_ms == 10, "seeks go on after it");
	media_player_service_release(player);

	player = create(0);
	media_player_service_set_source(player);
	prepare_async(player);
	event(last, MEDIA_PLAYER_PREPARED, -1);
	check(media_player_service_duration(player, &ms) == MEDIA_PLAYER_OK && ms == -1
	          && media_player_service_seek(player, 1, MEDIA_PLAYER_SEEK_CLOSEST) == MEDIA_PLAYER_FAILED,
	      "a stream with no duration takes no seek");
	media_player_service_release(player);
}

static void ends(void)
{
	struct media_service_player *player = playing(0);
	event(last, MEDIA_PLAYER_COMPLETED, 0);
	check(said(player, "2,0 ") && !media_player_service_playing(player), "the end");
	media_player_service_start(player);
	check(last->starts == 2, "a start after it");
	media_player_service_set_looping(player, true);
	check(last->loop, "looping");
	event(last, MEDIA_PLAYER_COMPLETED, 0);
	check(said(player, "") && last->starts == 3 && media_player_service_playing(player), "an end that crossed the setLooping plays on");
	event(last, MEDIA_PLAYER_COMPLETED, 0);
	media_player_service_pause(player);
	check(said(player, "") && last->starts == 3 && !last->playing, "unless a pause came first");
	media_player_service_start(player);
	media_player_service_set_looping(player, false);
	media_player_service_stop(player);
	event(last, MEDIA_PLAYER_COMPLETED, 0);
	check(said(player, "") && media_player_service_state(player) == MEDIA_PLAYER_STATE_STOPPED, "an end that crossed a stop doesn't count");
	media_player_service_release(player);

	player = playing(0);
	media_player_service_pause(player);
	event(last, MEDIA_PLAYER_COMPLETED, 0);
	check(said(player, "2,0 ") && media_player_service_state(player) == MEDIA_PLAYER_STATE_COMPLETE, "one that crossed a pause does");
	media_player_service_release(player);

	player = playing(0);
	media_player_service_error(player, MEDIA_PLAYER_INVALID_OPERATION);
	check(said(player, "100,-38 ") && media_player_service_state(player) == MEDIA_PLAYER_STATE_ERROR && media_player_service_playing(player),
	      "an app's wrong call: the error state, and the sound goes on");
	event(last, MEDIA_PLAYER_COMPLETED, 0);
	check(said(player, "2,0 ") && media_player_service_state(player) == MEDIA_PLAYER_STATE_COMPLETE, "to its end");
	event(last, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN);
	event(last, MEDIA_PLAYER_BUFFERED, 1);
	check(said(player, "100,1 "), "nothing comes after the slot's error");
	media_player_service_release(player);

	player = create(0);
	media_player_service_set_source(player);
	prepare_async(player);
	media_player_service_error(player, MEDIA_PLAYER_INVALID_OPERATION);
	event(last, MEDIA_PLAYER_PREPARED, 10);
	check(said(player, "100,-38 1,0 ") && media_player_service_start(player) == MEDIA_PLAYER_OK, "a wrong call while preparing: prepared all the same");
	media_player_service_reset(player);
	check(said(player, ""), "a reset drops the messages");
	media_player_service_release(player);
	player = create(0);
	media_player_service_error(player, MEDIA_PLAYER_INVALID_OPERATION);
	check(said(player, "100,-38 "), "an idle player's error reaches the app");
	media_player_service_release(player);
}

static void next_players(void)
{
	struct media_service_player *first = playing(0);
	struct media_player *first_backend = last;
	struct media_service_player *second = in_state(4);
	struct media_player *second_backend = last;
	check(media_player_service_set_next(first, second) == MEDIA_PLAYER_OK, "a prepared next player");
	media_player_service_set_looping(first, true);
	event(first_backend, MEDIA_PLAYER_COMPLETED, 0);
	check(said(first, "") && second_backend->starts == 0, "a looping player's end starts none");
	media_player_service_set_looping(first, false);
	event(first_backend, MEDIA_PLAYER_COMPLETED, 0);
	check(said(first, "2,0 ") && second_backend->starts == 1 && media_player_service_playing(second), "the end starts it");
	check(said(second, "200,2 "), "which hears MEDIA_INFO_STARTED_AS_NEXT");
	check(media_player_service_pause(second) == MEDIA_PLAYER_OK, "and can pause");

	media_player_service_start(first);
	media_player_service_stop(second);
	event(first_backend, MEDIA_PLAYER_COMPLETED, 0);
	check(said(first, "2,0 ") && said(second, "100,1 "), "a next player that stopped meanwhile gets an error");
	media_player_service_start(first);
	event(first_backend, MEDIA_PLAYER_COMPLETED, 0);
	media_player_service_reset(second);
	check(said(first, "2,0 ") && said(second, "") && media_player_service_state(second) == MEDIA_PLAYER_STATE_IDLE, "one that was reset doesn't");
	media_player_service_set_source(second);
	prepare_async(second);
	second_backend = last;
	event(second_backend, MEDIA_PLAYER_PREPARED, 1000);
	check(media_player_service_set_next(first, second) == MEDIA_PLAYER_OK, "next again");
	media_player_service_stop(second);
	prepare_async(second);
	event(second_backend, MEDIA_PLAYER_SEEKED, 0);
	messages(second);
	media_player_service_release(second);
	media_player_service_start(first);
	event(first_backend, MEDIA_PLAYER_COMPLETED, 0);
	check(said(first, "2,0 ") && second_backend->starts == 0, "a released one is no longer next");
	media_player_service_release(first);
}

static void gain_and_speed(void)
{
	struct media_service_player *player = create(3);
	ducks[3] = 0.5f;
	media_player_service_volume(player, 0.5f, 3);
	media_player_service_set_looping(player, true);
	media_player_service_set_source(player);
	media_player_service_set_speed(player, 2, 1);
	prepare_async(player);
	check(last->left == 0.25f && last->right == 0.5f && last->loop && last->speed == 2, "what was set before the open: gain times duck, loop, speed");
	event(last, MEDIA_PLAYER_PREPARED, 100);
	check(last->starts == 0, "a speed from before the prepare starts nothing");
	struct media_player *other = last;
	struct media_service_player *spared = playing(4);
	int gains = last->left == 1;
	ducks[3] = 1;
	ducks[4] = 0.1f;
	media_player_service_app_duck(APP(3));
	check(other->left == 0.5f && other->right == 1 && gains && last->left == 1, "one app's duck changes its players only");
	media_player_service_release(spared);
	media_player_service_reset(player);
	media_player_service_set_source(player);
	prepare_async(player);
	check(last->left == 0.5f && last->right == 1 && !last->loop && last->speed == 1, "a reset keeps the volume, not loop or speed");
	event(last, MEDIA_PLAYER_PREPARED, 100);

	check(media_player_service_set_speed(player, 2.5f, 1) == MEDIA_PLAYER_BAD_VALUE && media_player_service_set_speed(player, 0.4f, 1) == MEDIA_PLAYER_BAD_VALUE
	          && media_player_service_set_speed(player, 1, 2) == MEDIA_PLAYER_BAD_VALUE && media_player_service_set_speed(player, -1, 1) == MEDIA_PLAYER_BAD_VALUE,
	      "speeds and pitches nothing plays");
	refuse_speed = true;
	check(media_player_service_set_speed(player, 1.5f, 1) == MEDIA_PLAYER_BAD_VALUE && last->starts == 0, "one the source doesn't play");
	refuse_speed = false;
	float speed;
	check(media_player_service_set_speed(player, 1.5f, 1) == MEDIA_PLAYER_OK && last->starts == 1 && last->speed == 1.5f
	          && media_player_service_speed(player, &speed) == MEDIA_PLAYER_OK && speed == 1.5f,
	      "a speed starts a prepared player");
	media_player_service_set_speed(player, 0, 1);
	check(!last->playing && media_player_service_speed(player, &speed) == MEDIA_PLAYER_OK && speed == 0, "speed 0 pauses it");
	media_player_service_start(player);
	media_player_service_speed(player, &speed);
	check(last->playing && speed == 1.5f, "a start brings its speed back");
	media_player_service_release(player);

	refuse_speed = true;
	player = create(3);
	media_player_service_set_source(player);
	media_player_service_set_speed(player, 2, 1);
	prepare_async(player);
	refuse_speed = false;
	event(last, MEDIA_PLAYER_PREPARED, 100);
	media_player_service_speed(player, &speed);
	check(speed == 1, "a speed from before the prepare that the source refuses: 1");
	media_player_service_release(player);

	player = create(3);
	media_player_service_set_source(player);
	media_player_service_set_speed(player, 1.5f, 1);
	prepare_async(player);
	media_player_service_speed(player, &speed);
	check(speed == 1.5f, "a speed from before the prepare");
	atl_upcall_media_player(last->token, MEDIA_PLAYER_PREPARED, -1, 1);
	media_player_service_speed(player, &speed);
	check(speed == 1, "that the source turns out not to play: 1");
	media_player_service_release(player);

	player = create(3);
	media_player_service_set_source(player);
	prepare_async(player);
	prepared_in_speed = true;
	media_player_service_set_speed(player, 1.5f, 1);
	prepared_in_speed = false;
	media_player_service_speed(player, &speed);
	check(speed == 1, "that comes as the source turns out not to play it: 1");
	media_player_service_release(player);
}

static atomic_bool racing;

static void *event_thread(void *arg)
{
	while (racing) {
		struct media_player *player = last;
		event(player, MEDIA_PLAYER_SEEKED, 0);
		event(player, MEDIA_PLAYER_COMPLETED, 0);
		event(player, MEDIA_PLAYER_BUFFERED, 1);
	}
	return NULL;
}

static void *pump_thread(void *arg)
{
	while (racing)
		messages(arg);
	return NULL;
}

static void events_race_calls(void)
{
	struct media_service_player *player = playing(5);
	media_player_service_hold(player);
	racing = true;
	pthread_t events, pump;
	pthread_create(&events, NULL, event_thread, NULL);
	pthread_create(&pump, NULL, pump_thread, player);
	for (int i = 0; i < 2000; i++) {
		media_player_service_start(player);
		media_player_service_seek(player, i % 1000, MEDIA_PLAYER_SEEK_CLOSEST);
		media_player_service_pause(player);
		if (i % 100 == 0) {
			media_player_service_stop(player);
			prepare_async(player);
		}
	}
	media_player_service_release(player);
	int before = readies;
	sleep_ms(20);
	check(readies == before, "no ready after the release");
	racing = false;
	pthread_join(events, NULL);
	pthread_join(pump, NULL);
	check(last->closed, "the release closed it");
	media_player_service_drop(player);
}

// the fake's players stay allocated on purpose
const char *__asan_default_options(void)
{
	return "detect_leaks=0";
}

int main(void)
{
	alarm(60);
	every_call_in_every_state();
	preparing();
	waiting_prepares();
	seeks();
	ends();
	next_players();
	gain_and_speed();
	events_race_calls();
	check(overlaps == 0, "no two calls on one player at once");
	check(after_close == 0, "no call on a closed player");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
