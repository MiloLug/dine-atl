#include <gst/app/gstappsink.h>
#include <gst/audio/audio-format.h>
#include <gst/gst.h>
#include <libsoup/soup.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "src/shared/media_clock.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

/* A thread per player pulls GStreamer's frames and writes them to a media_out stream: only it touches
 * the pipeline, so no call waits for a source. */

#define AHEAD_MS 200 // the output's queue; a loop's seek back to the start fits in it
#define POLL_MS 20
// a local file that gives no first frame for this long is broken: a parser can push empty buffers
// without end for one cut before its data
#ifndef STALL_MS
#define STALL_MS 10000
#endif
// a URL that gives no first frame for this long: souphttpsrc's own timeouts miss a server that trickles
#ifndef REMOTE_STALL_MS
#define REMOTE_STALL_MS 60000
#endif
#define LENGTHLESS_MS 2000 // a picture without a length by then has none: no video
#define ERROR_STALL_MS 500 // after an error, no frame for this long is the end
#define JUMP_MS 100        // frames further than this from their place are a jump of the source
#define UNHEARD_MS 500     // longer than a device holds that never says how much
#define NO_SEEK -1
// an mp3 without its length gets one reckoned from its first 50 frames or so: until then more is
// decoded ahead, for so long
#define LENGTH_MS 300
#define LENGTH_BUFFERS 200
#define SINK_BUFFERS 8
#define BUFFERING_MS 1000  // a source whose buffering came no further for so long plays what it has

// from frame on, the output plays the source from ms at speed
struct marker {
	struct marker *next;
	uint64_t frame;
	double ms;
	float speed;
	bool loops; // the source's start again, for the loop
};

struct media_player {
	uint64_t token;
	char *uri;
	bool remote;
	char *user_agent;
	char **cookies;

	pthread_mutex_t lock;
	pthread_cond_t changed; // to the thread: a call changed what it does
	bool playing, loop, closing;
	float left, right, speed;
	bool retune; // plays on from the same place, after a change of what is queued already
	int64_t want_ms; // NO_SEEK: none
	enum media_player_seek_mode want_mode;
	bool tell;    // the seek under way, wanted or done, gets a SEEKED
	bool landing; // until its first frame came
	double target_ms;
	bool prepared, seekable, completed;
	int64_t duration_ms;
	struct media_out *out;
	struct media_clock *clock; // in place of out on a machine with no output device
	int rate, channels;
	uint64_t written;
	struct marker *first, *last;
	bool looping; // the source went back to its start, no frame came from there yet

	// the thread's own
	GstElement *pipeline, *sink;
	GstSample *sample;
	GstMapInfo map;
	int sample_frames, sample_at;
	bool undecoded;      // a stream has no decoder
	int64_t picture_at; // when the source turned out to have no sound
	int64_t silent_ms; // a source without sound: its length, played as silence
	bool eos, buffering;
	bool moved;          // frames came since the last seek
	int error;           // an enum media_player_error, 0: none
	int64_t frame_at;    // when the last frame came
	int64_t buffered_at; // when the source last told its buffering
	int64_t silent_at;   // when the last frames are heard, once the device has them; 0: it hasn't
	bool guessed;        // silent_at, as the device didn't say what it holds
	int percent;
	bool ranges;         // the server sends a part of the source when asked

	// from GStreamer's threads
	atomic_bool adaptive;    // HLS and its kind, which seek by segments
	_Atomic(GstPad *) video; // the pad of a source without sound
};

static int64_t now_ms(void)
{
	struct timespec now;
	clock_gettime(CLOCK_MONOTONIC, &now);
	return now.tv_sec * 1000LL + now.tv_nsec / 1000000;
}

/* The output. The calls are under lock. */

static bool has_output(struct media_player *p)
{
	return p->out || p->clock;
}

static void output_run(struct media_player *p, bool run)
{
	if (p->out)
		(run ? media_out_start : media_out_pause)(p->out);
	else if (p->clock)
		(run ? media_clock_start : media_clock_pause)(p->clock);
}

static uint64_t output_played(struct media_player *p)
{
	return p->out ? media_out_played(p->out) : p->clock ? media_clock_played(p->clock) : 0;
}

// false: the device holds more than was played, nothing is heard yet and *frame is 0
static bool output_reached(struct media_player *p, uint64_t *frame)
{
	int64_t time;
	if (p->out && !media_out_timestamp(p->out, frame, &time)) {
		*frame = 0;
		return false;
	}
	if (!p->out)
		*frame = output_played(p);
	return true;
}

static uint64_t output_heard(struct media_player *p)
{
	uint64_t frame;
	output_reached(p, &frame);
	return frame;
}

