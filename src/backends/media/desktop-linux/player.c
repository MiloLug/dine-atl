/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <fcntl.h>
#include <gst/app/gstappsink.h>
#include <gst/gst.h>
#include <libsoup/soup.h>
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/media_clock.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

#ifndef STALL_MS
#define STALL_MS 10000 // a file that gives nothing for so long is malformed
#endif
#ifndef REMOTE_STALL_MS
#define REMOTE_STALL_MS 60000 // and a URL timed out
#endif

#define MS 1000000LL
#define NS 1000000000LL
#define RING_MS 250         // the output's room
#define AHEAD_MS 2000       // decoded ahead of what is heard; a parser tells an MP3's length after 1.3 s of it
#define REMOTE_AHEAD_MS 10000
#define STOCK_MS 100        // gathered before a stream that ran dry plays again
#define REMOTE_STOCK_MS 1000
#define DEVICE_QUEUE_MS 500 // the longest a device may hold frames without a word on it
#define BROKEN_GRACE_MS 500 // after an error the frames before it still come
#define JUMP_MS 200         // a gap in the times of a source
#define NO_LENGTH_MS 500    // how long a source may take to tell its length once it gives something
#define TICK_MS 5
#define IDLE_MS 20
#define SILENCE_RATE 48000

// decoded frames of one stretch; the queue holds them until they were heard
struct chunk {
	float *data;
	float *at; // the first frame not cut off
	int frames, written;
	uint64_t out_at;   // the output's count at the first frame, once one is written
	int64_t media_ns;  // the first frame's place
	double step_ns;    // from one frame's place to the next one's
	int round;         // of a loop
	struct chunk *next;
};

// media_out's, or a clock where there is no device
struct output {
	struct media_out *device;
	struct media_clock *clock;
};

struct media_player {
	uint64_t token;
	bool remote;
	char *uri, *user_agent;
	char **cookies; // as a request has them; NULL: none
	int fd;         // a file's, else -1
	pthread_mutex_t lock; // the rest but the atomics; never held in a call that waits for GStreamer's threads
	pthread_cond_t changed;

	// the worker's own
	GstElement *pipeline, *sink;
	_Atomic bool has_audio, has_video, has_streams; // has_streams: the other two are known
	_Atomic bool adaptive;                          // HLS and its kind

	bool has_ranges;   // the server's word
	bool gave_a_range; // and its deed
	bool reopened;     // for an adaptive stream
	bool closing, failed, prepared, started, running, completed; // running: the output plays
	int broken;       // an error's extra: it is told once what came before was heard
	bool one_speed, silent; // silent: a video, whose length plays as silence
	int64_t duration_ns;    // -1: unknown
	int64_t progress_at;    // when the source last gave something
	int64_t first_at;       // and the first time; 0: not yet

	// a seek the worker is to do, or is at
	bool wanted, landing;
	bool moving; // the app's, so the target is the place meanwhile
	bool tell;   // it ends with SEEKED
	int64_t target_ns;
	enum media_player_seek_mode mode;

	bool looping, eos;
	int round;
	bool round_empty; // nothing came yet of a round begun at the start
	double speed;
	float left, right;
	int percent;

	int rate, channels; // 0: not known yet
	struct output out;
	struct chunk *first, **last, *cursor; // cursor: the next to write from
	uint64_t out_next;                    // the output's count of written frames
	int64_t unwritten;                    // frames in the queue
	bool wrote;                           // the output has frames since the last flush
	bool filling;                         // waits for a stock
	int64_t silence_ns;                   // the place of the next silent frame
	int64_t end_ns;                       // the place behind the last frame decoded
	int64_t place_ns;                     // what was heard, where the queue doesn't tell
	int64_t drain_since, drain_until;     // the device plays out what it holds; 0: not yet
	uint64_t drain_from;                  // the frame heard at drain_since
};

static int64_t now_ns(void)
{
	return g_get_monotonic_time() * 1000;
}

static struct output output_open(int rate, int channels)
{
	int frames = MAX(rate * RING_MS / 1000, 1);
	struct output out = {.device = media_out_open(rate, channels, MEDIA_ENCODING_PCM_FLOAT, frames)};
	if (!out.device)
		out.clock = media_clock_open(MEDIA_CLOCK_REAL, rate, frames);
	return out;
}

static bool output_is_open(const struct output *out)
{
	return out->device || out->clock;
}

static int output_write(struct output *out, const float *data, int frames)
{
	return out->device ? media_out_write(out->device, data, frames) : media_clock_write(out->clock, frames);
}

static uint64_t output_played(struct output *out)
{
	return out->device ? media_out_played(out->device) : media_clock_played(out->clock);
}

static bool output_heard(struct output *out, uint64_t *frame)
{
	int64_t time;
	if (out->device)
		return media_out_timestamp(out->device, frame, &time);
	media_clock_timestamp(out->clock, frame, &time);
	return true;
}

static void output_start(struct output *out)
{
	if (out->device)
		media_out_start(out->device);
	else
		media_clock_start(out->clock);
}

static void output_pause(struct output *out)
{
	if (out->device)
		media_out_pause(out->device);
	else if (out->clock)
		media_clock_pause(out->clock);
}

static void output_flush(struct output *out)
{
	if (out->device)
		media_out_flush(out->device);
	else
		media_clock_flush(out->clock);
}

