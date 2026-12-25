/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define STB_VORBIS_HEADER_ONLY
#include "stb_vorbis.c"

#include "src/backends/media/ios/setup.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

/* A thread per player decodes into a media_out stream; only it touches the decoder. */

#define AHEAD_MS 200
#define CHUNK 1024
#define END_POLL_NS 5000000
#define NO_SEEK -1

struct media_ios_vorbis {
	uint64_t token;
	FILE *file;

	pthread_mutex_t lock;
	pthread_cond_t changed;
	// under lock, as the rest
	bool playing, held, loop, completed, closing;
	float left, right;
	int64_t want; // the frame to seek to, or NO_SEEK
	bool tell;    // the seek gets a SEEKED
	struct media_out *out; // NULL until prepared
	int rate, channels;
	int64_t total; // the file's frames
	// the source's frame from was next when the stream had played played_from; written since then,
	// a loop's rounds counted on
	int64_t from;
	uint64_t played_from;
	int64_t written;
	bool eof;
};

// under lock
static void run_output(struct media_ios_vorbis *v)
{
	if (v->out)
		(v->playing && !v->held ? media_out_start : media_out_pause)(v->out);
	pthread_cond_signal(&v->changed);
}

// under lock: the source's frame that plays, a loop's rounds counted on
static int64_t place(struct media_ios_vorbis *v)
{
	return v->from + (int64_t)(media_out_played(v->out) - v->played_from);
}

// under lock
static void seek_to(struct media_ios_vorbis *v, int64_t frame, bool tell)
{
	v->want = frame;
	v->tell = tell;
	v->completed = false;
	pthread_cond_signal(&v->changed);
}

static void fail(struct media_ios_vorbis *v, enum media_player_error error)
{
	atl_upcall_media_player(v->token, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN, error);
}

// an Ogg file's first packet, after its page's header and segment table
static bool holds_vorbis(FILE *file)
{
	unsigned char page[27 + 255 + 7];
	size_t got = fread(page, 1, sizeof(page), file);
	rewind(file);
	size_t packet = 27 + (got > 26 ? page[26] : 0);
	return got >= packet + 7 && !memcmp(page + packet, "\x01vorbis", 7);
}

// under lock, let go meanwhile
static void take_seek(struct media_ios_vorbis *v, stb_vorbis *decoder)
{
	int64_t to = v->want < v->total ? v->want : v->total;
	bool tell = v->tell;
	v->want = NO_SEEK;
	media_out_flush(v->out);
	v->from = to;
	v->played_from = media_out_played(v->out);
	v->written = 0;
	v->eof = to == v->total;
	pthread_mutex_unlock(&v->lock);
	if (to < v->total)
		stb_vorbis_seek(decoder, (unsigned)to);
	pthread_mutex_lock(&v->lock);
	if (tell)
		atl_upcall_media_player(v->token, MEDIA_PLAYER_SEEKED, 0, 0);
}

// under lock: the rest plays out, then the end is told
static void play_out(struct media_ios_vorbis *v)
{
	if (!v->playing || v->held || v->completed) {
		pthread_cond_wait(&v->changed, &v->lock);
	} else if (place(v) >= v->from + v->written) {
		v->completed = true;
		v->playing = false;
		media_out_pause(v->out);
		atl_upcall_media_player(v->token, MEDIA_PLAYER_COMPLETED, 0, 0);
	} else {
		struct timespec poll = {0, END_POLL_NS};
		pthread_cond_timedwait_relative_np(&v->changed, &v->lock, &poll);
	}
}

static void play(struct media_ios_vorbis *v, stb_vorbis *decoder)
{
	short pcm[CHUNK * 2];
	int frames = 0, at = 0;
	pthread_mutex_lock(&v->lock);
	while (!v->closing) {
		if (v->want != NO_SEEK) {
			frames = at = 0;
			take_seek(v, decoder);
		} else if (at < frames) {
			int n = media_out_write(v->out, pcm + at * v->channels, frames - at);
			at += n;
			v->written += n;
			if (at == frames)
				continue;
			if (v->playing && !v->held) {
				pthread_mutex_unlock(&v->lock);
				media_out_wait(v->out, AHEAD_MS / 4);
				pthread_mutex_lock(&v->lock);
			} else {
				pthread_cond_wait(&v->changed, &v->lock);
			}
		} else if (v->eof && v->loop && v->total > 0) {
			v->eof = false;
			pthread_mutex_unlock(&v->lock);
			stb_vorbis_seek_start(decoder);
			pthread_mutex_lock(&v->lock);
		} else if (v->eof) {
			play_out(v);
		} else {
			pthread_mutex_unlock(&v->lock);
			frames = stb_vorbis_get_samples_short_interleaved(decoder, v->channels, pcm, CHUNK * v->channels);
			at = 0;
			pthread_mutex_lock(&v->lock);
			if (frames == 0) {
				v->eof = true;
				// a file cut short has fewer than its last page says
				if (v->want == NO_SEEK && v->from + v->written < v->total)
					v->total = v->from + v->written;
			}
		}
	}
	pthread_mutex_unlock(&v->lock);
}