static int output_write(struct media_player *p, const void *data, int frames)
{
	return p->out ? media_out_write(p->out, data, frames) : media_clock_write(p->clock, frames);
}

// not under lock; only the thread closes the output
static void output_wait(struct media_player *p)
{
	if (p->out)
		media_out_wait(p->out, POLL_MS);
	else
		media_clock_wait(p->clock, POLL_MS);
}

static void open_output(struct media_player *p)
{
	int ahead = p->rate * AHEAD_MS / 1000;
	pthread_mutex_unlock(&p->lock);
	struct media_out *out = media_out_open(p->rate, p->channels, MEDIA_ENCODING_PCM_FLOAT, ahead);
	struct media_clock *clock = out ? NULL : media_clock_open(MEDIA_CLOCK_REAL, p->rate, ahead);
	pthread_mutex_lock(&p->lock);
	p->out = out;
	p->clock = clock;
	if (out)
		media_out_gain(out, p->left, p->right);
	output_run(p, p->playing);
}

/* The place in the source. Under lock. */

static void add_marker(struct media_player *p, double ms, bool loops)
{
	struct marker *marker = malloc(sizeof(*marker));
	if (!marker)
		abort();
	*marker = (struct marker){NULL, p->written, ms, p->speed, loops};
	*(p->last ? &p->last->next : &p->first) = marker;
	p->last = marker;
}

static double marker_ms(struct media_player *p, struct marker *marker, uint64_t frame)
{
	return frame <= marker->frame ? marker->ms : marker->ms + (frame - marker->frame) * 1000.0 / p->rate * marker->speed;
}

static void drop_markers(struct media_player *p, uint64_t heard)
{
	while (p->first && p->first->next && p->first->next->frame <= heard) {
		struct marker *passed = p->first;
		p->first = passed->next;
		free(passed);
	}
}

static double position(struct media_player *p)
{
	double ms = p->target_ms;
	if (p->want_ms == NO_SEEK && !p->landing && p->first) {
		uint64_t heard = output_heard(p);
		drop_markers(p, heard);
		ms = marker_ms(p, p->first, heard);
	}
	if (p->duration_ms >= 0 && (p->completed || ms > p->duration_ms))
		ms = p->duration_ms;
	return ms;
}

// drops the frames queued and pulled; what comes next has a new place
static void flush(struct media_player *p)
{
	if (p->out)
		media_out_flush(p->out);
	else if (p->clock)
		media_clock_flush(p->clock);
	p->written = output_played(p);
	p->silent_at = 0;
	while (p->first) {
		struct marker *marker = p->first;
		p->first = marker->next;
		free(marker);
	}
	p->last = NULL;
}

static void drop_sample(struct media_player *p)
{
	if (!p->sample)
		return;
	gst_buffer_unmap(gst_sample_get_buffer(p->sample), &p->map);
	gst_sample_unref(p->sample);
	p->sample = NULL;
}

/* The pipeline. Not under lock, as it may wait for the source. */

static gint select_stream(GstElement *source, GstStreamCollection *streams, GstStream *stream, gpointer data)
{
	GstStream *sound = NULL, *picture = NULL;
	for (guint i = 0; i < gst_stream_collection_get_size(streams); i++) {
		GstStream *one = gst_stream_collection_get_stream(streams, i);
		GstStreamType type = gst_stream_get_stream_type(one);
		if (type & GST_STREAM_TYPE_AUDIO && !sound)
			sound = one;
		if (type & GST_STREAM_TYPE_VIDEO && !picture)
			picture = one;
	}
	GstStream *plays = sound ? sound : picture;
	return plays && !g_strcmp0(gst_stream_get_stream_id(plays), gst_stream_get_stream_id(stream));
}

// a source without sound: the first picture is held for good, as only the length is wanted
static void hold_picture(struct media_player *p, GstElement *source, GstPad *pad)
{
	GstElement *pipeline = GST_ELEMENT(gst_element_get_parent(source));
	GstElement *holder = gst_element_factory_make("fakesink", NULL);
	gst_bin_add(GST_BIN(pipeline), holder);
	gst_element_sync_state_with_parent(holder);
	GstPad *sink = gst_element_get_static_pad(holder, "sink");
	gst_pad_link(pad, sink);
	gst_object_unref(sink);
	gst_object_unref(pipeline);
	GstPad *none = NULL;
	// the first stays until the pipeline closes: the player's thread asks it
	if (!atomic_compare_exchange_strong(&p->video, &none, gst_object_ref(pad)))
		gst_object_unref(pad);
}