static void output_close(struct output *out)
{
	if (out->device)
		media_out_close(out->device);
	else if (out->clock)
		media_clock_close(out->clock);
	*out = (struct output){0};
}

// From here on, functions without another word run under the player's lock.

static void tell(struct media_player *player, enum media_player_event event, int a, int b)
{
	if (!player->closing)
		atl_upcall_media_player(player->token, event, a, b);
}

static int to_ms(int64_t ns)
{
	return (int)CLAMP((ns + MS / 2) / MS, 0, INT_MAX);
}

static struct chunk *add_chunk(struct media_player *player, int frames, int64_t media_ns, double step_ns)
{
	struct chunk *chunk = malloc(sizeof(*chunk));
	float *data = malloc((size_t)frames * player->channels * sizeof(float));
	if (!chunk || !data)
		abort();
	*chunk = (struct chunk){.data = data, .at = data, .frames = frames, .media_ns = media_ns, .step_ns = step_ns, .round = player->round};
	*player->last = chunk;
	player->last = &chunk->next;
	player->end_ns = media_ns + (int64_t)(frames * step_ns);
	if (!player->cursor)
		player->cursor = chunk;
	player->unwritten += frames;
	return chunk;
}

static void free_chunks(struct chunk *chunk)
{
	while (chunk) {
		struct chunk *next = chunk->next;
		free(chunk->data);
		free(chunk);
		chunk = next;
	}
}

static void drop_queue(struct media_player *player)
{
	free_chunks(player->first);
	player->first = player->cursor = NULL;
	player->last = &player->first;
	player->unwritten = 0;
	player->drain_since = 0;
}

// the output's count of the frame heard now
static uint64_t heard_frame(struct media_player *player)
{
	uint64_t frame = 0;
	if (!output_is_open(&player->out))
		return 0;
	output_heard(&player->out, &frame);
	if (player->drain_since) // the device may give no word on its last frames
		frame = MAX(frame, player->drain_from + (uint64_t)((now_ns() - player->drain_since) * player->rate / NS));
	return MIN(frame, player->out_next);
}

// where the frame heard is in the source; frees what was heard before it
static int64_t heard_place(struct media_player *player)
{
	uint64_t frame = heard_frame(player);
	while (player->first && player->first->written == player->first->frames && frame >= player->first->out_at + player->first->frames) {
		struct chunk *chunk = player->first;
		player->place_ns = chunk->media_ns + (int64_t)(chunk->frames * chunk->step_ns);
		player->first = chunk->next;
		if (!player->first)
			player->last = &player->first;
		free(chunk->data);
		free(chunk);
	}
	struct chunk *chunk = player->first;
	if (chunk && chunk->written && frame >= chunk->out_at)
		player->place_ns = chunk->media_ns + (int64_t)((frame - chunk->out_at) * chunk->step_ns);
	return player->place_ns;
}

static int64_t place(struct media_player *player)
{
	return player->moving ? player->target_ns : heard_place(player);
}

static void hold_output(struct media_player *player)
{
	output_pause(&player->out);
	player->running = false;
	player->drain_since = 0;
}

// Nothing decoded so far is played.
static void drop_sound(struct media_player *player)
{
	hold_output(player);
	drop_queue(player);
	player->wrote = false;
	if (output_is_open(&player->out)) {
		output_flush(&player->out);
		player->out_next = output_played(&player->out);
	}
}

static void fail(struct media_player *player, int extra)
{
	drop_sound(player);
	player->failed = true;
	player->started = false;
	tell(player, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN, extra);
}

// what the worker does next
static void want_seek(struct media_player *player, int64_t target_ns, enum media_player_seek_mode mode)
{
	drop_sound(player);
	player->wanted = player->moving = true;
	player->landing = player->eos = player->completed = false;
	player->target_ns = target_ns;
	player->mode = mode;
	player->round_empty = false;
	player->progress_at = now_ns();
	pthread_cond_signal(&player->changed);
}

static void landed(struct media_player *player, int64_t place_ns)
{
	if (player->moving)
		player->place_ns = place_ns;
	player->landing = player->moving = false;
	player->filling = player->filling || !player->running;
	if (player->tell) {
		player->tell = false;
		tell(player, MEDIA_PLAYER_SEEKED, 0, 0);
	}
}

/* GStreamer's part. uridecodebin opens everything but adaptive streams, whose demuxers want uridecodebin3; that
 * one now and then hangs while it opens a source (1.28.9: a WAV, one time in some hundreds). */

static bool is_container(GstCaps *caps)
{
	GList *demuxers = gst_element_factory_list_get_elements(GST_ELEMENT_FACTORY_TYPE_DEMUXER, GST_RANK_MARGINAL);
	GList *these = gst_element_factory_list_filter(demuxers, caps, GST_PAD_SINK, FALSE);
	bool is = these != NULL;
	gst_plugin_feature_list_free(these);
	gst_plugin_feature_list_free(demuxers);
	return is;
}

