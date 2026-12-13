#include <fcntl.h>
#include <gtk/gtk.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/media.h"

/* GtkMediaFile streams the file for each voice: no rate, one gain (the louder side's), no 1 MB cap.
 * GTK calls run queued on its main context, in order, never waited for: a caller may hold the
 * service's voice lock. */

struct media_sound {
	// the file's, open: it may be deleted once the load returns
	int fd;
	char *path; // /proc/self/fd/<fd>
	uint64_t token;
	int refs; // main context: the load's until its end or the unload, the voices'
	bool loading;
};

struct media_voice {
	struct media_sound *sound;
	atomic_bool active;
	// main context
	GtkMediaStream *stream;
	int loops;
};

enum op_kind { LOAD, UNLOAD, PLAY, STOP, PAUSE, RESUME, GAIN, LOOPS };

struct op {
	enum op_kind kind;
	struct media_sound *sound;
	struct media_voice *voice;
	float gain;
	int loops;
};

static void sound_drop(struct media_sound *sound)
{
	if (--sound->refs)
		return;
	if (sound->fd >= 0)
		close(sound->fd);
	g_free(sound->path);
	free(sound);
}

static void load_ended(GtkMediaStream *stream, struct media_sound *sound, bool ok)
{
	if (!sound->loading)
		return;
	sound->loading = false;
	g_signal_handlers_disconnect_by_data(stream, sound);
	g_object_unref(stream);
	atl_upcall_media_sound_loaded(sound->token, ok);
	sound_drop(sound);
}

static void on_load_prepared(GObject *object, GParamSpec *pspec, gpointer data)
{
	GtkMediaStream *stream = GTK_MEDIA_STREAM(object);
	load_ended(stream, data, !gtk_media_stream_get_error(stream) && gtk_media_stream_has_audio(stream));
}

static void on_load_error(GObject *object, GParamSpec *pspec, gpointer data)
{
	load_ended(GTK_MEDIA_STREAM(object), data, false);
}

static void voice_end(struct media_voice *voice)
{
	atomic_store(&voice->active, false);
	if (voice->stream) {
		g_signal_handlers_disconnect_by_data(voice->stream, voice);
		gtk_media_stream_pause(voice->stream);
		g_object_unref(voice->stream);
		voice->stream = NULL;
	}
}

static void on_voice_ended(GObject *object, GParamSpec *pspec, gpointer data)
{
	struct media_voice *voice = data;
	GtkMediaStream *stream = GTK_MEDIA_STREAM(object);
	if (!gtk_media_stream_get_ended(stream))
		return;
	if (voice->loops > 0) {
		voice->loops--;
		gtk_media_stream_seek(stream, 0);
		gtk_media_stream_play(stream);
		return;
	}
	voice_end(voice);
}

static void on_voice_error(GObject *object, GParamSpec *pspec, gpointer data)
{
	voice_end(data);
}

static gboolean run(gpointer data)
{
	struct op *op = data;
	struct media_voice *voice = op->voice;
	switch (op->kind) {
		case LOAD: {
			GtkMediaStream *stream = gtk_media_file_new_for_filename(op->sound->path);
			g_signal_connect(stream, "notify::prepared", G_CALLBACK(on_load_prepared), op->sound);
			g_signal_connect(stream, "notify::error", G_CALLBACK(on_load_error), op->sound);
			// GTK with no media backend sets the error as it makes the stream
			if (gtk_media_stream_get_error(stream))
				on_load_error(G_OBJECT(stream), NULL, op->sound);
			break;
		}
		case UNLOAD:
			sound_drop(op->sound);
			break;
		case PLAY:
			voice->sound->refs++;
			voice->stream = gtk_media_file_new_for_filename(voice->sound->path);
			gtk_media_stream_set_volume(voice->stream, op->gain);
			gtk_media_stream_set_loop(voice->stream, voice->loops < 0);
			g_signal_connect(voice->stream, "notify::ended", G_CALLBACK(on_voice_ended), voice);
			g_signal_connect(voice->stream, "notify::error", G_CALLBACK(on_voice_error), voice);
			if (gtk_media_stream_get_error(voice->stream))
				voice_end(voice);
			else
				gtk_media_stream_play(voice->stream);
			break;
		case STOP:
			voice_end(voice);
			sound_drop(voice->sound);
			free(voice);
			break;
		case PAUSE:
			if (voice->stream)
				gtk_media_stream_pause(voice->stream);
			break;
		case RESUME:
			if (voice->stream)
				gtk_media_stream_play(voice->stream);
			break;
		case GAIN:
			if (voice->stream)
				gtk_media_stream_set_volume(voice->stream, op->gain);
			break;
		case LOOPS:
			voice->loops = op->loops;
			if (voice->stream)
				gtk_media_stream_set_loop(voice->stream, op->loops < 0);
			break;
	}
	free(op);
	return G_SOURCE_REMOVE;
}

static void queue(enum op_kind kind, struct media_sound *sound, struct media_voice *voice, float gain, int loops)
{
	struct op *op = malloc(sizeof(*op));
	if (!op)
		abort();
	*op = (struct op){kind, sound, voice, gain, loops};
	g_idle_add_full(G_PRIORITY_DEFAULT, run, op, NULL);
}

struct media_sound *media_sound_load(const char *path, uint64_t token)
{
	struct media_sound *sound = calloc(1, sizeof(*sound));
	if (!sound)
		abort();
	sound->fd = open(path, O_RDONLY | O_CLOEXEC);
	sound->path = g_strdup_printf("/proc/self/fd/%d", sound->fd);
	sound->token = token;
	sound->refs = 2; // the load's and the unload's
	sound->loading = true;
	queue(LOAD, sound, NULL, 0, 0);
	return sound;
}

void media_sound_unload(struct media_sound *sound)
{
	queue(UNLOAD, sound, NULL, 0, 0);
}

static float gain_of(float left, float right)
{
	return left > right ? left : right;
}

struct media_voice *media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate)
{
	struct media_voice *voice = calloc(1, sizeof(*voice));
	if (!voice)
		abort();
	voice->sound = sound;
	voice->loops = loops;
	atomic_store(&voice->active, true);
	queue(PLAY, NULL, voice, gain_of(left, right), 0);
	return voice;
}

void media_voice_stop(struct media_voice *voice)
{
	queue(STOP, NULL, voice, 0, 0);
}

void media_voice_pause(struct media_voice *voice)
{
	queue(PAUSE, NULL, voice, 0, 0);
}

void media_voice_resume(struct media_voice *voice)
{
	queue(RESUME, NULL, voice, 0, 0);
}

void media_voice_gain(struct media_voice *voice, float left, float right)
{
	queue(GAIN, NULL, voice, gain_of(left, right), 0);
}

void media_voice_rate(struct media_voice *voice, float rate)
{
}

void media_voice_loops(struct media_voice *voice, int loops)
{
	queue(LOOPS, NULL, voice, 0, loops);
}

bool media_voice_active(struct media_voice *voice)
{
	return atomic_load(&voice->active);
}