// links the first sound; true: pad has sound
static bool link_sound(GstElement *source, GstPad *pad)
{
	GstCaps *caps = gst_pad_query_caps(pad, NULL);
	bool sound = !gst_caps_is_empty(caps) && !gst_caps_is_any(caps) &&
	             g_str_has_prefix(gst_structure_get_name(gst_caps_get_structure(caps, 0)), "audio/");
	gst_caps_unref(caps);
	if (!sound)
		return false;
	GstElement *pipeline = GST_ELEMENT(gst_element_get_parent(source));
	GstElement *convert = gst_bin_get_by_name(GST_BIN(pipeline), "convert");
	GstPad *sink = gst_element_get_static_pad(convert, "sink");
	if (!gst_pad_is_linked(sink))
		gst_pad_link(pad, sink);
	gst_object_unref(sink);
	gst_object_unref(convert);
	gst_object_unref(pipeline);
	return true;
}

// uridecodebin3's: the one stream select_stream took
static void pad_added(GstElement *source, GstPad *pad, gpointer data)
{
	if (!link_sound(source, pad))
		hold_picture(data, source, pad);
}

// uridecodebin's: every stream, before any of them has data
static void pads_added(GstElement *source, gpointer data)
{
	GstPad *picture = NULL;
	bool sound = false;
	for (GList *at = source->srcpads; at; at = at->next) {
		if (link_sound(source, at->data))
			sound = true;
		else if (!picture)
			picture = at->data;
	}
	if (!sound && picture)
		hold_picture(data, source, picture);
}

static void element_added(GstBin *bin, GstBin *sub_bin, GstElement *element, gpointer data)
{
	struct media_player *p = data;
	const char *kind = gst_element_get_metadata(element, GST_ELEMENT_METADATA_KLASS);
	if (kind && strstr(kind, "Adaptive"))
		p->adaptive = true;
}

static void source_setup(GstElement *bin, GstElement *source, gpointer data)
{
	struct media_player *p = data;
	GObjectClass *class = G_OBJECT_GET_CLASS(source);
	if (p->user_agent && g_object_class_find_property(class, "user-agent"))
		g_object_set(source, "user-agent", p->user_agent, NULL);
	if (p->cookies && g_object_class_find_property(class, "cookies"))
		g_object_set(source, "cookies", p->cookies, NULL);
}

// GStreamer sends each cookie as it is, to every host: only the source's own, as a request's header has them
static char **request_cookies(const char *url, const char *const *cookies)
{
	GUri *uri = g_uri_parse(url, SOUP_HTTP_URI_FLAGS, NULL);
	if (!uri)
		return NULL;
	GPtrArray *sent = g_ptr_array_new();
	for (; *cookies; cookies++) {
		SoupCookie *cookie = soup_cookie_parse(*cookies, uri);
		if (cookie && soup_cookie_applies_to_uri(cookie, uri))
			g_ptr_array_add(sent, soup_cookie_to_cookie_header(cookie));
		if (cookie)
			soup_cookie_free(cookie);
	}
	g_uri_unref(uri);
	g_ptr_array_add(sent, NULL);
	return (char **)g_ptr_array_free(sent, FALSE);
}

#define SINK "appsink name=pcm sync=false max-buffers=" G_STRINGIFY(LENGTH_BUFFERS)
#define SHAPE "audio/x-raw,layout=interleaved,format=" GST_AUDIO_NE(F32)

// video comes as it is in the file: only its length is wanted, and a decoder may be missing or slow to start
#define PLAYED "audio/x-raw(ANY);video/x-h264;video/x-h265;video/x-vp8;video/x-vp9;video/x-av1;video/mpeg;video/x-h263;" \
               "video/x-raw(ANY)"

static bool launch(struct media_player *p, const char *description)
{
	GError *error = NULL;
	if (gst_init_check(NULL, NULL, &error))
		p->pipeline = gst_parse_launch(description, &error);
	if (error) {
		fprintf(stderr, "media: desktop-linux player: %s\n", error->message);
		g_error_free(error);
		if (p->pipeline)
			gst_object_unref(p->pipeline);
		p->pipeline = NULL;
		return false;
	}
	p->sink = gst_bin_get_by_name(GST_BIN(p->pipeline), "pcm");
	return true;
}

static void play_pipeline(struct media_player *p)
{
	if (gst_element_set_state(p->pipeline, GST_STATE_PLAYING) == GST_STATE_CHANGE_FAILURE && !p->error)
		p->error = MEDIA_PLAYER_ERROR_IO;
	p->frame_at = now_ms();
}

#define CONVERT " audioconvert name=convert ! audioresample ! scaletempo" \
                " ! " SINK " caps=" SHAPE ",channels=[1," G_STRINGIFY(MEDIA_MAX_CHANNELS) "]"