// what isn't a sound stays as it is, and needs no decoder
static gboolean on_autoplug_continue(GstElement *source, GstPad *pad, GstCaps *caps, gpointer data)
{
	static const char *const ADAPTIVE[] = {"application/x-hls", "application/dash+xml", "application/vnd.ms-sstr+xml"};
	struct media_player *player = data;
	const char *name = gst_structure_get_name(gst_caps_get_structure(caps, 0));
	for (guint i = 0; i < G_N_ELEMENTS(ADAPTIVE); i++) {
		if (!strcmp(name, ADAPTIVE[i])) {
			player->adaptive = true;
			return FALSE;
		}
	}
	bool picture = g_str_has_prefix(name, "video/") || g_str_has_prefix(name, "image/");
	if ((!picture && !g_str_has_prefix(name, "text/")) || is_container(caps))
		return TRUE;
	player->has_video = player->has_video || picture;
	return FALSE;
}

static void on_no_more_pads(GstElement *source, gpointer data)
{
	struct media_player *player = data;
	player->has_streams = true;
	pthread_cond_signal(&player->changed);
}

static gboolean is_first(GstStreamCollection *streams, GstStream *stream, GstStreamType type)
{
	for (guint i = 0; i < gst_stream_collection_get_size(streams); i++) {
		GstStream *other = gst_stream_collection_get_stream(streams, i);
		if (gst_stream_get_stream_type(other) & type)
			return other == stream;
	}
	return FALSE;
}

// the first sound; a video only where there is none, for its length
static gint on_select_stream(GstElement *source, GstStreamCollection *streams, GstStream *stream, gpointer data)
{
	struct media_player *player = data;
	bool audio = false, video = false;
	for (guint i = 0; i < gst_stream_collection_get_size(streams); i++) {
		GstStreamType type = gst_stream_get_stream_type(gst_stream_collection_get_stream(streams, i));
		audio |= (type & GST_STREAM_TYPE_AUDIO) != 0;
		video |= (type & GST_STREAM_TYPE_VIDEO) != 0;
	}
	player->has_audio = audio;
	player->has_video = video;
	player->has_streams = true;
	return is_first(streams, stream, audio ? GST_STREAM_TYPE_AUDIO : GST_STREAM_TYPE_VIDEO);
}

static void on_pad_added(GstElement *source, GstPad *pad, gpointer data)
{
	struct media_player *player = data;
	GstCaps *caps = gst_pad_query_caps(pad, NULL);
	bool audio = !gst_caps_is_empty(caps) && !gst_caps_is_any(caps)
	             && g_str_has_prefix(gst_structure_get_name(gst_caps_get_structure(caps, 0)), "audio/");
	gst_caps_unref(caps);
	player->has_audio = player->has_audio || audio;
	GstElement *bin = GST_ELEMENT(gst_element_get_parent(source));
	GstElement *to = audio ? gst_bin_get_by_name(GST_BIN(bin), "convert") : gst_element_factory_make("fakesink", NULL);
	if (!audio) {
		g_object_set(to, "async", FALSE, "sync", FALSE, NULL);
		gst_bin_add(GST_BIN(bin), gst_object_ref(to));
		gst_element_sync_state_with_parent(to);
	}
	GstPad *into = gst_element_get_static_pad(to, "sink");
	if (!gst_pad_is_linked(into))
		gst_pad_link(pad, into);
	gst_object_unref(into);
	gst_object_unref(to);
	gst_object_unref(bin);
	pthread_cond_signal(&player->changed);
}

static void on_source_setup(GstElement *source, GstElement *element, gpointer data)
{
	struct media_player *player = data;
	GObjectClass *class = G_OBJECT_GET_CLASS(element);
	if (player->user_agent && g_object_class_find_property(class, "user-agent"))
		g_object_set(element, "user-agent", player->user_agent, NULL);
	if (player->cookies && g_object_class_find_property(class, "cookies"))
		g_object_set(element, "cookies", player->cookies, NULL);
	if (player->remote && g_object_class_find_property(class, "timeout")) // the stall is told first
		g_object_set(element, "timeout", (guint)(REMOTE_STALL_MS / 1000 + 5), NULL);
}

static void on_eos(GstAppSink *sink, gpointer data)
{
	pthread_cond_signal(&((struct media_player *)data)->changed);
}

static GstFlowReturn on_sample(GstAppSink *sink, gpointer data)
{
	pthread_cond_signal(&((struct media_player *)data)->changed);
	return GST_FLOW_OK;
}

static GstCaps *sink_caps(int rate, int channels)
{
	GstCaps *caps = gst_caps_new_simple("audio/x-raw", "format", G_TYPE_STRING, G_BYTE_ORDER == G_LITTLE_ENDIAN ? "F32LE" : "F32BE",
	                                    "layout", G_TYPE_STRING, "interleaved", NULL);
	if (rate)
		gst_caps_set_simple(caps, "rate", G_TYPE_INT, rate, "channels", G_TYPE_INT, channels, NULL);
	else
		gst_caps_set_simple(caps, "channels", GST_TYPE_INT_RANGE, 1, MEDIA_MAX_CHANNELS, NULL);
	return caps;
}

// without the lock
static void close_pipeline(struct media_player *player)
{
	if (!player->pipeline)
		return;
	gst_element_set_state(player->pipeline, GST_STATE_NULL);
	gst_object_unref(player->pipeline);
	player->pipeline = player->sink = NULL;
}

