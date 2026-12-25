/* SPDX-License-Identifier: MIT */
#ifndef SLOTS_MEDIA_H
#define SLOTS_MEDIA_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/* media slot: the host's sound for the whole VM: output and input streams, decoded sounds and
 * their voices, the audio session and the volume. No call names an app: shared code
 * (media_service.c) keeps what each app owns. Every call takes any thread but UIKit's, as some
 * wait (the _wait calls; a backend's open, pause, flush or close may wait). One stream's calls
 * never overlap, but for its _wait, which may overlap any of them but its close. Events come back
 * through upcall.h's media part. */

// AudioFormat.ENCODING_* values; frames are interleaved samples, one per channel
enum media_encoding {
	MEDIA_ENCODING_PCM_16 = 2,    // signed 16-bit, native endian
	MEDIA_ENCODING_PCM_FLOAT = 4, // 32-bit float, -1 to 1
};
#define MEDIA_MAX_CHANNELS 8 // AOSP's FCC_8

/* Output: a stream of frames to the host's output device. */
struct media_out;
/* A stream at rate Hz with channels channels (1 to MEDIA_MAX_CHANNELS, AudioFormat's channel
 * order; a backend mixes down what the device lacks), with room for buffer_frames written and not
 * yet played. Paused until media_out_start. NULL when the host opens none. */
struct media_out *media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames);
/* The frames it has room for, written and not yet played: buffer_frames, or more once the backend
 * raises it toward two of the device's passes; it never shrinks. */
int media_out_frames(struct media_out *out);
/* Takes up to frames from data, as many as there is room for, and returns how many; never waits.
 * Takes frames in every state. */
int media_out_write(struct media_out *out, const void *data, int frames);
/* Returns when room may have freed, or after max_ms. */
void media_out_wait(struct media_out *out, int max_ms);
/* The frames played since the open: it only grows, and only while started. */
uint64_t media_out_played(struct media_out *out);
/* One reading: frame, in media_out_played's count, is heard at time_ns on System.nanoTime's clock
 * (CLOCK_MONOTONIC; Darwin's CLOCK_UPTIME_RAW, mach_absolute_time's); it trails played by what the
 * device still holds. false while the device holds more than was played: nothing heard yet. */
bool media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns);
/* Plays what was written and what comes, also after a stop, whose play-out it continues. */
void media_out_start(struct media_out *out);
/* Playing holds where it is; what was written stays. */
void media_out_pause(struct media_out *out);
/* A started stream plays out what was written so far, then holds: frames written from now on
 * wait for media_out_start. A paused one stays as it is. */
void media_out_stop(struct media_out *out);
/* Drops what was written and not yet played; frames the device is playing at the call may still
 * count as played. */
void media_out_flush(struct media_out *out);
/* Gain for the left and right side, 0 to 1 each; 1, 1 from the open. */
void media_out_gain(struct media_out *out, float left, float right);
/* Stops playing and frees the stream. */
void media_out_close(struct media_out *out);
/* The output device's rate in Hz and its frames per buffer, as AudioManager's
 * PROPERTY_OUTPUT_SAMPLE_RATE and PROPERTY_OUTPUT_FRAMES_PER_BUFFER give them. */
int media_out_rate(void);
int media_out_frames_per_buffer(void);

/* Input: a stream of frames from the host's microphone. */
struct media_in;
/* A stream as media_out_open's, keeping up to buffer_frames captured and not yet read, more where
 * the host captures in bigger passes; frames captured while it is full are lost. Stopped until
 * media_in_start. NULL when the host opens none, also while Dine's microphone access (device.h)
 * isn't granted. */
struct media_in *media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames);
/* Moves up to frames captured into data and returns how many; never waits. */
int media_in_read(struct media_in *in, void *data, int frames);
/* Returns when frames may have come, or after max_ms. */
void media_in_wait(struct media_in *in, int max_ms);
/* Captures from now on; what wasn't read before stays. */
void media_in_start(struct media_in *in);
/* Capture ends; what was captured stays readable. */
void media_in_stop(struct media_in *in);
void media_in_close(struct media_in *in);

/* Sounds: files decoded whole for SoundPool, played as voices. The voice calls run under a lock
 * that a voice call from an upcall's Java code takes: they never wait on a thread that upcalls. */