// HLS needs uridecodebin3, which now and then (1.28.9: 1 open in 100 on a loaded machine) gives no
// frame, no error and no end of a good local file
static void open_pipeline(struct media_player *p)
{
	if (!launch(p, p->remote ? "uridecodebin3 name=source use-buffering=true" CONVERT : "uridecodebin name=source" CONVERT)) {
		p->error = MEDIA_PLAYER_ERROR_UNSUPPORTED;
		return;
	}
	GstElement *source = gst_bin_get_by_name(GST_BIN(p->pipeline), "source");
	GstCaps *played = gst_caps_from_string(PLAYED);
	g_object_set(source, "uri", p->uri, "caps", played, NULL);
	gst_caps_unref(played);
	g_signal_connect(p->pipeline, "deep-element-added", G_CALLBACK(element_added), p);
	if (p->remote) {
		g_signal_connect(source, "select-stream", G_CALLBACK(select_stream), NULL);
		g_signal_connect(source, "pad-added", G_CALLBACK(pad_added), p);
	} else {
		g_signal_connect(source, "no-more-pads", G_CALLBACK(pads_added), p);
	}
	g_signal_connect(source, "source-setup", G_CALLBACK(source_setup), p);
	gst_object_unref(source);
	play_pipeline(p);
}

static void close_pipeline(struct media_player *p)
{
	drop_sample(p);
	if (!p->pipeline)
		return;
	gst_element_set_state(p->pipeline, GST_STATE_NULL);
	gst_object_unref(p->sink);
	gst_object_unref(p->pipeline);
	p->pipeline = NULL;
	GstPad *video = atomic_exchange(&p->video, NULL);
	if (video)
		gst_object_unref(video);
}

static bool seek_pipeline(struct media_player *p, double ms, float speed, GstSeekFlags flags)
{
	return gst_element_seek(p->pipeline, speed, GST_FORMAT_TIME, GST_SEEK_FLAG_FLUSH | flags,
	                        GST_SEEK_TYPE_SET, (gint64)(ms * GST_MSECOND),
	                        p->silent_ms ? GST_SEEK_TYPE_SET : GST_SEEK_TYPE_NONE, p->silent_ms * GST_MSECOND);
}

// back to the start: by a seek, or for a source that has none by opening it again
static bool rewind_pipeline(struct media_player *p, float speed, bool seekable)
{
	if (seekable)
		return seek_pipeline(p, 0, speed, GST_SEEK_FLAG_ACCURATE);
	gst_element_set_state(p->pipeline, GST_STATE_READY);
	play_pipeline(p);
	return true;
}

// a source with pictures only: silence as long as they last
static void play_silence(struct media_player *p, GstPad *video)
{
	gint64 length;
	if (!gst_pad_query_duration(video, GST_FORMAT_TIME, &length) || length < GST_MSECOND) {
		if (!p->picture_at)
			p->picture_at = now_ms();
		else if (now_ms() - p->picture_at > LENGTHLESS_MS)
			p->error = MEDIA_PLAYER_ERROR_UNSUPPORTED;
		return;
	}
	close_pipeline(p);
	p->silent_ms = length / GST_MSECOND;
	if (!launch(p, "audiotestsrc wave=silence ! audio/x-raw,rate=48000,channels=2 ! scaletempo ! " SINK " caps=" SHAPE)) {
		p->error = MEDIA_PLAYER_ERROR_UNSUPPORTED;
		return;
	}
	gst_element_set_state(p->pipeline, GST_STATE_PAUSED);
	gst_element_get_state(p->pipeline, NULL, NULL, STALL_MS * GST_MSECOND);
	seek_pipeline(p, 0, 1, GST_SEEK_FLAG_ACCURATE);
	play_pipeline(p);
}

static int error_of(const GError *error)
{
	if (error->domain == GST_RESOURCE_ERROR)
		return MEDIA_PLAYER_ERROR_IO;
	if (error->domain == GST_CORE_ERROR)
		return error->code == GST_CORE_ERROR_MISSING_PLUGIN ? MEDIA_PLAYER_ERROR_UNSUPPORTED : MEDIA_PLAYER_ERROR_UNKNOWN;
	if (error->domain != GST_STREAM_ERROR)
		return MEDIA_PLAYER_ERROR_UNKNOWN;
	switch (error->code) {
	case GST_STREAM_ERROR_TYPE_NOT_FOUND:
	case GST_STREAM_ERROR_WRONG_TYPE:
	case GST_STREAM_ERROR_CODEC_NOT_FOUND:
		return MEDIA_PLAYER_ERROR_UNSUPPORTED;
	default:
		return MEDIA_PLAYER_ERROR_MALFORMED;
	}
}