// without the lock
static bool open_pipeline(struct media_player *player)
{
	close_pipeline(player);
	player->has_streams = player->has_audio = player->has_video = false;
	GstElement *pipeline = gst_pipeline_new(NULL);
	GstElement *source = gst_element_factory_make(player->adaptive ? "uridecodebin3" : "uridecodebin", NULL);
	GstElement *convert = gst_element_factory_make("audioconvert", "convert");
	GstElement *tempo = gst_element_factory_make("scaletempo", NULL);
	GstElement *resample = gst_element_factory_make("audioresample", NULL);
	GstElement *sink = gst_element_factory_make("appsink", NULL);
	if (!source || !convert || !tempo || !resample || !sink) {
		fprintf(stderr, "media: desktop-linux player: GStreamer's base or good plugins are missing\n");
		g_clear_object(&source);
		g_clear_object(&convert);
		g_clear_object(&tempo);
		g_clear_object(&resample);
		g_clear_object(&sink);
		gst_object_unref(pipeline);
		return false;
	}
	gst_bin_add_many(GST_BIN(pipeline), source, convert, tempo, resample, sink, NULL);
	gst_element_link_many(convert, tempo, resample, sink, NULL);
	GstCaps *caps = sink_caps(player->rate, player->channels);
	// async: a flush would send the sink to PAUSED until a preroll, and now and then leave it there (1.28.9)
	g_object_set(sink, "sync", FALSE, "async", FALSE, "max-buffers", 8, "caps", caps, NULL);
	gst_caps_unref(caps);
	gst_app_sink_set_callbacks(GST_APP_SINK(sink), &(GstAppSinkCallbacks){.eos = on_eos, .new_sample = on_sample}, player, NULL);
	g_object_set(source, "uri", player->uri, NULL);
	if (player->adaptive) {
		g_signal_connect(source, "select-stream", G_CALLBACK(on_select_stream), player);
	} else {
		g_signal_connect(source, "autoplug-continue", G_CALLBACK(on_autoplug_continue), player);
		g_signal_connect(source, "no-more-pads", G_CALLBACK(on_no_more_pads), player);
	}
	g_signal_connect(source, "pad-added", G_CALLBACK(on_pad_added), player);
	g_signal_connect(source, "source-setup", G_CALLBACK(on_source_setup), player);
	player->pipeline = pipeline;
	player->sink = sink;
	gst_element_set_state(pipeline, GST_STATE_PLAYING); // a failure is on the bus
	return true;
}

static int extra_of(const GError *error)
{
	if (error->domain == GST_RESOURCE_ERROR)
		return MEDIA_PLAYER_ERROR_IO;
	if (error->domain != GST_STREAM_ERROR)
		return MEDIA_PLAYER_ERROR_UNSUPPORTED;
	switch (error->code) {
		case GST_STREAM_ERROR_FAILED:
		case GST_STREAM_ERROR_DECODE:
		case GST_STREAM_ERROR_DEMUX:
		case GST_STREAM_ERROR_FORMAT:
			return MEDIA_PLAYER_ERROR_MALFORMED;
		default:
			return MEDIA_PLAYER_ERROR_UNSUPPORTED;
	}
}

static gboolean find_ranges(GQuark name, const GValue *value, gpointer found)
{
	if (g_ascii_strcasecmp(g_quark_to_string(name), "Accept-Ranges") || !G_VALUE_HOLDS_STRING(value))
		return TRUE;
	*(bool *)found = !g_ascii_strcasecmp(g_value_get_string(value), "bytes");
	return FALSE;
}

// souphttpsrc calls every source of a known length seekable, until a seek fails
static void take_headers(struct media_player *player, GstMessage *message)
{
	const GstStructure *structure = gst_message_get_structure(message);
	GstStructure *headers = NULL;
	guint status;
	if (!structure || !gst_structure_has_name(structure, "http-headers"))
		return;
	if (gst_structure_get_uint(structure, "http-status-code", &status) && status == SOUP_STATUS_PARTIAL_CONTENT)
		player->gave_a_range = true;
	if (gst_structure_get(structure, "response-headers", GST_TYPE_STRUCTURE, &headers, NULL)) {
		player->has_ranges = false;
		gst_structure_foreach(headers, find_ranges, &player->has_ranges);
		gst_structure_free(headers);
	}
}

// the first error on the bus; false: none
static bool take_error(struct media_player *player, int *extra)
{
	GstBus *bus = gst_element_get_bus(player->pipeline);
	GstMessage *message;
	while ((message = gst_bus_pop_filtered(bus, GST_MESSAGE_ERROR | GST_MESSAGE_ELEMENT)) && GST_MESSAGE_TYPE(message) == GST_MESSAGE_ELEMENT) {
		take_headers(player, message);
		gst_message_unref(message);
	}
	gst_object_unref(bus);
	if (!message)
		return false;
	GError *error;
	gst_message_parse_error(message, &error, NULL);
	fprintf(stderr, "media: desktop-linux player: %s\n", error->message);
	*extra = extra_of(error);
	g_error_free(error);
	gst_message_unref(message);
	return true;
}

