/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from frameworks/av
 * media/libmedia/mediaplayer.cpp, media/libmediaplayerservice/MediaPlayerService.cpp and
 * media/libmediaplayerservice/nuplayer/NuPlayerDriver.cpp at android-16.0.0_r4,
 * Apache License 2.0; see doc/AOSP.md.
 */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>

#include "media_hooks.h"
#include "media_player_service.h"
#include "media_service.h"
#include "upcall.h"

#define STATE(name) MEDIA_PLAYER_STATE_##name

struct queued {
	struct queued *next;
	struct media_player_message message;
};

enum seeking {
	SEEK_NONE,
	SEEK_APP,    // its SEEKED is the app's
	SEEK_REWIND, // a prepare after a stop: its SEEKED is the prepare's end
	SEEK_STALE,  // the app's from before a stop: its SEEKED is nobody's
};

struct media_service_player {
	struct atl_app *app;
	// one backend call at a time, and the state changes that lead to one; before lock, which no
	// backend call is made under
	pthread_mutex_t calls;
	struct media_player *backend; // under calls; NULL while none is open

	// under lock, as the rest
	struct media_service_player *next_listed;
	bool listed; // until the release or the app's end
	bool ended;  // released, or its app ended: calls do nothing
	int refs;
	void (*ready)(void *data);
	void *data;
	pthread_cond_t prepare_ended;
	enum media_player_state state;
	bool attached;    // a source was set: AOSP's mPlayer
	uint64_t token;   // the open backend's; 0: its events are dropped
	uint64_t prepare; // the last prepare's id; 0 after a detach
	bool wants_source, preparing;
	bool sync; // a prepare() waits
	int sync_status;
	int duration;
	bool playing; // the backend's, also in the error state after a wrong call
	bool loop;
	float left, right, speed;
	int want, issued; // the app's last seek and the one under way, -1: none
	enum media_player_seek_mode want_mode, issued_mode;
	enum seeking seeking;
	bool rewind;       // the prepare's rewind waits for a stale seek's end
	bool ended_seeking; // the end came before a seek under way: the backend holds at the seek's place
	bool restart;      // the pump starts the backend again
	struct media_service_player *next; // setNextMediaPlayer's
	struct queued *first, *last;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // only ready's own comes after it
static struct media_service_player *players;
static uint64_t last_id;

// under lock
static void push(struct media_service_player *player, enum media_player_message_what what, int arg1, int arg2)
{
	if (!player->listed)
		return;
	struct media_player_message message = {what, arg1, arg2};
	if (what == MEDIA_PLAYER_MSG_BUFFERING && player->last && player->last->message.what == what) {
		player->last->message = message;
	} else {
		struct queued *queued = malloc(sizeof(*queued));
		if (!queued)
			abort();
		*queued = (struct queued){NULL, message};
		if (player->last)
			player->last->next = queued;
		else
			player->first = queued;
		player->last = queued;
	}
	player->ready(player->data);
}

// under lock
static void clear_messages(struct media_service_player *player)
{
	while (player->first) {
		struct queued *queued = player->first;
		player->first = queued->next;
		free(queued);
	}
	player->last = NULL;
}

// under lock: a waiting prepare() returns status; false: none waits
static bool end_sync(struct media_service_player *player, int status)
{
	if (!player->sync)
		return false;
	player->sync = false;
	player->sync_status = status;
	pthread_cond_broadcast(&player->prepare_ended);
	return true;
}

// under lock: nothing of the open source counts any more; its backend is the caller's to close
static void detach(struct media_service_player *player)
{
	end_sync(player, MEDIA_PLAYER_FAILED);
	player->attached = false;
	player->token = player->prepare = 0;
	player->wants_source = player->preparing = false;
	player->duration = -1;
	player->playing = false;
	player->speed = 1;
	player->want = player->issued = -1;
	player->seeking = SEEK_NONE;
	player->rewind = player->ended_seeking = player->restart = false;
	player->next = NULL;
	for (struct media_service_player *other = players; other; other = other->next_listed) {
		if (other->next == player)
			other->next = NULL;
	}
}

// under calls, not lock
static void close_backend(struct media_service_player *player)
{
	struct media_player *backend = player->backend;
	player->backend = NULL;
	if (backend)
		atl_media_player_close(backend);
}

// under lock
static void unlist(struct media_service_player *player)
{
	if (!player->listed)
		return;
	for (struct media_service_player **at = &players; *at; at = &(*at)->next_listed) {
		if (*at == player) {
			*at = player->next_listed;
			break;
		}
	}
	player->listed = false;
}

struct media_service_player *media_player_service_create(struct atl_app *app, void (*ready)(void *data), void *data)
{
	struct media_service_player *player = calloc(1, sizeof(*player));
	if (!player)
		abort();
	*player = (struct media_service_player){.app = app, .refs = 1, .ready = ready, .data = data, .state = STATE(IDLE),
	                                        .duration = -1, .left = 1, .right = 1, .speed = 1, .want = -1, .issued = -1};
	pthread_mutex_init(&player->calls, NULL);
	pthread_cond_init(&player->prepare_ended, NULL);
	pthread_mutex_lock(&lock);
	player->next_listed = players;
	players = player;
	player->listed = true;
	pthread_mutex_unlock(&lock);
	// once listed: an app's end marks the app, then takes the list
	if (media_service_app_ended(app)) {
		media_player_service_release(player);
		return NULL;
	}
	return player;
}

void media_player_service_hold(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	player->refs++;
	pthread_mutex_unlock(&lock);
}

void media_player_service_drop(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	bool gone = --player->refs == 0;
	pthread_mutex_unlock(&lock);
	if (!gone)
		return;
	pthread_mutex_destroy(&player->calls);
	pthread_cond_destroy(&player->prepare_ended);
	free(player);
}

// the player ends for good, for its release or its app's end
static void end(struct media_service_player *player)
{
	// before calls: a call that waits in the backend must not keep the prepare() waiting
	pthread_mutex_lock(&lock);
	unlist(player);
	detach(player);
	clear_messages(player);
	player->state = STATE(IDLE);
	player->ended = true;
	pthread_mutex_unlock(&lock);
	pthread_mutex_lock(&player->calls);
	close_backend(player);
	pthread_mutex_unlock(&player->calls);
}

void media_player_service_release(struct media_service_player *player)
{
	end(player);
	media_player_service_drop(player);
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_set_source(struct media_service_player *player)
{
	int status = MEDIA_PLAYER_OK;
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	bool attach = false;
	if (!player->ended) {
		attach = player->state == STATE(IDLE) || player->state == STATE(ERROR);
		if (attach) {
			detach(player);
			player->attached = true;
			player->state = STATE(INITIALIZED);
		} else {
			status = MEDIA_PLAYER_INVALID_OPERATION;
		}
	}
	pthread_mutex_unlock(&lock);
	if (attach)
		close_backend(player);
	pthread_mutex_unlock(&player->calls);
	return status;
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_prepare(struct media_service_player *player, bool sync, uint64_t *prepare, bool *wants_source)
{
	*prepare = 0;
	*wants_source = false;
	bool rewind = false;
	int status = MEDIA_PLAYER_OK;
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	if (player->ended) {
		// *prepare 0: a wait fails at once
	} else if (sync && player->sync) {
		status = MEDIA_PLAYER_BUSY;
	} else if (!(player->state & (STATE(INITIALIZED) | STATE(STOPPED)))) {
		status = MEDIA_PLAYER_INVALID_OPERATION;
	} else {
		*prepare = player->prepare = ++last_id;
		*wants_source = player->wants_source = player->state == STATE(INITIALIZED);
		player->sync = sync;
		player->preparing = true;
		player->state = STATE(PREPARING);
		if (!*wants_source) {
			rewind = player->seeking == SEEK_NONE;
			player->rewind = !rewind;
			if (rewind)
				player->seeking = SEEK_REWIND;
		}
	}
	pthread_mutex_unlock(&lock);
	if (rewind)
		atl_media_player_seek(player->backend, 0, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC);
	pthread_mutex_unlock(&player->calls);
	return status;
}

// under calls, not lock
static void apply_gain(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	float left = player->left, right = player->right;
	pthread_mutex_unlock(&lock);
	float duck = media_service_app_duck_factor(player->app);
	if (player->backend)
		atl_media_player_gain(player->backend, left * duck, right * duck);
}

// under lock
static void fail(struct media_service_player *player, int what, int extra)
{
	player->state = STATE(ERROR);
	if (!end_sync(player, what))
		push(player, MEDIA_PLAYER_MSG_ERROR, what, extra);
}

bool media_player_service_open(struct media_service_player *player, uint64_t prepare, const struct media_player_source *source)
{
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	bool wanted = prepare && player->prepare == prepare && player->wants_source;
	if (wanted) {
		player->wants_source = false;
		if (source) {
			player->token = prepare;
		} else {
			player->preparing = false;
			fail(player, MEDIA_PLAYER_ERROR_UNKNOWN, MEDIA_PLAYER_ERROR_IO);
		}
	}
	pthread_mutex_unlock(&lock);
	if (wanted && source) {
		player->backend = atl_media_player_open(prepare, source);
		pthread_mutex_lock(&lock);
		bool loop = player->loop;
		float speed = player->speed;
		pthread_mutex_unlock(&lock);
		if (loop)
			atl_media_player_loop(player->backend, true);
		if (speed != 1 && !atl_media_player_speed(player->backend, speed)) {
			fprintf(stderr, "media: a source plays at speed 1, not at the %g set before its prepare\n", speed);
			pthread_mutex_lock(&lock);
			player->speed = 1;
			pthread_mutex_unlock(&lock);
		}
		apply_gain(player);
	}
	pthread_mutex_unlock(&player->calls);
	return wanted;
}

int media_player_service_wait(struct media_service_player *player, uint64_t prepare)
{
	pthread_mutex_lock(&lock);
	while (prepare && player->prepare == prepare && player->sync)
		pthread_cond_wait(&player->prepare_ended, &lock);
	int status = prepare && player->prepare == prepare ? player->sync_status : MEDIA_PLAYER_FAILED;
	pthread_mutex_unlock(&lock);
	return status;
}

/* Copyright (C) 2006 The Android Open Source Project */
// under calls, not lock
static int start(struct media_service_player *player)
{
	int status = MEDIA_PLAYER_OK;
	bool started = false;
	pthread_mutex_lock(&lock);
	if (player->ended || player->state == STATE(STARTED)) {
		// nothing to do
	} else if (player->state & (STATE(PREPARED) | STATE(PAUSED) | STATE(COMPLETE))) {
		started = player->playing = true;
		player->state = STATE(STARTED);
	} else {
		status = MEDIA_PLAYER_INVALID_OPERATION;
	}
	pthread_mutex_unlock(&lock);
	if (started)
		atl_media_player_start(player->backend);
	return status;
}

int media_player_service_start(struct media_service_player *player)
{
	pthread_mutex_lock(&player->calls);
	int status = start(player);
	pthread_mutex_unlock(&player->calls);
	return status;
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_stop(struct media_service_player *player)
{
	int status = MEDIA_PLAYER_OK;
	bool stopped = false;
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	if (player->ended || player->state == STATE(STOPPED)) {
		// nothing to do
	} else if (player->state & (STATE(STARTED) | STATE(PREPARED) | STATE(PAUSED) | STATE(COMPLETE))) {
		stopped = true;
		player->state = STATE(STOPPED);
		player->playing = player->ended_seeking = player->restart = false;
		player->want = player->issued = -1;
		if (player->seeking == SEEK_APP)
			player->seeking = SEEK_STALE;
	} else {
		status = MEDIA_PLAYER_INVALID_OPERATION;
	}
	pthread_mutex_unlock(&lock);
	if (stopped)
		atl_media_player_pause(player->backend);
	pthread_mutex_unlock(&player->calls);
	return status;
}

// under calls and lock: a started player pauses; the backend call is the caller's
static void set_paused(struct media_service_player *player)
{
	player->state = STATE(PAUSED);
	player->playing = player->restart = false;
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_pause(struct media_service_player *player)
{
	int status = MEDIA_PLAYER_OK;
	bool paused = false;
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	if (player->ended || player->state & (STATE(PAUSED) | STATE(COMPLETE))) {
		// nothing to do
	} else if (player->state == STATE(STARTED)) {
		paused = true;
		set_paused(player);
	} else {
		status = MEDIA_PLAYER_INVALID_OPERATION;
	}
	pthread_mutex_unlock(&lock);
	if (paused)
		atl_media_player_pause(player->backend);
	pthread_mutex_unlock(&player->calls);
	return status;
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_seek(struct media_service_player *player, int ms, enum media_player_seek_mode mode)
{
	int status = MEDIA_PLAYER_OK;
	bool issue = false;
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	if (player->ended) {
		// nothing to do
	} else if (!(player->state & (STATE(STARTED) | STATE(PREPARED) | STATE(PAUSED) | STATE(COMPLETE)))) {
		status = MEDIA_PLAYER_INVALID_OPERATION;
	} else if (player->duration < 0) {
		status = MEDIA_PLAYER_FAILED;
	} else {
		ms = ms < 0 ? 0 : ms > player->duration ? player->duration : ms;
		player->want = ms;
		player->want_mode = mode;
		// one under way: the pump goes on to the last wanted place at its SEEKED
		issue = player->issued < 0;
		if (issue) {
			player->issued = ms;
			player->issued_mode = mode;
			player->seeking = SEEK_APP;
		}
	}
	pthread_mutex_unlock(&lock);
	if (issue)
		atl_media_player_seek(player->backend, ms, mode);
	pthread_mutex_unlock(&player->calls);
	return status;
}

int media_player_service_reset(struct media_service_player *player)
{
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	detach(player);
	clear_messages(player);
	player->loop = false;
	player->state = STATE(IDLE);
	pthread_mutex_unlock(&lock);
	close_backend(player);
	pthread_mutex_unlock(&player->calls);
	return MEDIA_PLAYER_OK;
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_set_speed(struct media_service_player *player, float speed, float pitch)
{
	if (!(speed >= 0 && pitch >= 0))
		return MEDIA_PLAYER_BAD_VALUE;
	int status = MEDIA_PLAYER_OK;
	bool paused = false;
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	enum media_player_state state = player->state;
	bool ended = player->ended;
	if (!ended) {
		if (!player->attached || state == STATE(STOPPED)) {
			status = MEDIA_PLAYER_INVALID_OPERATION;
		} else if (pitch != 1 || (speed != 0 && (speed < MEDIA_PLAYER_MIN_SPEED || speed > MEDIA_PLAYER_MAX_SPEED))) {
			status = MEDIA_PLAYER_BAD_VALUE;
		} else if (speed == 0 && state == STATE(STARTED)) {
			paused = true;
			set_paused(player);
		}
	}
	pthread_mutex_unlock(&lock);
	if (paused)
		atl_media_player_pause(player->backend);
	if (!ended && status == MEDIA_PLAYER_OK && speed != 0) {
		pthread_mutex_lock(&lock);
		float before = player->speed;
		player->speed = speed; // first: a prepare that ends meanwhile may set it to 1
		pthread_mutex_unlock(&lock);
		if (player->backend && !atl_media_player_speed(player->backend, speed)) {
			status = MEDIA_PLAYER_BAD_VALUE;
			pthread_mutex_lock(&lock);
			if (player->speed == speed)
				player->speed = before;
			pthread_mutex_unlock(&lock);
		} else {
			pthread_mutex_lock(&lock);
			state = player->state;
			pthread_mutex_unlock(&lock);
			if (state & (STATE(PREPARED) | STATE(PAUSED) | STATE(COMPLETE)))
				status = start(player);
		}
	}
	pthread_mutex_unlock(&player->calls);
	return status;
}

int media_player_service_speed(struct media_service_player *player, float *speed)
{
	pthread_mutex_lock(&lock);
	bool holds = player->state & (STATE(PAUSED) | STATE(STOPPED) | STATE(COMPLETE));
	*speed = holds ? 0 : player->speed;
	int status = player->attached || player->ended ? MEDIA_PLAYER_OK : MEDIA_PLAYER_INVALID_OPERATION;
	pthread_mutex_unlock(&lock);
	return status;
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_position(struct media_service_player *player, int *ms)
{
	*ms = 0;
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	int status = player->attached || player->ended ? MEDIA_PLAYER_OK : MEDIA_PLAYER_INVALID_OPERATION;
	int want = player->want;
	pthread_mutex_unlock(&lock);
	if (want >= 0)
		*ms = want;
	else if (player->backend)
		*ms = atl_media_player_position(player->backend);
	pthread_mutex_unlock(&player->calls);
	return status;
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_duration(struct media_service_player *player, int *ms)
{
	pthread_mutex_lock(&lock);
	bool known = player->state & (STATE(PREPARED) | STATE(STARTED) | STATE(PAUSED) | STATE(STOPPED) | STATE(COMPLETE));
	*ms = known ? player->duration : 0;
	int status = known || player->ended ? MEDIA_PLAYER_OK : MEDIA_PLAYER_INVALID_OPERATION;
	pthread_mutex_unlock(&lock);
	return status;
}

/* Copyright (C) 2006 The Android Open Source Project */
int media_player_service_set_next(struct media_service_player *player, struct media_service_player *next)
{
	int status = MEDIA_PLAYER_OK;
	pthread_mutex_lock(&lock);
	if (player->ended)
		;
	else if (!player->attached)
		status = MEDIA_PLAYER_NO_INIT;
	else if (next && !(next->state & (STATE(PREPARED) | STATE(PAUSED) | STATE(COMPLETE))))
		status = MEDIA_PLAYER_INVALID_OPERATION;
	else
		player->next = next;
	pthread_mutex_unlock(&lock);
	return status;
}

void media_player_service_set_looping(struct media_service_player *player, bool loop)
{
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	player->loop = loop;
	pthread_mutex_unlock(&lock);
	if (player->backend)
		atl_media_player_loop(player->backend, loop);
	pthread_mutex_unlock(&player->calls);
}

bool media_player_service_looping(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	bool loop = player->attached && player->loop;
	pthread_mutex_unlock(&lock);
	return loop;
}

static float clamp_gain(float gain)
{
	return !(gain > 0) ? 0 : gain > 1 ? 1 : gain;
}

void media_player_service_volume(struct media_service_player *player, float left, float right)
{
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	player->left = clamp_gain(left);
	player->right = clamp_gain(right);
	pthread_mutex_unlock(&lock);
	apply_gain(player);
	pthread_mutex_unlock(&player->calls);
}

bool media_player_service_playing(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	bool playing = player->playing;
	pthread_mutex_unlock(&lock);
	return playing;
}

enum media_player_state media_player_service_state(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	enum media_player_state state = player->state;
	pthread_mutex_unlock(&lock);
	return state;
}

void media_player_service_error(struct media_service_player *player, int what)
{
	pthread_mutex_lock(&lock);
	if (player->listed)
		fail(player, what, 0);
	pthread_mutex_unlock(&lock);
}

// under lock
static void prepared(struct media_service_player *player)
{
	player->preparing = false;
	player->state = STATE(PREPARED);
	end_sync(player, MEDIA_PLAYER_OK);
	push(player, MEDIA_PLAYER_MSG_PREPARED, 0, 0);
}

// under lock
static void seeked(struct media_service_player *player)
{
	enum seeking ended = player->seeking;
	player->seeking = SEEK_NONE;
	if (player->rewind) {
		player->ready(player->data);
	} else if (ended == SEEK_REWIND) {
		prepared(player);
	} else if (ended == SEEK_APP) {
		// otherwise the pump goes on to the queued seek
		if (player->want == player->issued && player->want_mode == player->issued_mode) {
			player->want = player->issued = -1;
			player->restart = player->ended_seeking && player->playing;
			player->ended_seeking = false;
		}
		push(player, MEDIA_PLAYER_MSG_SEEK_COMPLETE, 0, 0);
	}
}

// under lock
static void completed(struct media_service_player *player)
{
	if (!(player->state & (STATE(STARTED) | STATE(PAUSED))) && player->state != STATE(ERROR))
		return; // it crossed a stop
	if (player->want >= 0) {
		player->ended_seeking = true;
	} else if (player->loop) {
		// it crossed the setLooping
		player->restart = player->playing;
		player->ready(player->data);
	} else {
		player->playing = false;
		player->state = STATE(COMPLETE);
		push(player, MEDIA_PLAYER_MSG_COMPLETE, 0, 0);
	}
}

/* Copyright (C) 2006 The Android Open Source Project */
void atl_upcall_media_player(uint64_t token, enum media_player_event event, int a, int b)
{
	pthread_mutex_lock(&lock);
	struct media_service_player *player = players;
	while (player && player->token != token)
		player = player->next_listed;
	if (player) {
		switch (event) {
		case MEDIA_PLAYER_PREPARED:
			if (player->preparing) {
				player->duration = a;
				if (b)
					player->speed = 1;
				prepared(player);
			}
			break;
		case MEDIA_PLAYER_SEEKED:
			seeked(player);
			break;
		case MEDIA_PLAYER_COMPLETED:
			completed(player);
			break;
		case MEDIA_PLAYER_BUFFERED:
			push(player, MEDIA_PLAYER_MSG_BUFFERING, a, 0);
			break;
		case MEDIA_PLAYER_ERROR:
			player->token = 0;
			player->preparing = player->playing = player->restart = false;
			player->rewind = player->ended_seeking = false;
			player->want = player->issued = -1;
			player->seeking = SEEK_NONE;
			fail(player, a, b);
			break;
		}
	}
	pthread_mutex_unlock(&lock);
}

static void start_as_next(struct media_service_player *player)
{
	pthread_mutex_lock(&player->calls);
	int status = start(player);
	pthread_mutex_lock(&lock);
	if (status == MEDIA_PLAYER_OK)
		push(player, MEDIA_PLAYER_MSG_INFO, MEDIA_PLAYER_INFO_STARTED_AS_NEXT, 0);
	else if (player->attached) // else reset or released meanwhile
		fail(player, MEDIA_PLAYER_ERROR_UNKNOWN, 0);
	pthread_mutex_unlock(&lock);
	pthread_mutex_unlock(&player->calls);
}

bool media_player_service_next(struct media_service_player *player, struct media_player_message *message)
{
	pthread_mutex_lock(&player->calls);
	pthread_mutex_lock(&lock);
	int seek = -1;
	enum media_player_seek_mode mode = MEDIA_PLAYER_SEEK_PREVIOUS_SYNC;
	if (player->seeking == SEEK_NONE && player->rewind) {
		player->rewind = false;
		player->seeking = SEEK_REWIND;
		seek = 0;
	} else if (player->seeking == SEEK_NONE && player->want >= 0) {
		seek = player->issued = player->want;
		mode = player->issued_mode = player->want_mode;
		player->seeking = SEEK_APP;
	}
	bool restart = player->restart;
	player->restart = false;
	pthread_mutex_unlock(&lock);
	if (seek >= 0)
		atl_media_player_seek(player->backend, seek, mode);
	if (restart)
		atl_media_player_start(player->backend);
	pthread_mutex_unlock(&player->calls);

	struct media_service_player *next = NULL;
	pthread_mutex_lock(&lock);
	struct queued *queued = player->first;
	if (queued) {
		player->first = queued->next;
		if (!player->first)
			player->last = NULL;
		if (queued->message.what == MEDIA_PLAYER_MSG_COMPLETE && player->next) {
			next = player->next;
			next->refs++;
		}
	}
	pthread_mutex_unlock(&lock);
	if (!queued)
		return false;
	*message = queued->message;
	free(queued);
	if (next) {
		start_as_next(next);
		media_player_service_drop(next);
	}
	return true;
}

// app's players, then NULL, each held
static struct media_service_player **take_players(struct atl_app *app)
{
	int n = 0;
	struct media_service_player **taken = NULL;
	pthread_mutex_lock(&lock);
	for (struct media_service_player *player = players; player; player = player->next_listed)
		n += player->app == app;
	taken = calloc(n + 1, sizeof(struct media_service_player *));
	if (!taken)
		abort();
	n = 0;
	for (struct media_service_player *player = players; player; player = player->next_listed) {
		if (player->app == app) {
			player->refs++;
			taken[n++] = player;
		}
	}
	pthread_mutex_unlock(&lock);
	return taken;
}

void media_player_service_app_duck(struct atl_app *app)
{
	struct media_service_player **taken = take_players(app);
	for (int i = 0; taken[i]; i++) {
		pthread_mutex_lock(&taken[i]->calls);
		apply_gain(taken[i]);
		pthread_mutex_unlock(&taken[i]->calls);
		media_player_service_drop(taken[i]);
	}
	free(taken);
}

void media_player_service_app_end(struct atl_app *app)
{
	struct media_service_player **taken = take_players(app);
	for (int i = 0; taken[i]; i++) {
		end(taken[i]);
		media_player_service_drop(taken[i]);
	}
	free(taken);
}