// souphttpsrc takes any server for one that can seek, and fails at the first seek
static bool has_ranges(const GstStructure *message)
{
	guint status = 0;
	GstStructure *headers = NULL;
	bool found = gst_structure_get_uint(message, "http-status-code", &status) && status == 206;
	if (!gst_structure_get(message, "response-headers", GST_TYPE_STRUCTURE, &headers, NULL))
		return found;
	for (int i = 0; i < gst_structure_n_fields(headers) && !found; i++) {
		const char *name = gst_structure_nth_field_name(headers, i);
		const char *value = gst_structure_get_string(headers, name);
		found = value && !g_ascii_strcasecmp(name, "Accept-Ranges") && !g_ascii_strcasecmp(value, "bytes");
	}
	gst_structure_free(headers);
	return found;
}

static void read_bus(struct media_player *p)
{
	GstBus *bus = gst_element_get_bus(p->pipeline);
	GstMessage *message;
	while ((message = gst_bus_pop(bus))) {
		if (GST_MESSAGE_TYPE(message) == GST_MESSAGE_ERROR) {
			GError *error;
			gst_message_parse_error(message, &error, NULL);
			fprintf(stderr, "media: desktop-linux player: %s\n", error->message);
			// the first is the cause
			if (!p->error)
				p->error = error_of(error);
			g_error_free(error);
		} else if (GST_MESSAGE_TYPE(message) == GST_MESSAGE_BUFFERING) {
			int percent;
			gst_message_parse_buffering(message, &percent);
			p->buffering = percent < 100;
			p->buffered_at = now_ms();
		} else if (gst_message_has_name(message, "http-headers")) {
			p->ranges |= has_ranges(gst_message_get_structure(message));
		} else if (gst_message_has_name(message, "missing-plugin") && !p->undecoded) {
			// maybe only a subtitle's or a picture's: no failure while the sound comes
			fprintf(stderr, "media: desktop-linux player: no decoder for a part of the source\n");
			p->undecoded = true;
		}
		gst_message_unref(message);
	}
	gst_object_unref(bus);
}

// takes over a pulled sample with frames in it
static bool take_sample(struct media_player *p, GstSample *sample)
{
	GstStructure *shape = gst_caps_get_structure(gst_sample_get_caps(sample), 0);
	int rate, channels;
	if (!gst_structure_get_int(shape, "rate", &rate) || !gst_structure_get_int(shape, "channels", &channels) ||
	    !gst_buffer_map(gst_sample_get_buffer(sample), &p->map, GST_MAP_READ))
		return false;
	if (!p->rate) {
		// a source that changes its shape later is converted to this one
		p->rate = rate;
		p->channels = channels;
		GstCaps *caps = gst_caps_copy(gst_sample_get_caps(sample));
		gst_app_sink_set_caps(GST_APP_SINK(p->sink), caps);
		gst_caps_unref(caps);
	}
	int frames = p->map.size / (p->channels * sizeof(float));
	if (rate != p->rate || channels != p->channels || !frames) {
		gst_buffer_unmap(gst_sample_get_buffer(sample), &p->map);
		return false;
	}
	p->sample = sample;
	p->sample_frames = frames;
	p->sample_at = 0;
	p->frame_at = now_ms();
	p->moved = true;
	return true;
}

// the next sample, the end, or neither after POLL_MS
static void pull(struct media_player *p)
{
	GstPad *video = atomic_load(&p->video);
	if (p->error && !p->pipeline) {
		p->eos = true;
		return;
	}
	GstSample *sample = gst_app_sink_try_pull_sample(GST_APP_SINK(p->sink), POLL_MS * GST_MSECOND);
	bool ended = !sample && gst_app_sink_is_eos(GST_APP_SINK(p->sink));
	read_bus(p);
	if (sample && !take_sample(p, sample))
		gst_sample_unref(sample);
	if (p->sample)
		return;
	if (video && !ended && !p->error) {
		play_silence(p, video);
		return;
	}
	int64_t stalled = now_ms() - p->frame_at;
	if (!p->error && !p->prepared && stalled > (p->remote ? REMOTE_STALL_MS : STALL_MS))
		p->error = p->remote ? MEDIA_PLAYER_ERROR_TIMED_OUT : MEDIA_PLAYER_ERROR_MALFORMED;
	if (!p->error && !p->prepared && p->undecoded && ended)
		p->error = MEDIA_PLAYER_ERROR_UNSUPPORTED;
	p->eos = ended || (p->error && stalled > ERROR_STALL_MS);
}

/* The thread's steps, under lock, which they leave while they wait. */