static void take_sample(struct media_player *player, GstSample *sample)
{
	GstBuffer *buffer = gst_sample_get_buffer(sample);
	GstStructure *shape = gst_caps_get_structure(gst_sample_get_caps(sample), 0);
	const GstSegment *segment = gst_sample_get_segment(sample);
	GstMapInfo map;
	int rate, channels;
	if (!buffer || !gst_structure_get_int(shape, "rate", &rate) || !gst_structure_get_int(shape, "channels", &channels))
		return;
	if (!player->rate) {
		player->rate = rate;
		player->channels = channels;
		GstCaps *caps = sink_caps(rate, channels); // a later stretch of another shape is converted
		gst_app_sink_set_caps(GST_APP_SINK(player->sink), caps);
		gst_caps_unref(caps);
	}
	if (rate != player->rate || channels != player->channels || !gst_buffer_map(buffer, &map, GST_MAP_READ))
		return;
	int64_t frames = map.size / (channels * sizeof(float)), skip = 0;
	double step = 1e9 / rate * fabs(segment->applied_rate);
	int64_t media = player->end_ns;
	GstClockTime pts = GST_BUFFER_PTS(buffer);
	if (GST_CLOCK_TIME_IS_VALID(pts) && segment->format == GST_FORMAT_TIME) {
		if (pts < segment->start) // from before the place that was sought
			skip = MIN(frames, (int64_t)gst_util_uint64_scale_round(segment->start - pts, rate, GST_SECOND));
		if (GST_CLOCK_TIME_IS_VALID(segment->stop) && segment->stop >= pts)
			frames = MIN(frames, (int64_t)gst_util_uint64_scale_round(segment->stop - pts, rate, GST_SECOND));
		guint64 time = gst_segment_to_stream_time(segment, GST_FORMAT_TIME, MAX(pts, segment->start));
		// scaletempo's times trail by what it holds: between two jumps the count of frames is right
		if (GST_CLOCK_TIME_IS_VALID(time) && (player->landing || llabs((int64_t)time - media) > JUMP_MS * MS))
			media = (int64_t)time;
	}
	frames -= skip;
	if (frames > 0) {
		struct chunk *chunk = add_chunk(player, (int)frames, media, step);
		memcpy(chunk->data, (const float *)map.data + skip * channels, frames * channels * sizeof(float));
		player->round_empty = false;
		player->progress_at = now_ns();
		if (!player->first_at)
			player->first_at = player->progress_at;
		if (player->landing)
			landed(player, media);
	}
	gst_buffer_unmap(buffer, &map);
}

static void take_silence(struct media_player *player)
{
	int frames = SILENCE_RATE / 10;
	double step = 1e9 / SILENCE_RATE * player->speed;
	int64_t left = llround((player->duration_ns - player->silence_ns) / step);
	if (left <= 0) {
		player->eos = true;
		return;
	}
	frames = (int)MIN(frames, left);
	struct chunk *chunk = add_chunk(player, frames, player->silence_ns, step);
	memset(chunk->data, 0, (size_t)frames * player->channels * sizeof(float));
	player->silence_ns += llround(frames * step);
	player->round_empty = false;
}

// frames decoded and not yet heard, in ms
static int64_t ahead_ms(struct media_player *player)
{
	if (!player->rate)
		return 0;
	int64_t written = output_is_open(&player->out) ? (int64_t)(player->out_next - output_played(&player->out)) : 0;
	return (player->unwritten + written) * 1000 / player->rate;
}

static bool is_hungry(struct media_player *player)
{
	return !player->eos && !player->wanted && ahead_ms(player) < (player->remote ? REMOTE_AHEAD_MS : AHEAD_MS);
}

static void tell_buffered(struct media_player *player)
{
	if (!player->remote || !player->prepared || player->broken || player->duration_ns <= 0)
		return;
	int64_t end = player->duration_ns;
	// a seek to the end sets eos too
	bool whole = player->eos && (player->silent || (player->sink && gst_app_sink_is_eos(GST_APP_SINK(player->sink))));
	if (!whole) {
		if (!player->unwritten)
			return;
		end = player->end_ns;
	}
	int percent = (int)CLAMP(end * 100 / player->duration_ns, 0, 100);
	if (percent > player->percent) {
		player->percent = percent;
		tell(player, MEDIA_PLAYER_BUFFERED, percent, 0);
	}
}

static void take_frames(struct media_player *player)
{
	while (is_hungry(player)) {
		if (player->silent) {
			take_silence(player);
			continue;
		}
		GstSample *sample = gst_app_sink_try_pull_sample(GST_APP_SINK(player->sink), 0);
		if (sample) {
			take_sample(player, sample);
			gst_sample_unref(sample);
		} else {
			player->eos = gst_app_sink_is_eos(GST_APP_SINK(player->sink));
			break;
		}
	}
	if (player->eos && player->landing)
		landed(player, player->duration_ns >= 0 ? player->duration_ns : player->target_ns);
}

static bool can_seek(GstElement *pipeline)
{
	gboolean seekable = FALSE;
	GstQuery *query = gst_query_new_seeking(GST_FORMAT_TIME);
	if (gst_element_query(pipeline, query))
		gst_query_parse_seeking(query, NULL, &seekable, NULL, NULL);
	gst_query_unref(query);
	return seekable;
}

static int64_t length(struct media_player *player)
{
	gint64 duration;
	return gst_element_query_duration(player->pipeline, GST_FORMAT_TIME, &duration) && duration > 0 ? duration : -1;
}