struct media_sound;
struct media_voice;
/* Decodes the file at path, at most 1 MB of PCM (AOSP SoundPool's heap); the end of the decode
 * comes as atl_upcall_media_sound_loaded(token, ok), maybe before this returns. The file may be
 * deleted once this returns. */
struct media_sound *media_sound_load(const char *path, uint64_t token);
/* Frees the sound once its voices ended; they play on. */
void media_sound_unload(struct media_sound *sound);
/* Plays a loaded sound at left and right gain (0 to 1), loops times again (-1: until stopped), at
 * rate times its speed (0.5 to 2). NULL when it can't play: not loaded, or the host refuses. */
struct media_voice *media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate);
/* Stops the voice if it plays and frees it: a voice stays valid until this, also once it ended. */
void media_voice_stop(struct media_voice *voice);
/* The next calls do nothing on a voice that ended. */
void media_voice_pause(struct media_voice *voice);
void media_voice_resume(struct media_voice *voice);
void media_voice_gain(struct media_voice *voice, float left, float right);
void media_voice_rate(struct media_voice *voice, float rate);
/* The loops it still plays after the current one, as media_voice_play's. */
void media_voice_loops(struct media_voice *voice, int loops);
/* Whether it plays or is paused, not ended. */
bool media_voice_active(struct media_voice *voice);

/* Players: files and streams the host plays whole, for MediaPlayer. A player's calls never overlap.
 * What becomes of it comes through atl_upcall_media_player(token), which takes no lock a slot call
 * is made under: a backend may upcall from inside a call and with locks of its own held.
 * Once a pause returned, or a seek's SEEKED is sent, no COMPLETED from before it comes: the service
 * can't tell it from a later end. An end reached but not told by a pause is told after the next start. */
struct media_player;
// what the calls get as strings is valid for the call
struct media_player_source {
	const char *path;           // of a file, or an http(s) URL
	const char *user_agent;     // for a URL; NULL: the host's own
	const char *const *cookies; // for a URL: Set-Cookie values ("name=value; path=/"), then NULL; NULL: none
};
// MediaPlayer.MEDIA_ERROR_*: an ERROR's what, then its extra values
enum media_player_error {
	MEDIA_PLAYER_ERROR_UNKNOWN = 1,
	MEDIA_PLAYER_ERROR_TIMED_OUT = -110,
	MEDIA_PLAYER_ERROR_IO = -1004,
	MEDIA_PLAYER_ERROR_MALFORMED = -1007,
	MEDIA_PLAYER_ERROR_UNSUPPORTED = -1010,
};
// MediaPlayer.SEEK_*: to the sync frame before, after or nearest to the place, or to the place itself
enum media_player_seek_mode {
	MEDIA_PLAYER_SEEK_PREVIOUS_SYNC,
	MEDIA_PLAYER_SEEK_NEXT_SYNC,
	MEDIA_PLAYER_SEEK_CLOSEST_SYNC,
	MEDIA_PLAYER_SEEK_CLOSEST,
};
#define MEDIA_PLAYER_MIN_SPEED 0.5f
#define MEDIA_PLAYER_MAX_SPEED 2.0f
/* Prepares source without waiting for it: PREPARED, or ERROR, comes later or before this returns.
 * Never NULL. Paused, at gain 1, 1 and speed 1, not looping. */
struct media_player *media_player_open(uint64_t token, const struct media_player_source *source);
/* Plays on once prepared, from the start again after a COMPLETED with no seek since. */
void media_player_start(struct media_player *player);
/* Holds the place. */
void media_player_pause(struct media_player *player);
/* To ms (0 to the duration), playing on or paused as it was: one SEEKED each, before any COMPLETED
 * of what plays from there. Only once prepared, and after the SEEKED of the seek before. */
void media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode);
/* The next calls count from the open on, prepared or not. Looping: its end plays on from its start,
 * with no COMPLETED. */
void media_player_loop(struct media_player *player, bool loop);
/* Gain for the left and right side, 0 to 1 each. */
void media_player_gain(struct media_player *player, float left, float right);
/* MEDIA_PLAYER_MIN_SPEED to MEDIA_PLAYER_MAX_SPEED at the pitch it has; starts nothing. False, and
 * no change: this source doesn't play at it. */
bool media_player_speed(struct media_player *player, float speed);
/* The place in ms, 0 before the PREPARED; the duration once completed. */
int media_player_position(struct media_player *player);
/* Ends and frees it, also while it prepares, without waiting for the source; an event of it may still
 * come. */
