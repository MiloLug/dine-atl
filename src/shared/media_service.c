/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from frameworks/av
 * media/libaudioclient/AudioTrack.cpp and AudioTrackShared.cpp at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "src/slots/loop.h"

#include "media_hooks.h"
#include "media_service.h"
#include "upcall.h"

#define MIN_LOOP 16 // AudioTrack.cpp's: the shortest static loop
#define WAIT_MS 10 // how soon a blocked write or read sees a stop, a release or its app's end

/* What tracks and recorders share: their life. A stream closes once the handle is closing and no
 * call uses it outside the lock; the handle goes once its references and those calls are gone. */
struct handle {
	struct atl_app *app;
	struct handle *next; // in its service list, under lock, until the release or the app's end
	bool listed;         // under lock
	pthread_mutex_t lock; // what follows, the subtype's state, and every call on its stream
	pthread_mutex_t turn; // a whole write or read
	int refs;   // the creator's until the release, and the holds
	int users;  // calls waiting on the stream outside lock, and the feeder
	bool closing;
	unsigned interrupts; // a pause or stop: a blocked write or read returns
	void *stream;        // NULL once closed
	void (*close_stream)(void *stream);
};

enum track_state { STOPPED, STARTED, PAUSED };

// where a static track plays: its place in the frames, and the loops it still plays (-1: for ever)
struct place {
	int position;
	int loops;
};

struct media_track {
	struct handle h;
	enum track_state state;
	int frame_bytes;
	float left, right, duck;
	bool is_static;
	char *data;
	int frames;
	int loop_start, loop_end;
	// feeding began at base, when the stream had played base_played; fed frames since
	struct place base;
	uint64_t base_played, fed;
	bool feeder;
	pthread_cond_t changed; // the feeder's wake-up
};

struct media_recorder {
	struct handle h;
	bool recording;
	int frame_bytes;
};

struct media_service_sound {
	struct atl_app *app;
	struct media_service_sound *next;
	bool listed; // until the unload or the app's end
	uint64_t token, key;
	struct media_sound *sound; // NULL until the load returned, and once its app ended
	enum media_service_sound_state state;
};

struct media_service_voice {
	struct atl_app *app;
	struct media_service_voice *next;
	bool listed;
	struct media_voice *voice; // NULL once its app ended
};

