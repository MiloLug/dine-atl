/* Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/av
 * media/libmedia/include/media/mediaplayer.h and system/core libutils/binder/include/utils/Errors.h
 * at android-16.0.0_r4, Apache License 2.0; see licensing/AOSP.md. */
#ifndef SHARED_MEDIA_PLAYER_SERVICE_H
#define SHARED_MEDIA_PLAYER_SERVICE_H

#include <stdbool.h>
#include <stdint.h>

#include "src/slots/media.h"

/* MediaPlayer's native side over the media slot, for every app: the states and error rules of AOSP's
 * mediaplayer.cpp and of its NuPlayerDriver. No JNI. Every call takes any thread but UIKit's and
 * needs a reference to the player: its creator's, which the release drops, or a hold. Once it
 * is released or its app ended, a player's calls do nothing and answer OK. */

struct atl_app;

/* Copyright (C) 2007 The Android Open Source Project: Errors.h */
// AOSP's status_t values, which reach apps as MediaPlayer's errors: the same on every host
enum media_player_status {
	MEDIA_PLAYER_OK = 0,
	MEDIA_PLAYER_NO_INIT = -19,
	MEDIA_PLAYER_BAD_VALUE = -22,
	MEDIA_PLAYER_INVALID_OPERATION = -38,
	MEDIA_PLAYER_BUSY = -114, // -EALREADY
	MEDIA_PLAYER_FAILED = INT32_MIN, // UNKNOWN_ERROR
};

/* Copyright (C) 2007 The Android Open Source Project: mediaplayer.h */
// media_player_states
enum media_player_state {
	MEDIA_PLAYER_STATE_ERROR = 0,
	MEDIA_PLAYER_STATE_IDLE = 1 << 0,
	MEDIA_PLAYER_STATE_INITIALIZED = 1 << 1,
	MEDIA_PLAYER_STATE_PREPARING = 1 << 2,
	MEDIA_PLAYER_STATE_PREPARED = 1 << 3,
	MEDIA_PLAYER_STATE_STARTED = 1 << 4,
	MEDIA_PLAYER_STATE_PAUSED = 1 << 5,
	MEDIA_PLAYER_STATE_STOPPED = 1 << 6,
	MEDIA_PLAYER_STATE_COMPLETE = 1 << 7,
};

/* Copyright (C) 2007 The Android Open Source Project: mediaplayer.h */
// media_event_type, as MediaPlayer's EventHandler takes them
enum media_player_message_what {
	MEDIA_PLAYER_MSG_PREPARED = 1,
	MEDIA_PLAYER_MSG_COMPLETE = 2,
	MEDIA_PLAYER_MSG_BUFFERING = 3, // arg1: percent
	MEDIA_PLAYER_MSG_SEEK_COMPLETE = 4,
	MEDIA_PLAYER_MSG_ERROR = 100, // arg1: an enum media_player_error or media_player_status, arg2: extra
	MEDIA_PLAYER_MSG_INFO = 200,  // arg1: MEDIA_PLAYER_INFO_*
};
#define MEDIA_PLAYER_INFO_STARTED_AS_NEXT 2
struct media_player_message {
	enum media_player_message_what what;
	int arg1, arg2;
};

struct media_service_player;
/* An idle player of app's. ready(data) says that media_player_service_next has work: from any
 * thread, UIKit's too, under the service's lock, so it only signals, and never once the release
 * returned. NULL when app ended. */
struct media_service_player *media_player_service_create(struct atl_app *app, void (*ready)(void *data), void *data);
void media_player_service_hold(struct media_service_player *player);
void media_player_service_drop(struct media_service_player *player);
/* Drops the creator's reference: the player ends, a waiting prepare fails, no message comes. */
void media_player_service_release(struct media_service_player *player);
/* After each ready, on one thread, until false: does what the slot's events ask for (a queued seek,
 * a loop, the next player's start), then gives the oldest message. */
bool media_player_service_next(struct media_service_player *player, struct media_player_message *message);

/* The calls below answer an enum media_player_status. AOSP's JNI turns one into an exception, or,
 * where it throws none, into media_player_service_error. */

/* setDataSource: from idle or error to initialized. The source itself comes at the prepare. */
int media_player_service_set_source(struct media_service_player *player);
/* prepare (sync) and prepareAsync, up to their wait. *wants_source: call media_player_service_open
 * with *prepare, from any thread. After a sync one's OK, media_player_service_wait(*prepare) comes too. */
int media_player_service_prepare(struct media_service_player *player, bool sync, uint64_t *prepare, bool *wants_source);
/* Opens source for that prepare, which fails with NULL. False: the prepare is over (a reset, a
 * release, the app's end) and source isn't used. */
bool media_player_service_open(struct media_service_player *player, uint64_t prepare, const struct media_player_source *source);
/* The end of a sync prepare: its error's what, or FAILED after a reset, a release or the app's end.
 * Its error sends no message; its success does, as AOSP's. */
int media_player_service_wait(struct media_service_player *player, uint64_t prepare);
int media_player_service_start(struct media_service_player *player);
int media_player_service_stop(struct media_service_player *player);
int media_player_service_pause(struct media_service_player *player);
int media_player_service_seek(struct media_service_player *player, int ms, enum media_player_seek_mode mode);
int media_player_service_reset(struct media_service_player *player);
/* setPlaybackParams: speed 0 pauses, another one starts a prepared, paused or completed player. */
int media_player_service_set_speed(struct media_service_player *player, float speed, float pitch);
/* 0 while it is paused, stopped or completed. */
int media_player_service_speed(struct media_service_player *player, float *speed);
int media_player_service_position(struct media_service_player *player, int *ms);
/* -1: it has none. */
int media_player_service_duration(struct media_service_player *player, int *ms);
/* next starts when player completes; NULL: none. */
int media_player_service_set_next(struct media_service_player *player, struct media_service_player *next);
/* Kept from before a source is set, until a reset. */
void media_player_service_set_looping(struct media_service_player *player, bool loop);
bool media_player_service_looping(struct media_service_player *player);
/* Times its app's duck; kept over a reset. */
void media_player_service_volume(struct media_service_player *player, float left, float right);
bool media_player_service_playing(struct media_service_player *player);
/* For the calls whose only rule is a set of states (audio attributes, session id, track info). */
enum media_player_state media_player_service_state(struct media_service_player *player);
/* MediaPlayer::notify's MEDIA_ERROR for a call that failed: the error state and its message. The slot's
 * player goes on, and a PREPARED or COMPLETED of it still counts, as on AOSP. */
void media_player_service_error(struct media_service_player *player, int what);

/* app's duck factor (media_service_app_duck_factor) changed. */
void media_player_service_app_duck(struct atl_app *app);
/* After media_service_app_end: app's players end as at their release, and it creates no more. */
void media_player_service_app_end(struct atl_app *app);

#endif
