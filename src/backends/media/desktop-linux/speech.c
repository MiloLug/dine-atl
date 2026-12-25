/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <libspeechd.h>
#include <math.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>

#include "src/shared/upcall.h"
#include "src/slots/media.h"

#ifndef SPEECH_OPEN_MS
	#define SPEECH_OPEN_MS 4000
#endif
#define QUALITY_NORMAL 300 // Voice.QUALITY_NORMAL

/* A connection to speech-dispatcher, with a libspeechd thread of its own. Its messages have
 * priority MESSAGE: the apps' queue behind each other in the daemon, where TEXT would cut the
 * others off. */
struct media_speech {
	struct media_speech *next; // under lock, as the rest
	SPDConnection *connection;
	int client_id;
	void *owner;
	uint64_t utterance; // 0: none
	int said, over;     // message ids: the last one's, and the last whose events are no longer wanted
	char *voice;        // the last set
};

struct daemon {
	SPDConnection *connection;
	struct media_speech_voice *voices;
	int n_voices;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct media_speech *speeches; // the newest first: a restarted daemon gives its client ids again

// spd_open2 waits for ever for a daemon that doesn't answer: a thread calls it, and its caller may
// leave. One runs at a time, or each try would leave a thread behind.
static pthread_mutex_t connecting_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t connected; // on CLOCK_MONOTONIC
static struct connecting {
	bool done;
	bool left; // nobody waits for it
	struct daemon daemon;
} *connecting;

// under lock
static struct media_speech *speech_of(size_t client_id)
{
	for (struct media_speech *speech = speeches; speech; speech = speech->next) {
		if ((size_t)speech->client_id == client_id)
			return speech;
	}
	return NULL;
}

// on libspeechd's thread, which also delivers the replies: a libspeechd call here would hang. An
// event may come before spd_say returned the message's id.
static void on_event(size_t message, size_t client, SPDNotificationType type)
{
	if (type != SPD_EVENT_BEGIN && type != SPD_EVENT_END && type != SPD_EVENT_CANCEL)
		return;
	pthread_mutex_lock(&lock);
	struct media_speech *speech = speech_of(client);
	uint64_t utterance = speech && (int)message > speech->over ? speech->utterance : 0;
	void *owner = utterance ? speech->owner : NULL;
	if (utterance && type != SPD_EVENT_BEGIN) {
		speech->over = (int)message;
		speech->utterance = 0;
	}
	pthread_mutex_unlock(&lock);
	if (utterance)
		atl_upcall_media_speech(owner, utterance, type == SPD_EVENT_BEGIN ? MEDIA_SPEECH_STARTED : type == SPD_EVENT_END ? MEDIA_SPEECH_DONE : MEDIA_SPEECH_FAILED);
}

static char *copy(const char *string)
{
	char *new = strdup(string);
	if (!new)
		abort();
	return new;
}

// espeak-ng's voices come once per variant, thousands in all
static bool plain(const SPDVoice *voice)
{
	return !voice->variant || !*voice->variant || !strcmp(voice->variant, "none");
}

static bool alive(SPDConnection *connection)
{
	int fd = spd_fd(connection); // -1 once libspeechd's thread saw the end
	if (fd < 0)
		return false;
	char byte;
	ssize_t n = recv(fd, &byte, 1, MSG_PEEK | MSG_DONTWAIT);
	return n > 0 || (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR));
}

static bool connect_daemon(struct daemon *daemon)
{
	char *error = NULL;
	SPDConnection *connection = spd_open2("dine", "speech", NULL, SPD_MODE_THREADED, NULL, 1, &error);
	if (!connection) {
		fprintf(stderr, "media: no speech-dispatcher: %s\n", error ? error : "no reason given");
		free(error);
		return false;
	}
	// spd_open2 gives a connection its daemon closed meanwhile, whose lists libspeechd reads through NULL
	if (!alive(connection)) {
		fprintf(stderr, "media: speech-dispatcher left\n");
		spd_close(connection);
		return false;
	}
	// the dummy module, a daemon's without a usable one, starts messages and never ends them
	char *module = spd_get_output_module(connection);
	SPDVoice **voices = module && strcmp(module, "dummy") ? spd_list_synthesis_voices(connection) : NULL;
	free(module);
	int n = 0;
	for (int i = 0; voices && voices[i]; i++)
		n += plain(voices[i]);
	if (!n) {
		fprintf(stderr, "media: speech-dispatcher has no voice\n");
		if (voices)
			free_spd_voices(voices);
		spd_close(connection);
		return false;
	}
	struct media_speech_voice *list = calloc(n, sizeof(*list));
	if (!list)
		abort();
	int at = 0;
	for (int i = 0; voices[i]; i++) {
		if (!plain(voices[i]))
			continue;
		list[at] = (struct media_speech_voice){copy(voices[i]->name), copy(voices[i]->language ? voices[i]->language : "und"), QUALITY_NORMAL, true};
		for (int before = 0; before < at && list[at].preferred; before++)
			list[at].preferred = strcmp(list[before].language, list[at].language) != 0;
		at++;
	}
	free_spd_voices(voices);
	*daemon = (struct daemon){connection, list, n};
	return true;
}