void media_player_close(struct media_player *player);

/* Audio decoders, for MediaCodec: compressed packets in, 16-bit PCM out. Every call answers at once,
 * after at most one packet's decode; no upcall. A decoder's calls never overlap. */
struct media_codec;
struct media_codec_type {
	const char *name; // the host's name for the decoder, one per type
	const char *mime; // MediaFormat.MIMETYPE_*
};
/* The decoders the host has, valid for the process, and how many; media_codec_open takes the
 * audio/ ones only. */
int media_codec_types(const struct media_codec_type **types);
/* A decoder of mime. rate and channels are the app's word for the stream's: csd, or the stream
 * itself, knows better. csd is Android's csd-0: AAC's AudioSpecificConfig, Opus's OpusHead, FLAC's
 * "fLaC" with its STREAMINFO; size 0: none, as for MP3 and for AAC packets with ADTS headers. NULL:
 * the host doesn't decode it. */
struct media_codec *media_codec_open(const char *mime, int rate, int channels, const void *csd, size_t size);
enum media_codec_result {
	MEDIA_CODEC_OK,
	MEDIA_CODEC_WAIT,   // a send: not taken, frames are to be received first; a receive: packets are to be sent first
	MEDIA_CODEC_END,    // a receive's: every frame before the drain was given
	MEDIA_CODEC_FAILED, // a packet didn't decode and is gone; the next may
};
/* Sends one packet, of the time pts_us. Not after a drain, until a flush. */
enum media_codec_result media_codec_send(struct media_codec *codec, const void *packet, size_t size, int64_t pts_us);
struct media_codec_frames {
	int frames;
	int64_t pts_us; // of the first: its packet's, or what follows the frames before it
	int rate, channels;
};
/* Gives frames of one decoded packet, AudioFormat's channel order, in pcm's capacity bytes, which hold
 * at least one frame of MEDIA_MAX_CHANNELS; those that don't fit come at the next receive. Frames are
 * the codec's own: no priming (Opus's pre-skip, an encoder's delay) is taken off. A decoder may hold back
 * a part of a packet's until the next send or the drain. */
enum media_codec_result media_codec_receive(struct media_codec *codec, int16_t *pcm, size_t capacity, struct media_codec_frames *frames);
/* No packet follows: receive gives the frames left, then END. */
void media_codec_drain(struct media_codec *codec);
/* Drops what it holds; the next packet starts afresh, also after a drain. */
void media_codec_flush(struct media_codec *codec);
void media_codec_close(struct media_codec *codec);

/* Extractors, for MediaExtractor: a local file's audio and video tracks and their compressed samples.
 * Every call answers after reading the file, without an upcall. An extractor's calls and its tracks'
 * never overlap. */
struct media_extractor;
struct media_track;
#define MEDIA_TRACK_CSD 3
struct media_track_format {
	const char *mime;     // MediaFormat.MIMETYPE_*
	const char *language; // the file's word, as "eng" or "und"; NULL: none
	int64_t duration_us;  // -1: unknown
	int max_sample;       // bytes that hold any sample, a guess where the file lists no sizes; 0: unknown
	int rate, channels;   // audio's; audio/raw samples are MEDIA_ENCODING_PCM_16
	int width, height;    // video's
	int frame_rate;       // video's, rounded; 0: unknown
	// Android's csd-0 to csd-2 for the type, H.264's and HEVC's with start codes; size 0: none
	struct {
		const void *data;
		size_t size;
	} csd[MEDIA_TRACK_CSD];
};
/* Reads what the file at path holds; NULL: nothing the host takes apart. The file may be deleted only
 * after the close. */
struct media_extractor *media_extractor_open(const char *path);
/* Its tracks, valid until its close, and how many; a track the host has no MIME type for isn't there. */
int media_extractor_tracks(struct media_extractor *extractor, const struct media_track_format **formats);
/* A reading of track index from its start, apart from any other. NULL: the file can't be read any more. */
struct media_track *media_track_open(struct media_extractor *extractor, int index);
/* The next sample is the sync sample before, after or nearest to time_us, never
 * MEDIA_PLAYER_SEEK_CLOSEST. No sync sample before it: the first; none after it: the track's end. */
