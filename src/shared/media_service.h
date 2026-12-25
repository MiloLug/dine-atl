/* SPDX-License-Identifier: MIT */
#ifndef SHARED_MEDIA_SERVICE_H
#define SHARED_MEDIA_SERVICE_H

#include <stdbool.h>
#include <stdint.h>

#include "src/slots/media.h"

/* The media slot for every app: the tracks (AudioTrack), recorders (AudioRecord), sounds and
 * voices (SoundPool) each app owns, ended at its end; the state rules of AOSP's AudioTrack.cpp
 * a track keeps, its blocking write and a static track's feeding. No JNI. Every call takes any
 * thread but UIKit's. A track or recorder call needs a reference to it: its creator's, which the
 * release drops, or a hold. Once its app ended, one plays or records no more and a write or read
 * answers 0. */

struct atl_app;

struct media_track;
/* A stream track of app's with room for frames written and not yet played; with is_static, a
 * static track of frames that media_service_track_load fills and a feeder of its own plays
 * (AudioTrack.MODE_STATIC). Stopped. NULL when the slot opens no stream, or app ended. */
struct media_track *media_service_track_open(struct atl_app *app, int rate, int channels, enum media_encoding encoding,
                                             int frames, bool is_static);
/* A reference for a call that may overlap the release, from whichever thread. */
void media_service_track_hold(struct media_track *track);
void media_service_track_drop(struct media_track *track);
/* A stream track's: writes what fits now, or with blocking all of it, unless a stop, a release or
 * the app's end comes meanwhile: the frames written. Writers take turns, a whole write each. */
int media_service_track_write(struct media_track *track, const void *data, int frames, bool blocking);
/* A static track's: copies up to its frames from data to its start: the frames copied. */
int media_service_track_load(struct media_track *track, const void *data, int frames);
void media_service_track_start(struct media_track *track);
/* Only while started. */
void media_service_track_pause(struct media_track *track);
/* Only while started or paused. A stream track plays out what was written and a blocked write
 * returns; a static one stops at once, back at its start with its loop cleared. */
void media_service_track_stop(struct media_track *track);
/* A stream track's, while not started: drops what wasn't played. */
void media_service_track_flush(struct media_track *track);
/* The frames played since the open; it only grows. */
uint64_t media_service_track_played(struct media_track *track);
/* A stream track's room: its stream's (media_out_frames); 0 once the stream is gone. */
int media_service_track_frames(struct media_track *track);
/* media_out_timestamp's frame heard at time_ns, in played's count; false also once its stream
 * closed. */
bool media_service_track_timestamp(struct media_track *track, uint64_t *frame, int64_t *time_ns);
/* AudioTrack.setStereoVolume's gain, times its app's duck. */
void media_service_track_volume(struct media_track *track, float left, float right);
/* A static track's place in its frames, as played. */
int media_service_track_position(struct media_track *track);
/* A static track's place from now on, and its loop: from start to end, count times again (-1: for
 * ever, 0: no loop), as StaticAudioTrackClientProxy's setBufferPosition and setLoop; false and no
 * change for what AudioTrack.cpp answers BAD_VALUE. */
bool media_service_track_set_position(struct media_track *track, int position);
bool media_service_track_set_loop(struct media_track *track, int start, int end, int count);
/* Drops the creator's reference: the track ends, its stream closes once no call uses it. */
void media_service_track_release(struct media_track *track);

/* Every track of app, and each it opens, plays at factor times its gain. */
void media_service_app_duck(struct atl_app *app, float factor);
/* app's factor: 1 while it isn't ducked. */
float media_service_app_duck_factor(struct atl_app *app);

/* Whether app's media_service_app_end came. */
bool media_service_app_ended(struct atl_app *app);

struct media_recorder;
/* A recorder of app's keeping up to frames captured; stopped. NULL when the slot opens no input
 * stream (no microphone, no access), or app ended. */
struct media_recorder *media_service_recorder_open(struct atl_app *app, int rate, int channels,
                                                   enum media_encoding encoding, int frames);
void media_service_recorder_hold(struct media_recorder *recorder);
void media_service_recorder_drop(struct media_recorder *recorder);
/* Reads what was captured, or with blocking frames of it, unless a stop, a release or the app's
 * end comes meanwhile: the frames read. Readers take turns, a whole read each. */
int media_service_recorder_read(struct media_recorder *recorder, void *data, int frames, bool blocking);
void media_service_recorder_start(struct media_recorder *recorder);
void media_service_recorder_stop(struct media_recorder *recorder);
void media_service_recorder_release(struct media_recorder *recorder);

/* Sounds and voices: a sound's and its voices' calls never overlap its unload; a handle stays
 * valid until its unload or stop, also after its app ended. */
struct media_service_sound;
struct media_service_voice;
enum media_service_sound_state {
	MEDIA_SERVICE_SOUND_LOADING,
	MEDIA_SERVICE_SOUND_LOADED,
	MEDIA_SERVICE_SOUND_FAILED,
};
/* Decodes the file at path for app; NULL for no app or one that ended. The decode's end comes to
 * media_service_sound_loaded(app, key, ok) on app's main loop, unless the sound was unloaded or
 * app ended before the decode ended. */
struct media_service_sound *media_service_sound_load(struct atl_app *app, const char *path, uint64_t key);
/* SoundPool's natives' (android_media_SoundPool.c). */
void media_service_sound_loaded(struct atl_app *app, uint64_t key, bool ok);
enum media_service_sound_state media_service_sound_state(struct media_service_sound *sound);
void media_service_sound_unload(struct media_service_sound *sound);
/* NULL unless the sound loaded and the slot plays it. */
struct media_service_voice *media_service_voice_play(struct media_service_sound *sound, float left, float right,
                                                     int loops, float rate);
void media_service_voice_stop(struct media_service_voice *voice);
void media_service_voice_pause(struct media_service_voice *voice);
void media_service_voice_resume(struct media_service_voice *voice);
void media_service_voice_gain(struct media_service_voice *voice, float left, float right);
void media_service_voice_rate(struct media_service_voice *voice, float rate);
void media_service_voice_loops(struct media_service_voice *voice, int loops);
bool media_service_voice_active(struct media_service_voice *voice);

/* app ended: its tracks, recorders, sounds and voices end as at their release, and it opens no
 * more. */
void media_service_app_end(struct atl_app *app);

#endif