static void prepared(struct media_player *player)
{
	player->one_speed = !player->silent && (!can_seek(player->pipeline) || (player->remote && !player->adaptive && !player->has_ranges && !player->gave_a_range));
	player->prepared = true;
	player->place_ns = 0;
	bool sped = player->speed != 1;
	if (player->one_speed)
		player->speed = 1;
	else if (sped)
		want_seek(player, 0, MEDIA_PLAYER_SEEK_CLOSEST);
	tell(player, MEDIA_PLAYER_PREPARED, player->duration_ns < 0 ? -1 : to_ms(player->duration_ns), player->one_speed);
	tell_buffered(player);
}

static void look_for_errors(struct media_player *player)
{
	int extra = 0;
	int64_t still = (now_ns() - player->progress_at) / MS;
	if (player->pipeline && !player->broken && take_error(player, &extra)) {
		player->broken = extra;
		player->progress_at = now_ns();
	} else if (player->broken && !player->eos && still > BROKEN_GRACE_MS) {
		player->eos = true;
	} else if (!player->broken && !player->silent && (is_hungry(player) || player->landing) && still > (player->remote ? REMOTE_STALL_MS : STALL_MS)) {
		player->broken = player->remote ? MEDIA_PLAYER_ERROR_TIMED_OUT : MEDIA_PLAYER_ERROR_MALFORMED;
		player->eos = true;
	}
}

static void prepare(struct media_player *player)
{
	bool waited = now_ns() - player->progress_at > NO_LENGTH_MS * MS;
	if (player->adaptive && !player->reopened) {
		player->reopened = true;
		pthread_mutex_unlock(&player->lock);
		open_pipeline(player);
		pthread_mutex_lock(&player->lock);
		player->broken = 0;
		player->progress_at = now_ns();
		return;
	}
	if (player->duration_ns < 0 && (player->has_streams || player->unwritten))
		player->duration_ns = length(player);
	if (player->unwritten) {
		// a file without its length: the parser guesses it from some frames, and the end tells it
		if (player->duration_ns < 0 && player->eos && !player->broken)
			player->duration_ns = player->end_ns;
		if (player->duration_ns >= 0 || player->eos || player->broken || !is_hungry(player) || now_ns() - player->first_at > NO_LENGTH_MS * MS)
			prepared(player);
	} else if (player->broken) {
		fail(player, player->broken);
	} else if (player->has_streams && !player->has_audio) {
		if (!player->has_video) {
			fail(player, MEDIA_PLAYER_ERROR_UNSUPPORTED);
		} else if (player->duration_ns >= 0) {
			player->silent = true;
			player->eos = false;
			player->rate = SILENCE_RATE;
			player->channels = 1;
			prepared(player);
			pthread_mutex_unlock(&player->lock);
			close_pipeline(player);
			pthread_mutex_lock(&player->lock);
		} else if (player->eos || waited) {
			fail(player, MEDIA_PLAYER_ERROR_UNSUPPORTED); // a picture
		}
	} else if (player->eos) {
		fail(player, MEDIA_PLAYER_ERROR_UNSUPPORTED);
	}
}

// Lets the lock go meanwhile.
static void seek(struct media_player *player)
{
	static const GstSeekFlags FLAGS[] = {
		[MEDIA_PLAYER_SEEK_PREVIOUS_SYNC] = GST_SEEK_FLAG_KEY_UNIT | GST_SEEK_FLAG_SNAP_BEFORE,
		[MEDIA_PLAYER_SEEK_NEXT_SYNC] = GST_SEEK_FLAG_KEY_UNIT | GST_SEEK_FLAG_SNAP_AFTER,
		[MEDIA_PLAYER_SEEK_CLOSEST_SYNC] = GST_SEEK_FLAG_KEY_UNIT | GST_SEEK_FLAG_SNAP_NEAREST,
		[MEDIA_PLAYER_SEEK_CLOSEST] = GST_SEEK_FLAG_ACCURATE,
	};
	int64_t target = player->target_ns;
	double speed = player->speed;
	GstSeekFlags flags = GST_SEEK_FLAG_FLUSH | FLAGS[player->mode];
	bool reopen = player->one_speed || !player->pipeline;
	player->wanted = false;
	player->landing = true;
	player->progress_at = now_ns();
	if (player->duration_ns >= 0 && target >= player->duration_ns) {
		player->eos = true;
		landed(player, player->duration_ns);
		return;
	}
	if (player->silent) {
		player->silence_ns = target;
		landed(player, target);
		return;
	}
	pthread_mutex_unlock(&player->lock);
	if (reopen || !gst_element_seek(player->sink, speed, GST_FORMAT_TIME, flags, GST_SEEK_TYPE_SET, target, GST_SEEK_TYPE_NONE, -1))
		open_pipeline(player); // from the start
	pthread_mutex_lock(&player->lock);
}

// the next round, once little of this one is left; a source without a frame has none
static void go_round(struct media_player *player)
{
	if (!player->eos || !player->looping || player->broken || player->wanted || player->completed || player->round_empty || ahead_ms(player) >= AHEAD_MS)
		return;
	player->eos = false;
	player->round++;
	player->round_empty = true;
	player->wanted = true;
	player->target_ns = 0;
	player->mode = MEDIA_PLAYER_SEEK_CLOSEST;
}