void media_track_seek(struct media_track *track, int64_t time_us, enum media_player_seek_mode mode);
struct media_sample {
	const void *data; // until the track's next call
	size_t size;
	int64_t time_us; // when it is shown or heard; 0 for one from before the start
	bool sync;       // decodes without the ones before it
};
enum media_track_result {
	MEDIA_TRACK_SAMPLE,
	MEDIA_TRACK_END,   // or a part that can't be read
	MEDIA_TRACK_LATER, // the host doesn't let it read now; the place is kept for the next call
};
/* The next sample in decode order. H.264's and HEVC's units have start codes, AAC no ADTS header. */
enum media_track_result media_track_read(struct media_track *track, struct media_sample *sample);
void media_track_close(struct media_track *track);
/* From any thread, beside another call: one that waits for the host to read again ends with
 * MEDIA_TRACK_LATER, and later ones don't wait. */
void media_extractor_cancel(struct media_extractor *extractor);
/* After its tracks' close. */
void media_extractor_close(struct media_extractor *extractor);

/* What a local file says of itself, for MediaMetadataRetriever; NULL or 0: nothing known. Text is UTF-8. */
struct media_metadata {
	const char *mime; // the file's, as "audio/mp4" or "video/webm"
	const char *title, *artist, *album, *album_artist;
	const char *genre; // its name, or its ID3 number
	const char *year;  // or the whole date the file has; ID3's is cut to the year
	const char *track; // "3", or "3/12" when it says of how many
	int64_t duration_us; // the longest track's
	int64_t bit_rate;    // a file's with one track, a sound; else 0
	bool audio, video;
	int width, height, rotation; // the video's; it is shown turned clockwise by 0, 90, 180 or 270 degrees
	const void *picture; // the cover, an image file
	size_t picture_size;
};
/* NULL: nothing the host takes apart. */
struct media_metadata *media_metadata_open(const char *path);
void media_metadata_close(struct media_metadata *metadata);

/* The session: how Dine's sound goes with the host's other apps' (iOS: AVAudioSession's category).
 * MIX: alongside theirs, under the ringer switch; TAKE: theirs stops; DUCK: theirs gets quieter.
 * recording: an input stream captures. Interruptions come through atl_upcall_media_interruption. */
enum media_session_policy {
	MEDIA_SESSION_MIX,
	MEDIA_SESSION_TAKE,
	MEDIA_SESSION_DUCK,
};
void media_session_set(enum media_session_policy policy, bool recording);
enum media_session_take {
	/* The interruption goes on. */
	MEDIA_SESSION_KEPT,
	/* The activation ended it: its end, without should_resume, came through
	 * atl_upcall_media_interruption first; policy is the session's. */
	MEDIA_SESSION_TAKEN,
	/* None was on: its end came already. */
	MEDIA_SESSION_NONE,
};
/* A focus request's during a host interruption, as ATLAudioFocus last heard of it: the activation
 * `policy` needs, as a host app's play would do. Waits for that activation only. */
enum media_session_take media_session_try(enum media_session_policy policy, bool recording);

/* Speech: the host's synthesizer, which plays what it says itself, under the session. One speech per
 * app; several take turns. A speech's calls never overlap. */
struct media_speech;
struct media_speech_voice {
	char *id;
	char *language; // BCP 47
	int quality;    // Voice.QUALITY_*
	bool preferred; // the host's own choice among its language's voices
};
struct media_speech_params {
	const char *voice; // a media_speech_voice id
	int rate, pitch;   // percent of the voice's own
	float volume;      // 0 to 1
};
/* Connects, for at most 5 s, and gives the voices as malloc'd strings in a malloc'd array, the
 * caller's to free. NULL: the host can't speak. Events come through atl_upcall_media_speech(owner). */
struct media_speech *media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices);
/* Says text, which holds more than white space, once the one before ended or was stopped. False:
 * it isn't said, and no event comes. */
bool media_speech_say(struct media_speech *speech, uint64_t utterance, const char *text, const struct media_speech_params *params);
/* Cuts off what it says. An event of that utterance may still come. */
void media_speech_stop(struct media_speech *speech);
/* False once the host's side is gone: no event comes any more. */
bool media_speech_alive(struct media_speech *speech);
/* Cuts off what it says and frees the speech; no event comes once it returned. */
void media_speech_close(struct media_speech *speech);

/* The output's level, 0 to 1. */
float media_volume_get(void);
/* Sets it, where the host lets apps. */
void media_volume_set(float level);

#endif
