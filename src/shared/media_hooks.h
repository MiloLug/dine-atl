/* SPDX-License-Identifier: MIT */
#ifndef SHARED_MEDIA_HOOKS_H
#define SHARED_MEDIA_HOOKS_H

#include "src/slots/media.h"

/* The media slot as shared code drives it. With test hooks (ATL_TEST_HOOKS), a test sink takes the
 * output streams and the sounds opened while it is on: silent, they play on a clock
 * (media_clock.h), never on the machine's device; else these are the backend's calls. A sink sound
 * decodes nothing: it is the file's bytes as 16-bit stereo frames at 48000 Hz, and fails to load
 * when the file is empty or doesn't open. Its voices play on the sink's clock. So does a sink player, whose file is
 * taken the same way: it prepares, seeks and fails inside the call. An input stream
 * opened while the stepped sink is on is the test microphone's: it captures only what
 * atl_test_media_microphone gives, never the machine's. */

#ifdef ATL_TEST_HOOKS
struct media_out *atl_media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames);
int atl_media_out_frames(struct media_out *out);
int atl_media_out_write(struct media_out *out, const void *data, int frames);
void atl_media_out_wait(struct media_out *out, int max_ms);
uint64_t atl_media_out_played(struct media_out *out);
bool atl_media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns);
void atl_media_out_start(struct media_out *out);
void atl_media_out_pause(struct media_out *out);
void atl_media_out_stop(struct media_out *out);
void atl_media_out_flush(struct media_out *out);
void atl_media_out_gain(struct media_out *out, float left, float right);
void atl_media_out_close(struct media_out *out);
/* The test sink's while it is on: none's values. */
int atl_media_out_rate(void);
int atl_media_out_frames_per_buffer(void);
struct media_sound *atl_media_sound_load(const char *path, uint64_t token);
void atl_media_sound_unload(struct media_sound *sound);
struct media_voice *atl_media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate);
void atl_media_voice_stop(struct media_voice *voice);
void atl_media_voice_pause(struct media_voice *voice);
void atl_media_voice_resume(struct media_voice *voice);
void atl_media_voice_gain(struct media_voice *voice, float left, float right);
void atl_media_voice_rate(struct media_voice *voice, float rate);
void atl_media_voice_loops(struct media_voice *voice, int loops);
bool atl_media_voice_active(struct media_voice *voice);
struct media_player *atl_media_player_open(uint64_t token, const struct media_player_source *source);
void atl_media_player_start(struct media_player *player);
void atl_media_player_pause(struct media_player *player);
void atl_media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode);
void atl_media_player_loop(struct media_player *player, bool loop);
void atl_media_player_gain(struct media_player *player, float left, float right);
bool atl_media_player_speed(struct media_player *player, float speed);
int atl_media_player_position(struct media_player *player);
void atl_media_player_close(struct media_player *player);
struct media_in *atl_media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames);
int atl_media_in_read(struct media_in *in, void *data, int frames);
void atl_media_in_wait(struct media_in *in, int max_ms);
void atl_media_in_start(struct media_in *in);
void atl_media_in_stop(struct media_in *in);
void atl_media_in_close(struct media_in *in);

/* The test sink on in stepped mode from now on: its streams play only atl_test_media_step's
 * frames (ATLTestHooks.takeMediaSink). Streams stay with the side they opened on until their
 * close. Any thread. */
void atl_test_media_take_sink(void);
/* The sink the process started with again: real-time with ATL_TEST_MEDIA_SINK=realtime, its
 * streams played on the monotonic clock, else none, the machine's (releaseMediaSink). */
void atl_test_media_release_sink(void);
/* Each started stepped stream and each playing stepped voice or player plays up to frames more; first, the
 * stepped sounds loading end their load (stepMediaClock). */
void atl_test_media_step(int frames);
/* Each started test microphone stream captures count samples, frames of its channels, as many as
 * it has room for (feedMicrophone). Any thread. */
void atl_test_media_microphone(const int16_t *samples, int count);
/* The sink's output streams not closed yet (openMediaStreams). */
int atl_test_media_open_streams(void);
/* The sink's voices that play: not paused, ended or stopped (playingMediaVoices). */
int atl_test_media_playing_voices(void);
/* The gain of the sink's player opened last; false: none is open (mediaPlayerGain). */
bool atl_test_media_player_gain(float *left, float *right);
/* The sink's players that play: not paused, ended or closed (playingMediaPlayers). */
int atl_test_media_playing_players(void);
/* The test sink holds frames as a device's queue from now on: its timestamps trail played by
 * them; 0 again at atl_test_media_release_sink (setMediaSinkLatency). */
void atl_test_media_latency(int frames);
/* What atl_upcall_media_rendered added up since the process started. */
uint64_t atl_test_media_rendered_frames(void);
/* media_session_set, kept for atl_test_media_session. */
void atl_media_session_set(enum media_session_policy policy, bool recording);
/* The last session: its policy, + 4 while recording; -1 before the first (mediaSession). */
int atl_test_media_session(void);
/* The sessions given since the process started, unchanged ones included (mediaSessionSets). */
int atl_test_media_session_sets(void);
/* media_session_try, or the answer atl_test_media_activation gave with the end the backend's would
 * upcall. */
enum media_session_take atl_media_session_try(enum media_session_policy policy, bool recording);
/* atl_media_session_try's answers from now on: an enum media_session_take (NONE after an end with
 * should_resume), -1 the backend's (setMediaActivation). */
void atl_test_media_activation(int answer);
/* A speech opened while the sink is on is the sink's: silent, with the voices en-US, en-GB and
 * de-DE. What it says starts at once and ends at atl_test_media_speech_end, under the real-time sink at once. */