// Lets the lock go while the output opens.
static void feed(struct media_player *player)
{
	if (!player->started || player->moving)
		return;
	bool open = output_is_open(&player->out);
	if (!player->unwritten) {
		if (open && !player->eos && output_played(&player->out) == player->out_next)
			player->filling = true;
		if (open && !player->running && player->out_next > output_played(&player->out)) {
			output_start(&player->out);
			player->running = true;
		}
		return;
	}
	if (player->filling && !player->eos && player->unwritten * 1000 / player->rate < (player->remote ? REMOTE_STOCK_MS : STOCK_MS))
		return;
	player->filling = false;
	if (!open) {
		pthread_mutex_unlock(&player->lock);
		struct output out = output_open(player->rate, player->channels);
		pthread_mutex_lock(&player->lock);
		player->out = out;
		player->out_next = 0;
		if (player->out.device)
			media_out_gain(player->out.device, player->left, player->right);
		if (player->closing || !player->started || player->moving || !player->cursor)
			return;
	}
	while (player->cursor) {
		struct chunk *chunk = player->cursor;
		if (!chunk->written)
			chunk->out_at = player->out_next;
		int left = chunk->frames - chunk->written;
		int wrote = output_write(&player->out, chunk->at + (size_t)chunk->written * player->channels, left);
		chunk->written += wrote;
		player->out_next += wrote;
		player->unwritten -= wrote;
		if (wrote < left)
			break;
		player->cursor = chunk->next;
	}
	player->wrote = true;
	player->drain_since = 0;
	if (!player->running) {
		output_start(&player->out);
		player->running = true;
	}
}

static void finish(struct media_player *player)
{
	if (player->broken) {
		fail(player, player->broken);
		return;
	}
	if (player->duration_ns >= 0)
		player->place_ns = player->duration_ns;
	else
		heard_place(player);
	hold_output(player);
	drop_queue(player);
	player->started = false;
	player->completed = true;
	tell(player, MEDIA_PLAYER_COMPLETED, 0, 0);
}

static void look_for_end(struct media_player *player)
{
	if (!player->started || !player->eos || player->wanted || player->unwritten || (player->looping && !player->round_empty && !player->broken))
		return;
	if (!player->wrote) {
		finish(player);
		return;
	}
	if (output_played(&player->out) < player->out_next)
		return;
	if (!player->drain_since) {
		uint64_t heard;
		bool known = output_heard(&player->out, &heard);
		int64_t now = now_ns();
		player->drain_from = known ? heard : 0;
		player->drain_until = now + (known ? (int64_t)(player->out_next - MIN(heard, player->out_next)) * NS / player->rate : DEVICE_QUEUE_MS * MS);
		player->drain_since = now;
	}
	uint64_t heard;
	if (now_ns() >= player->drain_until || (output_heard(&player->out, &heard) && heard >= player->out_next))
		finish(player);
}

static void wait_for_change(struct media_player *player)
{
	struct timespec until;
	bool rests = player->failed || player->completed || (player->prepared && !player->started && !player->landing && !is_hungry(player));
	int64_t ms = rests ? 1000 : player->started ? TICK_MS : IDLE_MS;
	int64_t at = now_ns() + ms * MS;
	until.tv_sec = at / NS;
	until.tv_nsec = at % NS;
	pthread_cond_timedwait(&player->changed, &player->lock, &until);
}

static void free_player(struct media_player *player)
{
	output_close(&player->out);
	close_pipeline(player);
	drop_queue(player);
	if (player->fd >= 0)
		close(player->fd);
	pthread_cond_destroy(&player->changed);
	pthread_mutex_destroy(&player->lock);
	g_free(player->uri);
	g_free(player->user_agent);
	g_strfreev(player->cookies);
	free(player);
}

static void *work(void *arg)
{
	struct media_player *player = arg;
	bool opened = gst_init_check(NULL, NULL, NULL) && open_pipeline(player);
	pthread_mutex_lock(&player->lock);
	player->progress_at = now_ns();
	if (!opened && !player->failed)
		fail(player, MEDIA_PLAYER_ERROR_UNSUPPORTED);
	while (!player->closing) {
		if (!player->failed && player->wanted && player->prepared) {
			seek(player);
			continue;
		}
		if (!player->failed && !player->completed) {
			take_frames(player);
			look_for_errors(player);
			tell_buffered(player);
			if (!player->prepared) {
				prepare(player);
			} else {
				go_round(player);
				feed(player);
				look_for_end(player);
			}
			heard_place(player);
		}
		if (!player->closing && !(player->wanted && player->prepared && !player->failed))
			wait_for_change(player);
	}
	pthread_mutex_unlock(&player->lock);
	free_player(player);
	return NULL;
}

/* The slot's calls */

// the cookies of the Set-Cookie values that a request for uri has, "id=7" each; NULL: none
static char **request_cookies(const char *uri, const char *const *values)
{
	GUri *to = values ? g_uri_parse(uri, SOUP_HTTP_URI_FLAGS, NULL) : NULL;
	if (!to)
		return NULL;
	GPtrArray *cookies = g_ptr_array_new();
	for (; *values; values++) {
		SoupCookie *cookie = soup_cookie_parse(*values, to);
		if (cookie && soup_cookie_applies_to_uri(cookie, to))
			g_ptr_array_add(cookies, soup_cookie_to_cookie_header(cookie));
		g_clear_pointer(&cookie, soup_cookie_free);
	}
	g_uri_unref(to);
	g_ptr_array_add(cookies, NULL);
	return (char **)g_ptr_array_free(cookies, FALSE);
}