static void *main_of(void *data)
{
	struct media_ios_vorbis *v = data;
	pthread_setname_np("media vorbis");
	int error;
	stb_vorbis *decoder = NULL;
	if (!holds_vorbis(v->file)) {
		fail(v, MEDIA_PLAYER_ERROR_UNSUPPORTED);
		fclose(v->file);
	} else if (!(decoder = stb_vorbis_open_file(v->file, true, &error, NULL))) {
		fail(v, MEDIA_PLAYER_ERROR_MALFORMED); // the failed open closed the file
	} else {
		stb_vorbis_info info = stb_vorbis_get_info(decoder);
		int64_t total = stb_vorbis_stream_length_in_samples(decoder);
		// the decoder mixes more than two down
		int channels = info.channels > 1 ? 2 : 1;
		int rate = (int)info.sample_rate;
		struct media_out *out = media_out_open(rate, channels, MEDIA_ENCODING_PCM_16, rate * AHEAD_MS / 1000);
		if (!out) {
			fail(v, MEDIA_PLAYER_ERROR_UNSUPPORTED);
		} else {
			pthread_mutex_lock(&v->lock);
			v->out = out;
			v->rate = rate;
			v->channels = channels;
			v->total = total;
			media_out_gain(out, v->left, v->right);
			pthread_mutex_unlock(&v->lock);
			atl_upcall_media_player(v->token, MEDIA_PLAYER_PREPARED, (int)(total * 1000 / rate), 1);
			play(v, decoder);
		}
		stb_vorbis_close(decoder);
	}
	pthread_mutex_lock(&v->lock);
	while (!v->closing)
		pthread_cond_wait(&v->changed, &v->lock);
	pthread_mutex_unlock(&v->lock);
	if (v->out)
		media_out_close(v->out);
	pthread_mutex_destroy(&v->lock);
	pthread_cond_destroy(&v->changed);
	free(v);
	return NULL;
}

struct media_ios_vorbis *media_ios_vorbis_open(uint64_t token, FILE *file, bool held)
{
	struct media_ios_vorbis *v = calloc(1, sizeof(*v));
	if (!v)
		abort();
	*v = (struct media_ios_vorbis){.token = token, .file = file, .held = held, .left = 1, .right = 1, .want = NO_SEEK};
	pthread_mutex_init(&v->lock, NULL);
	pthread_cond_init(&v->changed, NULL);
	pthread_t thread;
	if (pthread_create(&thread, NULL, main_of, v))
		abort();
	pthread_detach(thread);
	return v;
}

void media_ios_vorbis_start(struct media_ios_vorbis *v)
{
	pthread_mutex_lock(&v->lock);
	if (v->completed)
		seek_to(v, 0, false);
	v->playing = true;
	run_output(v);
	pthread_mutex_unlock(&v->lock);
}

void media_ios_vorbis_pause(struct media_ios_vorbis *v)
{
	pthread_mutex_lock(&v->lock);
	v->playing = false;
	run_output(v);
	pthread_mutex_unlock(&v->lock);
}

void media_ios_vorbis_hold(struct media_ios_vorbis *v, bool held)
{
	pthread_mutex_lock(&v->lock);
	v->held = held;
	run_output(v);
	pthread_mutex_unlock(&v->lock);
}

void media_ios_vorbis_seek(struct media_ios_vorbis *v, int ms)
{
	pthread_mutex_lock(&v->lock);
	seek_to(v, (int64_t)ms * v->rate / 1000, true);
	pthread_mutex_unlock(&v->lock);
}

void media_ios_vorbis_loop(struct media_ios_vorbis *v, bool loop)
{
	pthread_mutex_lock(&v->lock);
	v->loop = loop;
	// the next round's frames are queued already: they go, and the rest of this one comes again
	if (!loop && v->out && v->total > 0 && v->want == NO_SEEK) {
		int64_t at = place(v), end = (at / v->total + 1) * v->total, queued = v->from + v->written;
		// at the end and not eof: the decoder is back at the start
		if (queued > end || (queued == end && !v->eof))
			seek_to(v, at % v->total, false);
	}
	pthread_cond_signal(&v->changed);
	pthread_mutex_unlock(&v->lock);
}

void media_ios_vorbis_gain(struct media_ios_vorbis *v, float left, float right)
{
	pthread_mutex_lock(&v->lock);
	v->left = left;
	v->right = right;
	if (v->out)
		media_out_gain(v->out, left, right);
	pthread_mutex_unlock(&v->lock);
}

int media_ios_vorbis_position(struct media_ios_vorbis *v)
{
	pthread_mutex_lock(&v->lock);
	int64_t at = 0;
	if (v->out) {
		at = v->completed ? v->total : v->want != NO_SEEK ? v->want : place(v);
		if (at > v->total)
			at = v->total > 0 ? at % v->total : 0;
		at = at * 1000 / v->rate;
	}
	pthread_mutex_unlock(&v->lock);
	return (int)at;
}

void media_ios_vorbis_close(struct media_ios_vorbis *v)
{
	pthread_mutex_lock(&v->lock);
	v->playing = false;
	run_output(v);
	v->closing = true;
	pthread_mutex_unlock(&v->lock);
}