static void discard(struct daemon *daemon)
{
	if (!daemon->connection)
		return;
	spd_close(daemon->connection);
	for (int i = 0; i < daemon->n_voices; i++) {
		free(daemon->voices[i].id);
		free(daemon->voices[i].language);
	}
	free(daemon->voices);
}

static void *run_connect(void *data)
{
	struct connecting *own = data;
	struct daemon daemon = {0};
	connect_daemon(&daemon);
	pthread_mutex_lock(&connecting_lock);
	own->daemon = daemon;
	own->done = true;
	bool left = own->left;
	if (left)
		connecting = NULL;
	pthread_cond_broadcast(&connected);
	pthread_mutex_unlock(&connecting_lock);
	if (left) {
		discard(&daemon);
		free(own);
	}
	return NULL;
}

static void init_connected(void)
{
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&connected, &attr);
	pthread_condattr_destroy(&attr);
}

struct media_speech *media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices)
{
	static pthread_once_t once = PTHREAD_ONCE_INIT;
	pthread_once(&once, init_connected);
	struct timespec until;
	clock_gettime(CLOCK_MONOTONIC, &until);
	until.tv_nsec += SPEECH_OPEN_MS % 1000 * 1000000L;
	until.tv_sec += SPEECH_OPEN_MS / 1000 + until.tv_nsec / 1000000000;
	until.tv_nsec %= 1000000000;

	struct daemon daemon = {0};
	pthread_mutex_lock(&connecting_lock);
	int late = 0;
	while (connecting && !late)
		late = pthread_cond_timedwait(&connected, &connecting_lock, &until);
	if (!connecting) {
		struct connecting *own = connecting = calloc(1, sizeof(*own));
		if (!own)
			abort();
		pthread_t thread;
		if (pthread_create(&thread, NULL, run_connect, own)) {
			own->done = true;
		} else {
			pthread_detach(thread);
			while (!own->done && !late)
				late = pthread_cond_timedwait(&connected, &connecting_lock, &until);
		}
		if (own->done) {
			daemon = own->daemon;
			free(own);
			connecting = NULL;
			pthread_cond_broadcast(&connected);
		} else {
			own->left = true;
		}
	}
	pthread_mutex_unlock(&connecting_lock);
	if (!daemon.connection) {
		if (late)
			fprintf(stderr, "media: speech-dispatcher didn't answer in %d ms\n", SPEECH_OPEN_MS);
		return NULL;
	}

	struct media_speech *speech = calloc(1, sizeof(*speech));
	if (!speech)
		abort();
	speech->connection = daemon.connection;
	speech->client_id = spd_get_client_id(daemon.connection);
	speech->owner = owner;
	pthread_mutex_lock(&lock);
	speech->next = speeches;
	speeches = speech;
	pthread_mutex_unlock(&lock);
	speech->connection->callback_begin = speech->connection->callback_end = speech->connection->callback_cancel = on_event;
	spd_set_notification_on(speech->connection, SPD_ALL);
	*voices = daemon.voices;
	*n_voices = daemon.n_voices;
	return speech;
}

static int clamp(double value)
{
	return value < -100 ? -100 : value > 100 ? 100 : (int)lround(value);
}

bool media_speech_say(struct media_speech *speech, uint64_t utterance, const char *text, const struct media_speech_params *params)
{
	SPDConnection *connection = speech->connection;
	if (!speech->voice || strcmp(speech->voice, params->voice)) {
		if (spd_set_synthesis_voice(connection, params->voice))
			return false;
		free(speech->voice);
		speech->voice = copy(params->voice);
	}
	// SSIP's scales have no unit: its ends stand for three times and a third of the rate, an octave of the pitch
	if (spd_set_voice_rate(connection, clamp(100 * log(params->rate / 100.0) / log(3))) ||
	    spd_set_voice_pitch(connection, clamp(100 * log2(params->pitch / 100.0))) ||
	    spd_set_volume(connection, clamp(200 * params->volume - 100)))
		return false;
	pthread_mutex_lock(&lock);
	speech->utterance = utterance;
	pthread_mutex_unlock(&lock);
	int message = spd_say(connection, SPD_MESSAGE, text);
	pthread_mutex_lock(&lock);
	if (message > 0)
		speech->said = message;
	else
		speech->utterance = 0;
	pthread_mutex_unlock(&lock);
	return message > 0;
}

void media_speech_stop(struct media_speech *speech)
{
	pthread_mutex_lock(&lock);
	speech->utterance = 0;
	speech->over = speech->said;
	pthread_mutex_unlock(&lock);
	spd_cancel(speech->connection);
}

bool media_speech_alive(struct media_speech *speech)
{
	return alive(speech->connection);
}

void media_speech_close(struct media_speech *speech)
{
	media_speech_stop(speech); // the daemon goes on with a client's messages after the client left
	pthread_mutex_lock(&lock);
	for (struct media_speech **at = &speeches; *at; at = &(*at)->next) {
		if (*at == speech) {
			*at = speech->next;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	spd_close(speech->connection);
	free(speech->voice);
	free(speech);
}