struct media_player *media_player_open(uint64_t token, const struct media_player_source *source)
{
	struct media_player *player = calloc(1, sizeof(*player));
	pthread_t thread;
	pthread_condattr_t monotonic;
	if (!player)
		abort();
	player->token = token;
	player->fd = -1;
	player->last = &player->first;
	player->duration_ns = -1;
	player->speed = player->left = player->right = 1;
	player->filling = true;
	pthread_mutex_init(&player->lock, NULL);
	pthread_condattr_init(&monotonic);
	pthread_condattr_setclock(&monotonic, CLOCK_MONOTONIC);
	pthread_cond_init(&player->changed, &monotonic);
	pthread_condattr_destroy(&monotonic);

	player->remote = !g_ascii_strncasecmp(source->path, "http://", 7) || !g_ascii_strncasecmp(source->path, "https://", 8);
	if (player->remote) {
		player->uri = g_strdup(source->path);
		player->user_agent = g_strdup(source->user_agent);
		player->cookies = request_cookies(source->path, source->cookies);
	} else {
		player->fd = open(source->path, O_RDONLY | O_CLOEXEC); // here: the app may delete the file next
		player->uri = g_strdup_printf("file:///proc/self/fd/%d", player->fd);
		if (player->fd < 0) {
			fprintf(stderr, "media: desktop-linux player: %s: %s\n", source->path, strerror(errno));
			fail(player, MEDIA_PLAYER_ERROR_IO);
		}
	}
	if (pthread_create(&thread, NULL, work, player))
		abort();
	pthread_detach(thread);
	return player;
}

void media_player_start(struct media_player *player)
{
	pthread_mutex_lock(&player->lock);
	if (!player->failed) {
		player->started = true;
		if (player->completed)
			want_seek(player, 0, MEDIA_PLAYER_SEEK_CLOSEST);
		pthread_cond_signal(&player->changed);
	}
	pthread_mutex_unlock(&player->lock);
}

void media_player_pause(struct media_player *player)
{
	pthread_mutex_lock(&player->lock);
	player->started = false;
	heard_place(player);
	hold_output(player);
	pthread_mutex_unlock(&player->lock);
}

void media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode)
{
	pthread_mutex_lock(&player->lock);
	if (player->failed) {
		// nothing follows an ERROR
	} else if (player->one_speed) {
		tell(player, MEDIA_PLAYER_SEEKED, 0, 0); // it can't, and stays
	} else {
		player->tell = true;
		want_seek(player, ms * MS, mode);
	}
	pthread_mutex_unlock(&player->lock);
}

// Rounds after the one heard now aren't played: what the output has of them is taken back.
static void end_after_this_round(struct media_player *player)
{
	hold_output(player);
	heard_place(player);
	struct chunk *heard = player->first;
	if (!heard || heard->round == player->round)
		return;
	if (output_is_open(&player->out)) {
		uint64_t frame = heard_frame(player);
		output_flush(&player->out);
		player->out_next = output_played(&player->out);
		if (heard->written && frame > heard->out_at) {
			int gone = (int)MIN(frame - heard->out_at, (uint64_t)heard->frames);
			heard->at += (size_t)gone * player->channels;
			heard->frames -= gone;
			heard->media_ns += (int64_t)(gone * heard->step_ns);
		}
	}
	struct chunk **end = &player->first;
	player->unwritten = 0;
	for (; *end && (*end)->round == heard->round; end = &(*end)->next) {
		(*end)->written = 0;
		player->unwritten += (*end)->frames;
	}
	free_chunks(*end);
	*end = NULL;
	player->last = end;
	player->cursor = player->first;
	player->round = heard->round;
	player->round_empty = player->wanted = player->landing = false;
	player->eos = true;
}

void media_player_loop(struct media_player *player, bool loop)
{
	pthread_mutex_lock(&player->lock);
	bool ends = player->looping && !loop;
	player->looping = loop;
	if (ends && !player->moving && !player->completed)
		end_after_this_round(player);
	pthread_cond_signal(&player->changed);
	pthread_mutex_unlock(&player->lock);
}

void media_player_gain(struct media_player *player, float left, float right)
{
	pthread_mutex_lock(&player->lock);
	player->left = left;
	player->right = right;
	if (player->out.device)
		media_out_gain(player->out.device, left, right);
	pthread_mutex_unlock(&player->lock);
}

bool media_player_speed(struct media_player *player, float speed)
{
	pthread_mutex_lock(&player->lock);
	bool can = speed == 1 || !player->one_speed;
	if (can && speed != player->speed) {
		int64_t at = place(player);
		player->speed = speed;
		if (player->prepared && !player->failed && !player->completed)
			want_seek(player, at, MEDIA_PLAYER_SEEK_CLOSEST);
	}
	pthread_mutex_unlock(&player->lock);
	return can;
}

int media_player_position(struct media_player *player)
{
	pthread_mutex_lock(&player->lock);
	int64_t at = player->prepared && !player->failed ? place(player) : 0;
	int ms = to_ms(player->duration_ns >= 0 ? MIN(at, player->duration_ns) : at);
	pthread_mutex_unlock(&player->lock);
	return ms;
}

void media_player_close(struct media_player *player)
{
	pthread_mutex_lock(&player->lock);
	player->closing = true;
	output_pause(&player->out);
	pthread_cond_signal(&player->changed);
	pthread_mutex_unlock(&player->lock); // the worker frees it
}
