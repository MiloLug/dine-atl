/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/* Portions Copyright (C) 2006, 2008 and 2010 The Android Open Source Project, from frameworks/av
 * media/libmedia/mediaplayer.cpp, media/libmediaplayerservice/MediaPlayerService.cpp and
 * nuplayer/NuPlayerDriver.cpp at android-16.0.0_r4, Apache License 2.0; see licensing/AOSP.md. */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "app_services.h"
#include "media_hooks.h"
#include "media_player_service.h"
#include "media_service.h"
#include "upcall.h"

/* What the slot's player does, whatever the app's state says: an app's wrong call makes that an error
 * while the sound goes on. */
enum phase {
	PHASE_NONE,      // no source open
	PHASE_PREPARING,
	PHASE_PREPARED,  // never started since
	PHASE_PLAYING,
	PHASE_PAUSED,
	PHASE_STOPPED,
	PHASE_REWINDING, // a prepare after a stop, until its seek to the start is done
	PHASE_ENDED,
	PHASE_BROKEN,    // the slot's error: nothing more comes
};

struct media_service_player {
	struct media_service_player *link; // in players, until it is dead
	int refs;
	struct atl_app *app;
	void (*ready)(void *data);
	void *data;
	pthread_cond_t changed;
	bool dead; // released, or its app ended

	/* One thread at a time makes slot calls: the turn's holder, with the lock dropped. Events and
	 * the release never wait for it. */
	bool turn;
	struct media_player *slot; // the turn's
	uint64_t token;            // of the slot's player, 0: none

	enum media_player_state state;
	enum phase phase;
	int duration;

	uint64_t prepare; // the last one's number, 0: over
	bool wants_source;
	bool sync, sync_done; // a prepare() waits, or its end does
	int sync_status;

	bool seeking;      // the slot's seek is under way
	bool seek_queued;  // for after it
	int seek_ms;       // the last one wanted
	enum media_player_seek_mode seek_mode;
	bool restart; // it holds at an end that doesn't count

	bool loop;
	float left, right, speed;
	bool normal_speed_only;

	struct media_service_player *next;
	bool start_next;