struct duck {
	struct atl_app *app;
	float factor;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct handle *tracks, *recorders; // under lock, as the rest
static struct media_service_sound *sounds;
static pthread_mutex_t voice_lock = PTHREAD_MUTEX_INITIALIZER; // voices and their calls, before lock
static struct media_service_voice *voices;
static uint64_t last_token;
static struct duck *ducks;
static int n_ducks;
// never shrinks; a pointer here names its ended app only because no atl_app is ever freed
static struct atl_app **ended_apps;
static int n_ended_apps;

static bool ended(struct atl_app *app)
{
	for (int i = 0; i < n_ended_apps; i++) {
		if (ended_apps[i] == app)
			return true;
	}
	return false;
}

static float duck_of(struct atl_app *app)
{
	for (int i = 0; i < n_ducks; i++) {
		if (ducks[i].app == app)
			return ducks[i].factor;
	}
	return 1;
}

// under lock: in front of list, or false when its app ended
static bool list_add(struct handle **list, struct handle *h)
{
	if (ended(h->app))
		return false;
	h->next = *list;
	*list = h;
	h->listed = true;
	return true;
}

// under lock
static void list_remove(struct handle **list, struct handle *h)
{
	if (!h->listed)
		return;
	for (struct handle **at = list; *at; at = &(*at)->next) {
		if (*at == h) {
			*at = h->next;
			break;
		}
	}
	h->listed = false;
}

static void handle_init(struct handle *h, struct atl_app *app, void *stream, void (*close_stream)(void *))
{
	h->app = app;
	h->refs = 1;
	h->stream = stream;
	h->close_stream = close_stream;
	pthread_mutex_init(&h->lock, NULL);
	pthread_mutex_init(&h->turn, NULL);
}

static void handle_free(struct handle *h, bool is_track)
{
	pthread_mutex_destroy(&h->lock);
	pthread_mutex_destroy(&h->turn);
	if (is_track) {
		struct media_track *track = (struct media_track *)h;
		pthread_cond_destroy(&track->changed);
		free(track->data);
	}
	free(h);
}

// holds h->lock and lets it go: closes the stream as its last user left a closing handle, and
// frees the handle as its last reference and user went
static void handle_unlock(struct handle *h, bool is_track)
{
	void *stream = NULL;
	if (h->closing && h->users == 0 && h->stream) {
		stream = h->stream;
		h->stream = NULL;
	}
	bool gone = h->refs == 0 && h->users == 0;
	// unless gone, another thread's drop may free h once it's unlocked
	void (*close_stream)(void *) = h->close_stream;
	pthread_mutex_unlock(&h->lock);
	if (stream)
		close_stream(stream);
	if (gone)
		handle_free(h, is_track);
}

static void handle_hold(struct handle *h)
{
	pthread_mutex_lock(&h->lock);
	h->refs++;
	pthread_mutex_unlock(&h->lock);
}

static void handle_drop(struct handle *h, bool is_track)
{
	pthread_mutex_lock(&h->lock);
	h->refs--;
	handle_unlock(h, is_track);
}

static void stream_silence(struct handle *h, bool is_track);

// under h->lock: calls return from now on, and the stream closes with its last user
static void handle_close(struct handle *h, bool is_track)
{
	if (h->closing)
		return;
	h->closing = true;
	if (h->stream)
		stream_silence(h, is_track);
}

static void handle_release(struct handle **list, struct handle *h, bool is_track)
{
	pthread_mutex_lock(&lock);
	list_remove(list, h);
	pthread_mutex_unlock(&lock);
	pthread_mutex_lock(&h->lock);
	handle_close(h, is_track);
	h->refs--;
	handle_unlock(h, is_track);
}

static void close_out(void *stream)
{
	atl_media_out_close(stream);
}

static void close_in(void *stream)
{
	atl_media_in_close(stream);
}

static void stream_silence(struct handle *h, bool is_track)
{
	if (is_track) {
		struct media_track *track = (struct media_track *)h;
		atl_media_out_pause(h->stream);
		atl_media_out_flush(h->stream);
		pthread_cond_broadcast(&track->changed);
	} else {
		atl_media_in_stop(h->stream);
	}
}

/* Copyright (C) 2008 The Android Open Source Project */
// StaticAudioTrackServerProxy::releaseBuffer's steps, frames of them from at
static struct place advance(const struct media_track *track, struct place at, uint64_t frames)
{
	if (at.loops != 0 && at.position < track->loop_end) {
		uint64_t to_end = track->loop_end - at.position;
		if (frames < to_end)
			return (struct place){at.position + (int)frames, at.loops};
		frames -= to_end;
		at.position = track->loop_start;
		if (at.loops > 0)
			at.loops--;
		uint64_t length = track->loop_end - track->loop_start;
		if (at.loops < 0)
			return (struct place){at.position + (int)(frames % length), at.loops};
		uint64_t wraps = frames / length < (uint64_t)at.loops ? frames / length : (uint64_t)at.loops;
		frames -= wraps * length;
		at.loops -= (int)wraps;
		if (at.loops > 0)
			return (struct place){at.position + (int)frames, at.loops};
	}
	uint64_t left = track->frames - at.position;
	at.position = frames < left ? at.position + (int)frames : track->frames;
	return at;
}

// the frames from at to where the stream must jump: the loop's end, else the buffer's
static int run_from(const struct media_track *track, struct place at)
{
	int end = at.loops != 0 && at.position < track->loop_end ? track->loop_end : track->frames;
	return end - at.position;
}

// under the track's lock
static struct place played_place(struct media_track *track)
{
	uint64_t played = track->h.stream ? atl_media_out_played(track->h.stream) - track->base_played : 0;
	return advance(track, track->base, played < track->fed ? played : track->fed);
}

// under the track's lock: feeding begins again at at, what it fed ahead dropped
static void rebase(struct media_track *track, struct place at)
{
	track->base = at;
	track->fed = 0;
	if (track->h.stream) {
		atl_media_out_flush(track->h.stream);
		track->base_played = atl_media_out_played(track->h.stream);
	}
	pthread_cond_broadcast(&track->changed);
}

static void *feed(void *arg)
{
	struct media_track *track = arg;
	struct handle *h = &track->h;
	pthread_mutex_lock(&h->lock);
	while (!h->closing) {
		struct place at = advance(track, track->base, track->fed);
		int run = run_from(track, at);
		if (track->state == STOPPED || run == 0) {
			pthread_cond_wait(&track->changed, &h->lock);
			continue;
		}
		int n = atl_media_out_write(h->stream, track->data + (size_t)at.position * track->frame_bytes, run);
		track->fed += n;
		if (n < run && track->state == PAUSED) {
			pthread_cond_wait(&track->changed, &h->lock);
		} else if (n < run) {
			void *stream = h->stream;
			pthread_mutex_unlock(&h->lock);
			atl_media_out_wait(stream, WAIT_MS);
			pthread_mutex_lock(&h->lock);
		}
	}
	h->users--;
	handle_unlock(h, true);
	return NULL;
}

static int bytes_of(enum media_encoding encoding)
{
	return encoding == MEDIA_ENCODING_PCM_FLOAT ? 4 : 2;
}

// under the track's lock
static void apply_gain(struct media_track *track)
{
	if (track->h.stream)
		atl_media_out_gain(track->h.stream, track->left * track->duck, track->right * track->duck);
}

struct media_track *media_service_track_open(struct atl_app *app, int rate, int channels, enum media_encoding encoding,
                                             int frames, bool is_static)
{
	if (rate <= 0 || channels < 1 || channels > MEDIA_MAX_CHANNELS || frames <= 0)
		return NULL;
	// a static track's stream holds 40 ms: enough ahead of the device, little to drop at a jump
	int buffer = is_static ? (rate / 25 > 0 ? rate / 25 : 1) : frames;
	struct media_out *out = atl_media_out_open(rate, channels, encoding, buffer);
	if (!out)
		return NULL;
	struct media_track *track = calloc(1, sizeof(*track));
	if (!track)
		abort();
	handle_init(&track->h, app, out, close_out);
	track->frame_bytes = channels * bytes_of(encoding);
	track->left = track->right = 1;
	track->is_static = is_static;
	pthread_cond_init(&track->changed, NULL);
	if (is_static) {
		track->frames = frames;
		track->data = calloc(frames, track->frame_bytes);
		if (!track->data)
			abort();
	}
	pthread_mutex_lock(&lock);
	track->duck = duck_of(app);
	bool added = list_add(&tracks, &track->h);
	pthread_mutex_unlock(&lock);
	if (!added) {
		atl_media_out_close(out);
		handle_free(&track->h, true);
		return NULL;
	}
	pthread_mutex_lock(&track->h.lock);
	if (track->duck != 1)
		apply_gain(track);
	pthread_mutex_unlock(&track->h.lock);
	return track;
}

void media_service_track_hold(struct media_track *track)
{
	handle_hold(&track->h);
}

void media_service_track_drop(struct media_track *track)
{
	handle_drop(&track->h, true);
}

/* Copyright (C) 2008 The Android Open Source Project */
// AudioTrack::write and obtainBuffer: waits only while started; a pause or stop ends the wait
int media_service_track_write(struct media_track *track, const void *data, int frames, bool blocking)
{
	struct handle *h = &track->h;
	if (frames <= 0 || track->is_static)
		return 0;
	pthread_mutex_lock(&h->turn);
	pthread_mutex_lock(&h->lock);
	unsigned interrupts = h->interrupts;
	int done = 0;
	while (!h->closing && h->interrupts == interrupts) {
		int n = atl_media_out_write(h->stream, (const char *)data + (size_t)done * track->frame_bytes, frames - done);
		done += n;
		if (done == frames || !blocking || track->state != STARTED)
			break;
		// a short count: the stream is full until its next period
		void *stream = h->stream;
		h->users++;
		pthread_mutex_unlock(&h->lock);
		atl_media_out_wait(stream, WAIT_MS);
		pthread_mutex_lock(&h->lock);
		h->users--;
	}
	pthread_mutex_unlock(&h->turn);
	handle_unlock(h, true);
	return done;
}

int media_service_track_load(struct media_track *track, const void *data, int frames)
{
	if (!track->is_static || frames <= 0)
		return 0;
	int copied = frames < track->frames ? frames : track->frames;
	pthread_mutex_lock(&track->h.lock);
	memcpy(track->data, data, (size_t)copied * track->frame_bytes);
	pthread_mutex_unlock(&track->h.lock);
	return copied;
}

void media_service_track_start(struct media_track *track)
{
	struct handle *h = &track->h;
	pthread_mutex_lock(&h->lock);
	if (!h->closing && track->state != STARTED) {
		track->state = STARTED;
		atl_media_out_start(h->stream);
		if (track->is_static && !track->feeder) {
			pthread_t thread;
			h->users++;
			if (pthread_create(&thread, NULL, feed, track)) {
				h->users--;
			} else {
				pthread_detach(thread);
				track->feeder = true;
			}
		}
		pthread_cond_broadcast(&track->changed);
	}
	pthread_mutex_unlock(&h->lock);
}

void media_service_track_pause(struct media_track *track)
{
	struct handle *h = &track->h;
	pthread_mutex_lock(&h->lock);
	if (!h->closing && track->state == STARTED) {
		track->state = PAUSED;
		h->interrupts++;
		atl_media_out_pause(h->stream);
	}
	pthread_mutex_unlock(&h->lock);
}

/* Copyright (C) 2008 The Android Open Source Project */
void media_service_track_stop(struct media_track *track)
{
	struct handle *h = &track->h;
	pthread_mutex_lock(&h->lock);
	if (!h->closing && track->state != STOPPED) {
		track->state = STOPPED;
		h->interrupts++;
		if (track->is_static) {
			// AOSP's server stops a static track at once; its client clears place and loop count
			atl_media_out_pause(h->stream);
			rebase(track, (struct place){0, 0});
		} else {
			atl_media_out_stop(h->stream);
		}
	}
	pthread_mutex_unlock(&h->lock);
}

void media_service_track_flush(struct media_track *track)
{
	struct handle *h = &track->h;
	pthread_mutex_lock(&h->lock);
	if (!h->closing && !track->is_static && track->state != STARTED)
		atl_media_out_flush(h->stream);
	pthread_mutex_unlock(&h->lock);
}

uint64_t media_service_track_played(struct media_track *track)
{
	pthread_mutex_lock(&track->h.lock);
	uint64_t played = track->h.stream ? atl_media_out_played(track->h.stream) : 0;
	pthread_mutex_unlock(&track->h.lock);
	return played;
}

int media_service_track_frames(struct media_track *track)
{
	pthread_mutex_lock(&track->h.lock);
	int frames = track->h.stream ? atl_media_out_frames(track->h.stream) : 0;
	pthread_mutex_unlock(&track->h.lock);
	return frames;
}

bool media_service_track_timestamp(struct media_track *track, uint64_t *frame, int64_t *time_ns)
{
	pthread_mutex_lock(&track->h.lock);
	bool heard = track->h.stream && atl_media_out_timestamp(track->h.stream, frame, time_ns);
	pthread_mutex_unlock(&track->h.lock);
	return heard;
}

void media_service_track_volume(struct media_track *track, float left, float right)
{
	pthread_mutex_lock(&track->h.lock);
	track->left = left;
	track->right = right;
	apply_gain(track);
	pthread_mutex_unlock(&track->h.lock);
}

int media_service_track_position(struct media_track *track)
{
	if (!track->is_static)
		return 0;
	pthread_mutex_lock(&track->h.lock);
	int position = played_place(track).position;
	pthread_mutex_unlock(&track->h.lock);
	return position;
}

/* Copyright (C) 2008 The Android Open Source Project */
bool media_service_track_set_position(struct media_track *track, int position)
{
	if (!track->is_static || position < 0 || position > track->frames)
		return false;
	pthread_mutex_lock(&track->h.lock);
	struct place at = played_place(track);
	at.position = position;
	if (position >= track->loop_end)
		at.loops = 0; // no ongoing loop is possible past its end
	rebase(track, at);
	pthread_mutex_unlock(&track->h.lock);
	return true;
}

/* Copyright (C) 2008 The Android Open Source Project */
bool media_service_track_set_loop(struct media_track *track, int start, int end, int count)
{
	if (!track->is_static)
		return false;
	if (count != 0 && !(count >= -1 && start >= 0 && start < end && end <= track->frames && end - start >= MIN_LOOP))
		return false;
	pthread_mutex_lock(&track->h.lock);
	struct place at = played_place(track);
	track->loop_start = start;
	track->loop_end = end;
	// as AOSP, a place at or past the loop's end restarts at its start
	if (count != 0 && at.position >= end)
		at.position = start;
	at.loops = count;
	rebase(track, at);
	pthread_mutex_unlock(&track->h.lock);
	return true;
}

void media_service_track_release(struct media_track *track)
{
	handle_release(&tracks, &track->h, true);
}

void media_service_app_duck(struct atl_app *app, float factor)
{
	pthread_mutex_lock(&lock);
	int i = 0;
	while (i < n_ducks && ducks[i].app != app)
		i++;
	if (factor == 1) {
		if (i < n_ducks)
			ducks[i] = ducks[--n_ducks];
	} else {
		if (i == n_ducks) {
			struct duck *grown = realloc(ducks, (n_ducks + 1) * sizeof(*grown));
			if (!grown)
				abort();
			ducks = grown;
			n_ducks++;
		}
		ducks[i] = (struct duck){app, factor};
	}
	for (struct handle *h = tracks; h; h = h->next) {
		if (h->app != app)
			continue;
		struct media_track *track = (struct media_track *)h;
		pthread_mutex_lock(&h->lock);
		track->duck = factor;
		apply_gain(track);
		pthread_mutex_unlock(&h->lock);
	}
	pthread_mutex_unlock(&lock);
}

float media_service_app_duck_factor(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	float factor = duck_of(app);
	pthread_mutex_unlock(&lock);
	return factor;
}

bool media_service_app_ended(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	bool gone = ended(app);
	pthread_mutex_unlock(&lock);
	return gone;
}

struct media_recorder *media_service_recorder_open(struct atl_app *app, int rate, int channels,
                                                   enum media_encoding encoding, int frames)
{
	if (rate <= 0 || channels < 1 || channels > MEDIA_MAX_CHANNELS || frames <= 0)
		return NULL;
	struct media_in *in = atl_media_in_open(rate, channels, encoding, frames);
	if (!in)
		return NULL;
	struct media_recorder *recorder = calloc(1, sizeof(*recorder));
	if (!recorder)
		abort();
	handle_init(&recorder->h, app, in, close_in);
	recorder->frame_bytes = channels * bytes_of(encoding);
	pthread_mutex_lock(&lock);
	bool added = list_add(&recorders, &recorder->h);
	pthread_mutex_unlock(&lock);
	if (!added) {
		atl_media_in_close(in);
		handle_free(&recorder->h, false);
		return NULL;
	}
	return recorder;
}

void media_service_recorder_hold(struct media_recorder *recorder)
{
	handle_hold(&recorder->h);
}

void media_service_recorder_drop(struct media_recorder *recorder)
{
	handle_drop(&recorder->h, false);
}

int media_service_recorder_read(struct media_recorder *recorder, void *data, int frames, bool blocking)
{
	struct handle *h = &recorder->h;
	if (frames <= 0)
		return 0;
	pthread_mutex_lock(&h->turn);
	pthread_mutex_lock(&h->lock);
	unsigned interrupts = h->interrupts;
	int done = 0;
	while (!h->closing && h->interrupts == interrupts) {
		int n = atl_media_in_read(h->stream, (char *)data + (size_t)done * recorder->frame_bytes, frames - done);
		done += n;
		if (done == frames || !blocking || !recorder->recording)
			break;
		void *stream = h->stream;
		h->users++;
		pthread_mutex_unlock(&h->lock);
		atl_media_in_wait(stream, WAIT_MS);
		pthread_mutex_lock(&h->lock);
		h->users--;
	}
	pthread_mutex_unlock(&h->turn);
	handle_unlock(h, false);
	return done;
}

void media_service_recorder_start(struct media_recorder *recorder)
{
	struct handle *h = &recorder->h;
	pthread_mutex_lock(&h->lock);
	if (!h->closing && !recorder->recording) {
		recorder->recording = true;
		atl_media_in_start(h->stream);
	}
	pthread_mutex_unlock(&h->lock);
}

void media_service_recorder_stop(struct media_recorder *recorder)
{
	struct handle *h = &recorder->h;
	pthread_mutex_lock(&h->lock);
	if (!h->closing && recorder->recording) {
		recorder->recording = false;
		h->interrupts++;
		atl_media_in_stop(h->stream);
	}
	pthread_mutex_unlock(&h->lock);
}

void media_service_recorder_release(struct media_recorder *recorder)
{
	handle_release(&recorders, &recorder->h, false);
}

struct media_service_sound *media_service_sound_load(struct atl_app *app, const char *path, uint64_t key)
{
	struct media_service_sound *sound = calloc(1, sizeof(*sound));
	if (!sound)
		abort();
	sound->app = app;
	sound->key = key;
	pthread_mutex_lock(&lock);
	if (!app || ended(app)) {
		pthread_mutex_unlock(&lock);
		free(sound);
		return NULL;
	}
	sound->token = ++last_token;
	sound->next = sounds;
	sounds = sound;
	sound->listed = true;
	pthread_mutex_unlock(&lock);
	// not under lock: a backend may call atl_upcall_media_sound_loaded before it returns
	struct media_sound *loaded = atl_media_sound_load(path, sound->token);
	pthread_mutex_lock(&lock);
	bool keep = sound->listed;
	if (keep)
		sound->sound = loaded;
	pthread_mutex_unlock(&lock);
	if (!keep)
		atl_media_sound_unload(loaded);
	return sound;
}

struct delivery {
	struct atl_app *app;
	uint64_t key;
	bool ok;
};

static void deliver(void *data)
{
	struct delivery *delivery = data;
	media_service_sound_loaded(delivery->app, delivery->key, delivery->ok);
	free(delivery);
}

void atl_upcall_media_sound_loaded(uint64_t token, bool ok)
{
	struct delivery *delivery = NULL;
	pthread_mutex_lock(&lock);
	for (struct media_service_sound *sound = sounds; sound; sound = sound->next) {
		if (sound->token == token) {
			sound->state = ok ? MEDIA_SERVICE_SOUND_LOADED : MEDIA_SERVICE_SOUND_FAILED;
			delivery = malloc(sizeof(*delivery));
			if (!delivery)
				abort();
			*delivery = (struct delivery){sound->app, sound->key, ok};
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (delivery && !loop_main_post(atl_app_loop(delivery->app), deliver, delivery))
		free(delivery);
}

enum media_service_sound_state media_service_sound_state(struct media_service_sound *sound)
{
	pthread_mutex_lock(&lock);
	enum media_service_sound_state state = sound->state;
	pthread_mutex_unlock(&lock);
	return state;
}

// under lock
static void sound_unlink(struct media_service_sound *sound)
{
	if (!sound->listed)
		return;
	for (struct media_service_sound **at = &sounds; *at; at = &(*at)->next) {
		if (*at == sound) {
			*at = sound->next;
			break;
		}
	}
	sound->listed = false;
}

void media_service_sound_unload(struct media_service_sound *sound)
{
	pthread_mutex_lock(&lock);
	sound_unlink(sound);
	struct media_sound *loaded = sound->sound;
	pthread_mutex_unlock(&lock);
	if (loaded)
		atl_media_sound_unload(loaded);
	free(sound);
}

struct media_service_voice *media_service_voice_play(struct media_service_sound *sound, float left, float right,
                                                     int loops, float rate)
{
	// under voice_lock until listed: an app's end takes its sounds and stops its voices under it
	pthread_mutex_lock(&voice_lock);
	pthread_mutex_lock(&lock);
	struct media_sound *loaded = sound->listed && sound->state == MEDIA_SERVICE_SOUND_LOADED ? sound->sound : NULL;
	pthread_mutex_unlock(&lock);
	struct media_voice *playing = loaded ? atl_media_voice_play(loaded, left, right, loops, rate) : NULL;
	struct media_service_voice *voice = NULL;
	if (playing) {
		voice = calloc(1, sizeof(*voice));
		if (!voice)
			abort();
		voice->app = sound->app;
		voice->voice = playing;
		voice->next = voices;
		voices = voice;
		voice->listed = true;
	}
	pthread_mutex_unlock(&voice_lock);
	return voice;
}

void media_service_voice_stop(struct media_service_voice *voice)
{
	pthread_mutex_lock(&voice_lock);
	if (voice->listed) {
		for (struct media_service_voice **at = &voices; *at; at = &(*at)->next) {
			if (*at == voice) {
				*at = voice->next;
				break;
			}
		}
	}
	if (voice->voice)
		atl_media_voice_stop(voice->voice);
	pthread_mutex_unlock(&voice_lock);
	free(voice);
}

void media_service_voice_pause(struct media_service_voice *voice)
{
	pthread_mutex_lock(&voice_lock);
	if (voice->voice)
		atl_media_voice_pause(voice->voice);
	pthread_mutex_unlock(&voice_lock);
}

void media_service_voice_resume(struct media_service_voice *voice)
{
	pthread_mutex_lock(&voice_lock);
	if (voice->voice)
		atl_media_voice_resume(voice->voice);
	pthread_mutex_unlock(&voice_lock);
}

void media_service_voice_gain(struct media_service_voice *voice, float left, float right)
{
	pthread_mutex_lock(&voice_lock);
	if (voice->voice)
		atl_media_voice_gain(voice->voice, left, right);
	pthread_mutex_unlock(&voice_lock);
}

void media_service_voice_rate(struct media_service_voice *voice, float rate)
{
	pthread_mutex_lock(&voice_lock);
	if (voice->voice)
		atl_media_voice_rate(voice->voice, rate);
	pthread_mutex_unlock(&voice_lock);
}

void media_service_voice_loops(struct media_service_voice *voice, int loops)
{
	pthread_mutex_lock(&voice_lock);
	if (voice->voice)
		atl_media_voice_loops(voice->voice, loops);
	pthread_mutex_unlock(&voice_lock);
}

bool media_service_voice_active(struct media_service_voice *voice)
{
	pthread_mutex_lock(&voice_lock);
	bool active = voice->voice && atl_media_voice_active(voice->voice);
	pthread_mutex_unlock(&voice_lock);
	return active;
}

// under lock: takes app's handles out of list, each held, chained through next
static struct handle *take_handles(struct handle **list, struct atl_app *app)
{
	struct handle *taken = NULL;
	for (struct handle **at = list; *at;) {
		struct handle *h = *at;
		if (h->app != app) {
			at = &h->next;
			continue;
		}
		*at = h->next;
		h->listed = false;
		pthread_mutex_lock(&h->lock);
		h->refs++;
		pthread_mutex_unlock(&h->lock);
		h->next = taken;
		taken = h;
	}
	return taken;
}

static void end_handles(struct handle *taken, bool is_track)
{
	while (taken) {
		struct handle *h = taken;
		taken = h->next;
		pthread_mutex_lock(&h->lock);
		handle_close(h, is_track);
		h->refs--;
		handle_unlock(h, is_track);
	}
}

// backends' calls run after lock: an unload may wait for a load whose upcall takes it
void media_service_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	if (!ended(app)) {
		struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
		if (!grown)
			abort();
		ended_apps = grown;
		ended_apps[n_ended_apps++] = app;
	}
	for (int i = 0; i < n_ducks; i++) {
		if (ducks[i].app == app)
			ducks[i--] = ducks[--n_ducks];
	}
	struct handle *ending_tracks = take_handles(&tracks, app);
	struct handle *ending_recorders = take_handles(&recorders, app);
	pthread_mutex_unlock(&lock);

	end_handles(ending_tracks, true);
	end_handles(ending_recorders, false);
	pthread_mutex_lock(&voice_lock);
	pthread_mutex_lock(&lock);
	struct media_sound **unloads = NULL;
	int n_unloads = 0;
	for (struct media_service_sound **at = &sounds; *at;) {
		struct media_service_sound *sound = *at;
		if (sound->app != app) {
			at = &sound->next;
			continue;
		}
		*at = sound->next;
		sound->listed = false;
		if (sound->sound) {
			struct media_sound **grown = realloc(unloads, (n_unloads + 1) * sizeof(*grown));
			if (!grown)
				abort();
			unloads = grown;
			unloads[n_unloads++] = sound->sound;
			sound->sound = NULL;
		}
	}
	pthread_mutex_unlock(&lock);
	for (struct media_service_voice **at = &voices; *at;) {
		struct media_service_voice *voice = *at;
		if (voice->app != app) {
			at = &voice->next;
			continue;
		}
		*at = voice->next;
		voice->listed = false;
		atl_media_voice_stop(voice->voice);
		voice->voice = NULL;
	}
	pthread_mutex_unlock(&voice_lock);
	for (int i = 0; i < n_unloads; i++)
		atl_media_sound_unload(unloads[i]);
	free(unloads);
}