struct media_speech *atl_media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices);
bool atl_media_speech_say(struct media_speech *speech, uint64_t utterance, const char *text, const struct media_speech_params *params);
void atl_media_speech_stop(struct media_speech *speech);
bool atl_media_speech_alive(struct media_speech *speech);
void atl_media_speech_close(struct media_speech *speech);
/* Ends what owner's sink speech says, done or failed; false: it says nothing (endSpeech). */
bool atl_test_media_speech_end(void *owner, bool ok);
/* The last it was given: "voice rate pitch volume text", for the caller to free; NULL: none (lastSpeech). */
char *atl_test_media_speech_last(void *owner);
/* The backend's: asks the machine's output device for passes of frames, of its own again with 0,
 * and returns the frames of a pass it runs now; 0 where the backend has no say
 * (setMediaDevicePass). */
int atl_test_media_device_pass(int frames);
#else
static inline struct media_out *atl_media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames) { return media_out_open(rate, channels, encoding, buffer_frames); }
static inline int atl_media_out_frames(struct media_out *out) { return media_out_frames(out); }
static inline int atl_media_out_write(struct media_out *out, const void *data, int frames) { return media_out_write(out, data, frames); }
static inline void atl_media_out_wait(struct media_out *out, int max_ms) { media_out_wait(out, max_ms); }
static inline uint64_t atl_media_out_played(struct media_out *out) { return media_out_played(out); }
static inline bool atl_media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns) { return media_out_timestamp(out, frame, time_ns); }
static inline void atl_media_out_start(struct media_out *out) { media_out_start(out); }
static inline void atl_media_out_pause(struct media_out *out) { media_out_pause(out); }
static inline void atl_media_out_stop(struct media_out *out) { media_out_stop(out); }
static inline void atl_media_out_flush(struct media_out *out) { media_out_flush(out); }
static inline void atl_media_out_gain(struct media_out *out, float left, float right) { media_out_gain(out, left, right); }
static inline void atl_media_out_close(struct media_out *out) { media_out_close(out); }
static inline int atl_media_out_rate(void) { return media_out_rate(); }
static inline int atl_media_out_frames_per_buffer(void) { return media_out_frames_per_buffer(); }
static inline struct media_sound *atl_media_sound_load(const char *path, uint64_t token) { return media_sound_load(path, token); }
static inline void atl_media_sound_unload(struct media_sound *sound) { media_sound_unload(sound); }
static inline struct media_voice *atl_media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate) { return media_voice_play(sound, left, right, loops, rate); }
static inline void atl_media_voice_stop(struct media_voice *voice) { media_voice_stop(voice); }
static inline void atl_media_voice_pause(struct media_voice *voice) { media_voice_pause(voice); }
static inline void atl_media_voice_resume(struct media_voice *voice) { media_voice_resume(voice); }
static inline void atl_media_voice_gain(struct media_voice *voice, float left, float right) { media_voice_gain(voice, left, right); }
static inline void atl_media_voice_rate(struct media_voice *voice, float rate) { media_voice_rate(voice, rate); }
static inline void atl_media_voice_loops(struct media_voice *voice, int loops) { media_voice_loops(voice, loops); }
static inline bool atl_media_voice_active(struct media_voice *voice) { return media_voice_active(voice); }
static inline struct media_player *atl_media_player_open(uint64_t token, const struct media_player_source *source) { return media_player_open(token, source); }
static inline void atl_media_player_start(struct media_player *player) { media_player_start(player); }
static inline void atl_media_player_pause(struct media_player *player) { media_player_pause(player); }
static inline void atl_media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode) { media_player_seek(player, ms, mode); }
static inline void atl_media_player_loop(struct media_player *player, bool loop) { media_player_loop(player, loop); }
static inline void atl_media_player_gain(struct media_player *player, float left, float right) { media_player_gain(player, left, right); }
static inline bool atl_media_player_speed(struct media_player *player, float speed) { return media_player_speed(player, speed); }
static inline int atl_media_player_position(struct media_player *player) { return media_player_position(player); }
static inline void atl_media_player_close(struct media_player *player) { media_player_close(player); }
static inline void atl_media_session_set(enum media_session_policy policy, bool recording) { media_session_set(policy, recording); }
static inline enum media_session_take atl_media_session_try(enum media_session_policy policy, bool recording) { return media_session_try(policy, recording); }
static inline struct media_in *atl_media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames) { return media_in_open(rate, channels, encoding, buffer_frames); }
static inline int atl_media_in_read(struct media_in *in, void *data, int frames) { return media_in_read(in, data, frames); }
static inline void atl_media_in_wait(struct media_in *in, int max_ms) { media_in_wait(in, max_ms); }
static inline void atl_media_in_start(struct media_in *in) { media_in_start(in); }
static inline void atl_media_in_stop(struct media_in *in) { media_in_stop(in); }
static inline void atl_media_in_close(struct media_in *in) { media_in_close(in); }
static inline struct media_speech *atl_media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices) { return media_speech_open(owner, voices, n_voices); }
static inline bool atl_media_speech_say(struct media_speech *speech, uint64_t utterance, const char *text, const struct media_speech_params *params) { return media_speech_say(speech, utterance, text, params); }
static inline void atl_media_speech_stop(struct media_speech *speech) { media_speech_stop(speech); }
static inline bool atl_media_speech_alive(struct media_speech *speech) { return media_speech_alive(speech); }
static inline void atl_media_speech_close(struct media_speech *speech) { media_speech_close(speech); }
#endif

static inline float atl_media_volume_get(void) { return media_volume_get(); }
static inline void atl_media_volume_set(float level) { media_volume_set(level); }

#endif