// where the sample is in the source, or the place reckoned from the one before
static double sample_ms(struct media_player *p, double reckoned)
{
	GstBuffer *buffer = gst_sample_get_buffer(p->sample);
	guint64 ns = GST_CLOCK_TIME_NONE;
	if (GST_BUFFER_PTS_IS_VALID(buffer))
		ns = gst_segment_to_stream_time(gst_sample_get_segment(p->sample), GST_FORMAT_TIME, GST_BUFFER_PTS(buffer));
	return GST_CLOCK_TIME_IS_VALID(ns) ? ns / 1e6 : reckoned;
}

static void tell_buffered(struct media_player *p, double ms)
{
	if (!p->remote || p->duration_ms <= 0)
		return;
	int percent = p->eos && !p->error ? 100 : (int)(ms * 100 / p->duration_ms);
	if (percent > 100)
		percent = 100;
	if (percent > p->percent) {
		p->percent = percent;
		atl_upcall_media_player(p->token, MEDIA_PLAYER_BUFFERED, percent, 0);
	}
}

static void fetch(struct media_player *p)
{
	pthread_mutex_unlock(&p->lock);
	pull(p);
	pthread_mutex_lock(&p->lock);
	if (p->sample) {
		double reckoned = p->last ? marker_ms(p, p->last, p->written) : p->target_ms;
		double ms = sample_ms(p, reckoned);
		if (!p->last || p->looping || ms > reckoned + JUMP_MS || ms < reckoned - JUMP_MS)
			add_marker(p, ms, p->looping);
		p->looping = false;
		tell_buffered(p, ms);
	} else if (p->eos) {
		tell_buffered(p, 0);
	}
}

static void prepared(struct media_player *p)
{
	pthread_mutex_unlock(&p->lock);
	gint64 length = -1;
	gboolean seekable = FALSE;
	for (int64_t since = now_ms(); !p->silent_ms && now_ms() - since < LENGTH_MS;) {
		if (gst_element_query_duration(p->pipeline, GST_FORMAT_TIME, &length) && length >= 0)
			break;
		length = -1;
		g_usleep(5000);
	}
	gst_app_sink_set_max_buffers(GST_APP_SINK(p->sink), SINK_BUFFERS);
	GstQuery *query = gst_query_new_seeking(GST_FORMAT_TIME);
	if (gst_element_query(p->pipeline, query))
		gst_query_parse_seeking(query, NULL, &seekable, NULL, NULL);
	gst_query_unref(query);
	if (p->remote && !p->adaptive && !p->ranges)
		seekable = FALSE;
	pthread_mutex_lock(&p->lock);
	p->duration_ms = p->silent_ms ? p->silent_ms : length >= 0 ? length / GST_MSECOND : -1;
	p->seekable = p->silent_ms || (seekable && p->duration_ms >= 0);
	if (p->speed != 1 && !p->seekable) {
		fprintf(stderr, "media: desktop-linux player: a stream plays at speed 1, not at %g\n", p->speed);
		p->speed = 1;
	}
	p->retune = p->speed != 1;
	p->prepared = true;
	atl_upcall_media_player(p->token, MEDIA_PLAYER_PREPARED, (int)p->duration_ms, !p->seekable);
}

static GstSeekFlags seek_flags(enum media_player_seek_mode mode)
{
	switch (mode) {
	case MEDIA_PLAYER_SEEK_PREVIOUS_SYNC:
		return GST_SEEK_FLAG_KEY_UNIT | GST_SEEK_FLAG_SNAP_BEFORE;
	case MEDIA_PLAYER_SEEK_NEXT_SYNC:
		return GST_SEEK_FLAG_KEY_UNIT | GST_SEEK_FLAG_SNAP_AFTER;
	case MEDIA_PLAYER_SEEK_CLOSEST_SYNC:
		return GST_SEEK_FLAG_KEY_UNIT | GST_SEEK_FLAG_SNAP_NEAREST;
	case MEDIA_PLAYER_SEEK_CLOSEST:
		break;
	}
	return GST_SEEK_FLAG_ACCURATE;
}

// moves the source to ms, 0 also where it can't seek; the frames from there come next
static void move_to(struct media_player *p, double ms, GstSeekFlags flags)
{
	float speed = p->speed;
	bool seekable = p->seekable, at_end = p->duration_ms > 0 && ms >= p->duration_ms;
	p->retune = p->looping = false;
	p->moved = at_end; // a loop goes on from there
	p->target_ms = ms;
	p->landing = true;
	drop_sample(p);
	flush(p);
	pthread_mutex_unlock(&p->lock);
	bool ok = at_end || (ms ? seek_pipeline(p, ms, speed, flags) : rewind_pipeline(p, speed, seekable));
	if (!ok) {
		fprintf(stderr, "media: desktop-linux player: the source didn't seek to %.0f ms\n", ms);
		if (!p->error)
			p->error = MEDIA_PLAYER_ERROR_IO;
	}
	pthread_mutex_lock(&p->lock);
	p->eos = at_end || !ok;
	p->frame_at = now_ms();
}