	struct media_player_message *messages;
	int n_messages, cap_messages;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // everything here but the slot calls
static struct media_service_player *players;
static uint64_t last_token, last_prepare;

static void signal_ready(struct media_service_player *player)
{
	if (player->ready)
		player->ready(player->data);
}

static void push(struct media_service_player *player, enum media_player_message_what what, int arg1, int arg2)
{
	if (what == MEDIA_PLAYER_MSG_BUFFERING) {
		for (int i = 0; i < player->n_messages; i++) {
			if (player->messages[i].what == what) {
				player->messages[i].arg1 = arg1;
				return;
			}
		}
	}
	if (player->n_messages == player->cap_messages) {
		player->cap_messages = player->cap_messages ? 2 * player->cap_messages : 4;
		player->messages = realloc(player->messages, player->cap_messages * sizeof(*player->messages));
		if (!player->messages)
			abort();
	}
	player->messages[player->n_messages++] = (struct media_player_message){what, arg1, arg2};
	signal_ready(player);
}

static void drop(struct media_service_player *player)
{
	if (--player->refs)
		return;
	pthread_cond_destroy(&player->changed);
	free(player->messages);
	free(player);
}

// from the turn's holder; the slot's late events find no token
static void close_slot(struct media_service_player *player)
{
	struct media_player *slot = player->slot;
	player->slot = NULL;
	player->token = 0;
	if (!slot)
		return;
	pthread_mutex_unlock(&lock);
	atl_media_player_close(slot);
	pthread_mutex_lock(&lock);
}

// false: the player is dead, and its calls do nothing
static bool take_turn(struct media_service_player *player)
{
	while (player->turn && !player->dead)
		pthread_cond_wait(&player->changed, &lock);
	if (player->dead)
		return false;
	player->turn = true;
	return true;
}

static void give_turn(struct media_service_player *player)
{
	if (player->dead)
		close_slot(player);
	player->turn = false;
	pthread_cond_broadcast(&player->changed);
}

// the lock and the turn, for a call of the app's; false: nothing is held and there is nothing to do
static bool enter(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	if (take_turn(player))
		return true;
	pthread_mutex_unlock(&lock);
	return false;
}

static int leave(struct media_service_player *player, int status)
{
	give_turn(player);
	pthread_mutex_unlock(&lock);
	return status;
}

// no player starts another, or is started by one, after its reset or end
static void unlink_next(struct media_service_player *player)
{
	player->next = NULL;
	player->start_next = false;
	for (struct media_service_player *p = players; p; p = p->link) {
		if (p->next == player) {
			p->next = NULL;
			p->start_next = false;
		}
	}
}

static void cancel_prepare(struct media_service_player *player)
{
	player->prepare = 0;
	player->wants_source = player->sync = player->sync_done = false;
	pthread_cond_broadcast(&player->changed);
}

// closes the slot's player and forgets what belonged to its source; from the turn's holder
static void clear_source(struct media_service_player *player)
{
	cancel_prepare(player);
	unlink_next(player);
	player->phase = PHASE_NONE;
	player->duration = -1;
	player->seeking = player->seek_queued = player->restart = false;
	player->speed = 1;
	player->normal_speed_only = false;
	player->n_messages = 0;
	close_slot(player);
}

static void end_player(struct media_service_player *player)
{
	if (player->dead)
		return;
	unlink_next(player);
	for (struct media_service_player **p = &players; *p; p = &(*p)->link) {
		if (*p == player) {
			*p = player->link;
			break;
		}
	}
	player->dead = true;
	player->ready = NULL;
	player->n_messages = 0;
	pthread_cond_broadcast(&player->changed);
	if (!player->turn) {
		player->turn = true;
		give_turn(player);
	}
}

struct media_service_player *media_player_service_create(struct atl_app *app, void (*ready)(void *data), void *data)
{
	struct media_service_player *player = calloc(1, sizeof(*player));
	if (!player)
		abort();
	player->refs = 1;
	player->app = app;
	player->ready = ready;
	player->data = data;
	player->state = MEDIA_PLAYER_STATE_IDLE;
	player->duration = -1;
	player->left = player->right = player->speed = 1;
	pthread_cond_init(&player->changed, NULL);
	pthread_mutex_lock(&lock);
	bool ended = atl_app_services_over(app);
	if (ended) {
		drop(player);
	} else {
		player->link = players;
		players = player;
	}
	pthread_mutex_unlock(&lock);
	return ended ? NULL : player;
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
	drop(player);
	pthread_mutex_unlock(&lock);
}

void media_player_service_release(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	end_player(player);
	drop(player);
	pthread_mutex_unlock(&lock);
}

static void prepared(struct media_service_player *player)
{
	player->state = MEDIA_PLAYER_STATE_PREPARED;
	player->phase = PHASE_PREPARED;
	if (player->sync && !player->sync_done) {
		player->sync_done = true;
		player->sync_status = MEDIA_PLAYER_OK;
		pthread_cond_broadcast(&player->changed);
	}
	push(player, MEDIA_PLAYER_MSG_PREPARED, 0, 0);
}

static void fail(struct media_service_player *player, int what, int extra)
{
	player->state = MEDIA_PLAYER_STATE_ERROR;
	if (player->sync && !player->sync_done) {
		player->sync_done = true;
		player->sync_status = what;
		pthread_cond_broadcast(&player->changed);
	} else {
		push(player, MEDIA_PLAYER_MSG_ERROR, what, extra);
	}
}

static void seeked(struct media_service_player *player)
{
	if (!player->seeking)
		return;
	player->seeking = false;
	if (player->phase == PHASE_REWINDING) {
		if (player->seek_queued)
			signal_ready(player); // that was the seek from before the stop
		else
			prepared(player);
		return;
	}
	if (player->phase != PHASE_STOPPED)
		push(player, MEDIA_PLAYER_MSG_SEEK_COMPLETE, 0, 0);
	if (player->seek_queued || player->restart)
		signal_ready(player);
}

static void completed(struct media_service_player *player)
{
	if (player->phase != PHASE_PLAYING && player->phase != PHASE_PAUSED)
		return;
	if (player->seeking || player->seek_queued || player->loop) {
		player->restart = player->phase == PHASE_PLAYING;
		if (player->restart)
			signal_ready(player);
		return;
	}
	player->phase = PHASE_ENDED;
	player->state = MEDIA_PLAYER_STATE_COMPLETE;
	player->start_next = player->next != NULL;
	push(player, MEDIA_PLAYER_MSG_COMPLETE, 0, 0);
}

void atl_upcall_media_player(uint64_t token, enum media_player_event event, int a, int b)
{
	pthread_mutex_lock(&lock);
	struct media_service_player *player = players;
	while (player && (!token || player->token != token))
		player = player->link;
	if (player && player->phase != PHASE_BROKEN) {
		switch (event) {
		case MEDIA_PLAYER_PREPARED:
			if (player->phase != PHASE_PREPARING)
				break;
			player->duration = a;
			if (b) {
				player->normal_speed_only = true;
				player->speed = 1;
			}
			prepared(player);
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
			player->phase = PHASE_BROKEN;
			player->seeking = player->seek_queued = player->restart = false;
			fail(player, a, b);
			break;
		}
	}
	pthread_mutex_unlock(&lock);
}

// the phase and the state are set before the slot call: an event may come during it

static void slot_start(struct media_service_player *player)
{
	player->restart = false;
	player->phase = PHASE_PLAYING;
	struct media_player *slot = player->slot;
	pthread_mutex_unlock(&lock);
	atl_media_player_start(slot);
	pthread_mutex_lock(&lock);
}

static void slot_pause(struct media_service_player *player, enum phase phase)
{
	bool playing = player->phase == PHASE_PLAYING;
	player->restart = false;
	player->phase = phase;
	if (!playing)
		return;
	struct media_player *slot = player->slot;
	pthread_mutex_unlock(&lock);
	atl_media_player_pause(slot);
	pthread_mutex_lock(&lock);
}

static void slot_seek(struct media_service_player *player)
{
	if (!player->seek_queued || player->seeking)
		return;
	player->seek_queued = false;
	player->seeking = true;
	struct media_player *slot = player->slot;
	int ms = player->seek_ms;
	enum media_player_seek_mode mode = player->seek_mode;
	pthread_mutex_unlock(&lock);
	atl_media_player_seek(slot, ms, mode);
	pthread_mutex_lock(&lock);
}

static void slot_gain(struct media_service_player *player)
{
	struct media_player *slot = player->slot;
	float left = player->left, right = player->right;
	if (!slot)
		return;
	pthread_mutex_unlock(&lock);
	float duck = media_service_app_duck_factor(player->app);
	atl_media_player_gain(slot, left * duck, right * duck);
	pthread_mutex_lock(&lock);
}

static void slot_loop(struct media_service_player *player)
{
	struct media_player *slot = player->slot;
	bool loop = player->loop;
	if (!slot)
		return;
	pthread_mutex_unlock(&lock);
	atl_media_player_loop(slot, loop);
	pthread_mutex_lock(&lock);
}

// false: the source doesn't play at it, and the speed stays
static bool slot_speed(struct media_service_player *player, float speed)
{
	float old = player->speed;
	player->speed = speed;
	struct media_player *slot = player->slot;
	if (!slot || player->phase == PHASE_BROKEN)
		return true;
	pthread_mutex_unlock(&lock);
	bool plays = atl_media_player_speed(slot, speed);
	pthread_mutex_lock(&lock);
	if (!plays)
		player->speed = player->normal_speed_only ? 1 : old;
	return plays;
}

static bool in(const struct media_service_player *player, int states)
{
	return player->state & states;
}

#define STARTABLE (MEDIA_PLAYER_STATE_PREPARED | MEDIA_PLAYER_STATE_PAUSED | MEDIA_PLAYER_STATE_COMPLETE)

/* Copyright (C) 2008 The Android Open Source Project: MediaPlayerService::Client::notify */
static void start_as_next(struct media_service_player *player)
{
	if (!take_turn(player))
		return;
	if (in(player, STARTABLE | MEDIA_PLAYER_STATE_STARTED)) {
		if (!in(player, MEDIA_PLAYER_STATE_STARTED)) {
			player->state = MEDIA_PLAYER_STATE_STARTED;
			slot_start(player);
		}
		push(player, MEDIA_PLAYER_MSG_INFO, MEDIA_PLAYER_INFO_STARTED_AS_NEXT, 0);
	} else if (!in(player, MEDIA_PLAYER_STATE_IDLE)) {
		fail(player, MEDIA_PLAYER_ERROR_UNKNOWN, 0);
	}
	give_turn(player);
}

bool media_player_service_next(struct media_service_player *player, struct media_player_message *message)
{
	pthread_mutex_lock(&lock);
	if (!player->dead && !player->seeking && (player->seek_queued || player->restart) && take_turn(player)) {
		slot_seek(player);
		if (player->restart && !player->seeking && player->phase == PHASE_PLAYING)
			slot_start(player);
		give_turn(player);
	}
	if (player->start_next) {
		struct media_service_player *next = player->next; // without this one's turn: next's next may be this one
		player->start_next = false;
		next->refs++;
		start_as_next(next);
		drop(next);
	}
	bool any = !player->dead && player->n_messages;
	if (any) {
		*message = player->messages[0];
		memmove(player->messages, player->messages + 1, --player->n_messages * sizeof(*player->messages));
	}
	pthread_mutex_unlock(&lock);
	return any;
}

/* Copyright (C) 2006 The Android Open Source Project: MediaPlayer::setDataSource */
int media_player_service_set_source(struct media_service_player *player)
{
	if (!enter(player))
		return MEDIA_PLAYER_OK;
	if (!in(player, MEDIA_PLAYER_STATE_IDLE) && player->state != MEDIA_PLAYER_STATE_ERROR)
		return leave(player, MEDIA_PLAYER_INVALID_OPERATION);
	clear_source(player);
	player->state = MEDIA_PLAYER_STATE_INITIALIZED;
	return leave(player, MEDIA_PLAYER_OK);
}

/* Copyright (C) 2006 The Android Open Source Project: MediaPlayer::prepare, prepareAsync_l */
int media_player_service_prepare(struct media_service_player *player, bool sync, uint64_t *prepare, bool *wants_source)
{
	*prepare = 0;
	*wants_source = false;
	if (!enter(player))
		return MEDIA_PLAYER_OK;
	if (sync && player->sync && !player->sync_done)
		return leave(player, MEDIA_PLAYER_BUSY);
	if (!in(player, MEDIA_PLAYER_STATE_INITIALIZED | MEDIA_PLAYER_STATE_STOPPED))
		return leave(player, MEDIA_PLAYER_INVALID_OPERATION);
	bool rewinds = in(player, MEDIA_PLAYER_STATE_STOPPED);
	*prepare = player->prepare = ++last_prepare;
	*wants_source = player->wants_source = !rewinds;
	player->sync = sync;
	player->sync_done = false;
	player->state = MEDIA_PLAYER_STATE_PREPARING;
	if (rewinds && player->duration < 0) {
		prepared(player); // a live stream has no start to go back to
	} else if (rewinds) {
		player->phase = PHASE_REWINDING;
		player->seek_queued = true;
		player->seek_ms = 0;
		player->seek_mode = MEDIA_PLAYER_SEEK_PREVIOUS_SYNC;
		slot_seek(player);
	}
	return leave(player, MEDIA_PLAYER_OK);
}

bool media_player_service_open(struct media_service_player *player, uint64_t prepare, const struct media_player_source *source)
{
	if (!enter(player))
		return false;
	if (!player->wants_source || player->prepare != prepare)
		return leave(player, false);
	player->wants_source = false;
	if (!source) {
		player->phase = PHASE_BROKEN;
		fail(player, MEDIA_PLAYER_ERROR_UNKNOWN, MEDIA_PLAYER_ERROR_IO);
		return leave(player, true);
	}
	player->phase = PHASE_PREPARING;
	uint64_t token = player->token = ++last_token;
	pthread_mutex_unlock(&lock);
	struct media_player *slot = atl_media_player_open(token, source);
	pthread_mutex_lock(&lock);
	player->slot = slot;
	if (!player->dead) {
		slot_gain(player);
		if (player->loop)
			slot_loop(player);
		if (player->speed != 1 && !slot_speed(player, player->speed))
			player->speed = 1;
	}
	return leave(player, !player->dead);
}

int media_player_service_wait(struct media_service_player *player, uint64_t prepare)
{
	pthread_mutex_lock(&lock);
	while (!player->dead && prepare && player->prepare == prepare && player->sync && !player->sync_done)
		pthread_cond_wait(&player->changed, &lock);
	int status = MEDIA_PLAYER_FAILED;
	if (!player->dead && prepare && player->prepare == prepare && player->sync) {
		status = player->sync_status;
		player->sync = player->sync_done = false;
	}
	pthread_mutex_unlock(&lock);
	return status;
}

/* Copyright (C) 2006 The Android Open Source Project: MediaPlayer::start */
int media_player_service_start(struct media_service_player *player)
{
	if (!enter(player))
		return MEDIA_PLAYER_OK;
	if (in(player, MEDIA_PLAYER_STATE_STARTED))
		return leave(player, MEDIA_PLAYER_OK);
	if (!in(player, STARTABLE))
		return leave(player, MEDIA_PLAYER_INVALID_OPERATION);
	player->state = MEDIA_PLAYER_STATE_STARTED;
	slot_start(player);
	return leave(player, MEDIA_PLAYER_OK);
}

/* Copyright (C) 2006 The Android Open Source Project: MediaPlayer::stop */
int media_player_service_stop(struct media_service_player *player)
{
	if (!enter(player))
		return MEDIA_PLAYER_OK;
	if (in(player, MEDIA_PLAYER_STATE_STOPPED))
		return leave(player, MEDIA_PLAYER_OK);
	if (!in(player, STARTABLE | MEDIA_PLAYER_STATE_STARTED))
		return leave(player, MEDIA_PLAYER_INVALID_OPERATION);
	player->state = MEDIA_PLAYER_STATE_STOPPED;
	player->seek_queued = false;
	slot_pause(player, PHASE_STOPPED);
	return leave(player, MEDIA_PLAYER_OK);
}

/* Copyright (C) 2006 The Android Open Source Project: MediaPlayer::pause */
int media_player_service_pause(struct media_service_player *player)
{
	if (!enter(player))
		return MEDIA_PLAYER_OK;
	if (in(player, MEDIA_PLAYER_STATE_PAUSED | MEDIA_PLAYER_STATE_COMPLETE))
		return leave(player, MEDIA_PLAYER_OK);
	if (!in(player, MEDIA_PLAYER_STATE_STARTED))
		return leave(player, MEDIA_PLAYER_INVALID_OPERATION);
	player->state = MEDIA_PLAYER_STATE_PAUSED;
	slot_pause(player, PHASE_PAUSED);
	return leave(player, MEDIA_PLAYER_OK);
}

/* Copyright (C) 2006 The Android Open Source Project: MediaPlayer::seekTo_l */
int media_player_service_seek(struct media_service_player *player, int ms, enum media_player_seek_mode mode)
{
	if (!enter(player))
		return MEDIA_PLAYER_OK;
	if (!in(player, STARTABLE | MEDIA_PLAYER_STATE_STARTED))
		return leave(player, MEDIA_PLAYER_INVALID_OPERATION);
	if (player->duration < 0)
		return leave(player, MEDIA_PLAYER_FAILED);
	player->seek_queued = true;
	player->seek_ms = ms < 0 ? 0 : ms > player->duration ? player->duration : ms;
	player->seek_mode = mode;
	slot_seek(player);
	return leave(player, MEDIA_PLAYER_OK);
}

int media_player_service_reset(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	cancel_prepare(player); // before the turn: a slot call may hang
	pthread_mutex_unlock(&lock);
	if (!enter(player))
		return MEDIA_PLAYER_OK;
	clear_source(player);
	player->state = MEDIA_PLAYER_STATE_IDLE;
	player->loop = false;
	return leave(player, MEDIA_PLAYER_OK);
}

/* Copyright (C) 2006 and 2010 The Android Open Source Project: MediaPlayer and NuPlayerDriver::setPlaybackSettings */
int media_player_service_set_speed(struct media_service_player *player, float speed, float pitch)
{
	if (!(speed == 0 || (speed >= MEDIA_PLAYER_MIN_SPEED && speed <= MEDIA_PLAYER_MAX_SPEED)) || pitch != 1)
		return MEDIA_PLAYER_BAD_VALUE;
	if (!enter(player))
		return MEDIA_PLAYER_OK;
	if (in(player, MEDIA_PLAYER_STATE_IDLE | MEDIA_PLAYER_STATE_STOPPED))
		return leave(player, MEDIA_PLAYER_INVALID_OPERATION);
	if (speed == 0) {
		if (in(player, MEDIA_PLAYER_STATE_STARTED)) {
			player->state = MEDIA_PLAYER_STATE_PAUSED;
			slot_pause(player, PHASE_PAUSED);
		}
		return leave(player, MEDIA_PLAYER_OK);
	}
	if (!slot_speed(player, speed))
		return leave(player, MEDIA_PLAYER_BAD_VALUE);
	if (in(player, STARTABLE)) {
		player->state = MEDIA_PLAYER_STATE_STARTED;
		slot_start(player);
	}
	return leave(player, MEDIA_PLAYER_OK);
}

int media_player_service_speed(struct media_service_player *player, float *speed)
{
	pthread_mutex_lock(&lock);
	int status = !player->dead && in(player, MEDIA_PLAYER_STATE_IDLE) ? MEDIA_PLAYER_INVALID_OPERATION : MEDIA_PLAYER_OK;
	bool holds = player->dead || player->phase == PHASE_PAUSED || player->phase == PHASE_STOPPED || player->phase == PHASE_REWINDING ||
	             player->phase == PHASE_ENDED;
	*speed = holds ? 0 : player->speed;
	pthread_mutex_unlock(&lock);
	return status;
}

int media_player_service_position(struct media_service_player *player, int *ms)
{
	*ms = 0;
	pthread_mutex_lock(&lock);
	int status = MEDIA_PLAYER_OK;
	if (player->dead || player->phase == PHASE_NONE || player->phase == PHASE_PREPARING) {
		if (!player->dead && in(player, MEDIA_PLAYER_STATE_IDLE))
			status = MEDIA_PLAYER_INVALID_OPERATION;
	} else if (take_turn(player)) {
		struct media_player *slot = player->slot;
		if (player->seeking || player->seek_queued) {
			*ms = player->seek_ms;
		} else if (slot) {
			pthread_mutex_unlock(&lock);
			*ms = atl_media_player_position(slot);
			pthread_mutex_lock(&lock);
		}
		give_turn(player);
	}
	pthread_mutex_unlock(&lock);
	return status;
}

int media_player_service_duration(struct media_service_player *player, int *ms)
{
	pthread_mutex_lock(&lock);
	bool known = player->dead || in(player, STARTABLE | MEDIA_PLAYER_STATE_STARTED | MEDIA_PLAYER_STATE_STOPPED);
	*ms = known ? player->duration : -1;
	pthread_mutex_unlock(&lock);
	return known ? MEDIA_PLAYER_OK : MEDIA_PLAYER_INVALID_OPERATION;
}

/* Copyright (C) 2006 The Android Open Source Project: MediaPlayer::setNextMediaPlayer */
int media_player_service_set_next(struct media_service_player *player, struct media_service_player *next)
{
	pthread_mutex_lock(&lock);
	int status = MEDIA_PLAYER_OK;
	if (player->dead || (next && next->dead))
		status = MEDIA_PLAYER_OK;
	else if (in(player, MEDIA_PLAYER_STATE_IDLE))
		status = MEDIA_PLAYER_NO_INIT;
	else if (next && !in(next, STARTABLE))
		status = MEDIA_PLAYER_INVALID_OPERATION;
	else
		player->next = next;
	if (!player->next)
		player->start_next = false;
	pthread_mutex_unlock(&lock);
	return status;
}

void media_player_service_set_looping(struct media_service_player *player, bool loop)
{
	if (!enter(player))
		return;
	player->loop = loop;
	slot_loop(player);
	leave(player, MEDIA_PLAYER_OK);
}

bool media_player_service_looping(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	bool loop = player->loop && !in(player, MEDIA_PLAYER_STATE_IDLE);
	pthread_mutex_unlock(&lock);
	return loop;
}

static float clamp_gain(float gain)
{
	return gain > 0 ? gain < 1 ? gain : 1 : 0;
}

void media_player_service_volume(struct media_service_player *player, float left, float right)
{
	if (!enter(player))
		return;
	player->left = clamp_gain(left);
	player->right = clamp_gain(right);
	slot_gain(player);
	leave(player, MEDIA_PLAYER_OK);
}

bool media_player_service_playing(struct media_service_player *player)
{
	pthread_mutex_lock(&lock);
	bool playing = !player->dead && player->phase == PHASE_PLAYING;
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
	if (!player->dead)
		fail(player, what, 0);
	pthread_mutex_unlock(&lock);
}

// app's players, held; *n of them
static struct media_service_player **hold_all(struct atl_app *app, int *n)
{
	*n = 0;
	for (struct media_service_player *p = players; p; p = p->link)
		*n += p->app == app;
	struct media_service_player **all = calloc(*n + 1, sizeof(*all));
	if (!all)
		abort();
	int i = 0;
	for (struct media_service_player *p = players; p; p = p->link) {
		if (p->app == app) {
			p->refs++;
			all[i++] = p;
		}
	}
	return all;
}

void media_player_service_app_duck(struct atl_app *app)
{
	int n;
	pthread_mutex_lock(&lock);
	struct media_service_player **all = hold_all(app, &n);
	for (int i = 0; i < n; i++) {
		if (take_turn(all[i])) {
			slot_gain(all[i]);
			give_turn(all[i]);
		}
		drop(all[i]);
	}
	pthread_mutex_unlock(&lock);
	free(all);
}

void media_player_service_app_end(struct atl_app *app)
{
	int n;
	pthread_mutex_lock(&lock);
	struct media_service_player **all = hold_all(app, &n);
	for (int i = 0; i < n; i++) {
		end_player(all[i]);
		drop(all[i]);
	}
	pthread_mutex_unlock(&lock);
	free(all);
}