static void seek(struct media_player *p)
{
	int64_t ms = p->want_ms;
	p->want_ms = NO_SEEK;
	if (ms && !p->seekable)
		fprintf(stderr, "media: desktop-linux player: the source has no seek, it stays where it is\n");
	else
		move_to(p, ms, seek_flags(p->want_mode));
}

// the queued frames go on to play while the source goes back
static void loop_back(struct media_player *p)
{
	float speed = p->speed;
	bool seekable = p->seekable;
	p->looping = true;
	p->moved = p->eos = false;
	pthread_mutex_unlock(&p->lock);
	bool ok = rewind_pipeline(p, speed, seekable);
	pthread_mutex_lock(&p->lock);
	p->frame_at = now_ms();
	if (!ok) {
		p->error = MEDIA_PLAYER_ERROR_IO;
		p->eos = true;
	}
}

static void wait_ms(struct media_player *p, int ms)
{
	struct timespec until;
	clock_gettime(CLOCK_MONOTONIC, &until);
	until.tv_nsec += ms * 1000000L;
	if (until.tv_nsec >= 1000000000L) {
		until.tv_sec++;
		until.tv_nsec -= 1000000000L;
	}
	pthread_cond_timedwait(&p->changed, &p->lock, &until);
}

// everything was written: once it is heard, the player ends. True: with an error
static bool drain(struct media_player *p)
{
	uint64_t at;
	bool told = output_reached(p, &at);
	if (output_played(p) < p->written) {
		p->silent_at = 0;
	} else if (!p->silent_at || (told && p->guessed)) {
		int64_t rest = p->rate ? (int64_t)(p->written - at) * 1000 / p->rate : 0;
		p->silent_at = now_ms() + (told ? rest : UNHEARD_MS);
		p->guessed = !told;
	}
	// pulse's delay stops falling once its stream has run dry: the time says when the rest is out
	bool heard = at >= p->written || (p->silent_at && now_ms() >= p->silent_at);
	if (!heard) {
		wait_ms(p, 5);
		return false;
	}
	p->target_ms = position(p);
	p->playing = false;
	p->silent_at = 0;
	output_run(p, false);
	if (p->error)
		return true;
	p->completed = true;
	atl_upcall_media_player(p->token, MEDIA_PLAYER_COMPLETED, 0, 0);
	return false;
}

static void write_sample(struct media_player *p)
{
	if (p->buffering) {
		// what is queued plays out meanwhile
		pthread_mutex_unlock(&p->lock);
		read_bus(p);
		pthread_mutex_lock(&p->lock);
		if (p->buffering && !p->error && now_ms() - p->buffered_at < BUFFERING_MS) {
			if (!p->closing)
				wait_ms(p, POLL_MS);
			return;
		}
	}
	if (!has_output(p)) {
		open_output(p);
		return;
	}
	const char *from = (const char *)p->map.data + (size_t)p->sample_at * p->channels * sizeof(float);
	int wrote = output_write(p, from, p->sample_frames - p->sample_at);
	p->written += wrote;
	p->sample_at += wrote;
	if (p->sample_at == p->sample_frames) {
		drop_sample(p);
	} else {
		pthread_mutex_unlock(&p->lock);
		output_wait(p);
		pthread_mutex_lock(&p->lock);
	}
	if (p->first)
		drop_markers(p, output_heard(p));
}

// under lock; true: the source failed
static bool play(struct media_player *p)
{
	while (!p->closing) {
		if (p->want_ms != NO_SEEK) {
			seek(p);
		} else if (p->retune && p->prepared) {
			p->retune = false;
			if (!p->completed)
				move_to(p, position(p), p->remote ? GST_SEEK_FLAG_KEY_UNIT : GST_SEEK_FLAG_ACCURATE);
		} else if (!p->sample && !p->eos) {
			fetch(p);
		} else if (!p->prepared) {
			if (!p->sample)
				return true;
			prepared(p);
		} else if (p->landing || p->tell) {
			p->landing = false;
			if (p->tell) {
				p->tell = false;
				atl_upcall_media_player(p->token, MEDIA_PLAYER_SEEKED, 0, 0);
			}
		} else if (!p->playing) {
			p->silent_at = 0;
			pthread_cond_wait(&p->changed, &p->lock);
		} else if (p->sample) {
			write_sample(p);
		} else if (p->loop && p->moved && !p->error) {
			loop_back(p);
		} else if (drain(p)) {
			return true;
		}
	}
	return false;
}

static void *run(void *arg)
{
	struct media_player *p = arg;
	open_pipeline(p);
	pthread_mutex_lock(&p->lock);
	bool failed = play(p);
	pthread_mutex_unlock(&p->lock);
	if (failed) {
		atl_upcall_media_player(p->token, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN,
		                        p->error ? p->error : MEDIA_PLAYER_ERROR_MALFORMED);
	}
	close_pipeline(p);
	pthread_mutex_lock(&p->lock);
	while (!p->closing)
		pthread_cond_wait(&p->changed, &p->lock);
	flush(p);
	pthread_mutex_unlock(&p->lock);

	if (p->out)
		media_out_close(p->out);
	if (p->clock)
		media_clock_close(p->clock);
	pthread_mutex_destroy(&p->lock);
	pthread_cond_destroy(&p->changed);
	g_free(p->uri);
	g_free(p->user_agent);
	g_strfreev(p->cookies);
	free(p);
	return NULL;
}

struct media_player *media_player_open(uint64_t token, const struct media_player_source *source)
{
	struct media_player *p = calloc(1, sizeof(*p));
	if (!p)
		abort();
	p->token = token;
	p->remote = !g_ascii_strncasecmp(source->path, "http://", 7) || !g_ascii_strncasecmp(source->path, "https://", 8);
	if (p->remote) {
		p->uri = g_strdup(source->path);
		p->user_agent = g_strdup(source->user_agent);
		if (source->cookies)
			p->cookies = request_cookies(source->path, source->cookies);
	} else {
		char *whole = g_canonicalize_filename(source->path, NULL);
		p->uri = g_filename_to_uri(whole, NULL, NULL);
		g_free(whole);
	}
	p->left = p->right = p->speed = 1;
	p->want_ms = NO_SEEK;
	p->duration_ms = -1;
	pthread_mutex_init(&p->lock, NULL);
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&p->changed, &attr);
	pthread_condattr_destroy(&attr);
	pthread_t thread;
	if (pthread_create(&thread, NULL, run, p))
		abort();
	pthread_detach(thread);
	return p;
}

void media_player_start(struct media_player *p)
{
	pthread_mutex_lock(&p->lock);
	if (p->completed) {
		p->completed = false;
		p->want_ms = 0;
		p->want_mode = MEDIA_PLAYER_SEEK_PREVIOUS_SYNC;
		p->target_ms = 0;
	}
	p->playing = true;
	output_run(p, true);
	pthread_cond_signal(&p->changed);
	pthread_mutex_unlock(&p->lock);
}

void media_player_pause(struct media_player *p)
{
	pthread_mutex_lock(&p->lock);
	p->playing = false;
	output_run(p, false);
	pthread_mutex_unlock(&p->lock);
}

void media_player_seek(struct media_player *p, int ms, enum media_player_seek_mode mode)
{
	pthread_mutex_lock(&p->lock);
	// a source that can't seek holds its place
	p->target_ms = p->seekable || !ms ? ms : position(p);
	p->completed = false;
	p->want_ms = ms;
	p->want_mode = mode;
	p->tell = true;
	pthread_cond_signal(&p->changed);
	pthread_mutex_unlock(&p->lock);
}

void media_player_loop(struct media_player *p, bool loop)
{
	pthread_mutex_lock(&p->lock);
	p->loop = loop;
	if (!loop && p->seekable) {
		// a start again that is queued already must not play
		uint64_t heard = output_heard(p);
		drop_markers(p, heard);
		p->retune |= p->looping;
		for (struct marker *marker = p->first; marker; marker = marker->next)
			p->retune |= marker->loops && marker->frame > heard;
	}
	pthread_cond_signal(&p->changed);
	pthread_mutex_unlock(&p->lock);
}

void media_player_gain(struct media_player *p, float left, float right)
{
	pthread_mutex_lock(&p->lock);
	p->left = left;
	p->right = right;
	if (p->out)
		media_out_gain(p->out, left, right);
	pthread_mutex_unlock(&p->lock);
}

bool media_player_speed(struct media_player *p, float speed)
{
	pthread_mutex_lock(&p->lock);
	bool ok = speed == p->speed || !p->prepared || p->seekable;
	if (ok && speed != p->speed) {
		p->speed = speed;
		p->retune = true;
		pthread_cond_signal(&p->changed);
	}
	pthread_mutex_unlock(&p->lock);
	return ok;
}

int media_player_position(struct media_player *p)
{
	pthread_mutex_lock(&p->lock);
	int ms = p->prepared ? (int)position(p) : 0;
	pthread_mutex_unlock(&p->lock);
	return ms;
}

void media_player_close(struct media_player *p)
{
	pthread_mutex_lock(&p->lock);
	p->closing = true;
	output_run(p, false);
	pthread_cond_signal(&p->changed);
	pthread_mutex_unlock(&p->lock);
}
