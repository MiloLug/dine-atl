/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "src/slots/loop.h"

#include "app_services.h"
#include "media_hooks.h"
#include "speech_service.h"
#include "upcall.h"

#define ALIVE_CHECK_MS 1000

struct speech_client {
	struct speech_client *next; // in its app's list until it closes
	struct speech_app *app;
	int refs;     // its owner's, its utterances' and its events' on their way
	void *object; // NULL once it closed
	bool opening; // its init event is due
};

struct utterance {
	struct utterance *next;
	struct speech_client *client;
	uint64_t token;
	char *id;
	char *text, *voice; // the worker takes them; text NULL: silence
	int64_t silence_ms;
	struct media_speech_params params;
};

struct speech_app {
	struct atl_app *app;
	pthread_mutex_t lock;
	pthread_cond_t wake; // the worker's, and an end's that waits for it
	struct speech_client *clients;
	struct utterance *head, **tail;
	struct utterance *current;
	bool current_started;
	uint64_t last_token;
	struct media_speech_voice *voices;
	int n_voices;
	bool stop_wanted; // the speech still says what isn't current any more
	bool working;     // the worker runs
};

struct event {
	struct speech_client *client;
	bool init;
	enum speech_event event;
	char *id;
	int arg;
};

static int64_t now_ns(void)
{
	struct timespec ts;
#ifdef __APPLE__
	clock_gettime(CLOCK_UPTIME_RAW, &ts);
#else
	clock_gettime(CLOCK_MONOTONIC, &ts);
#endif
	return (int64_t)ts.tv_sec * 1000000000 + ts.tv_nsec;
}

// under the lock
static void wait_until(struct speech_app *s, int64_t until)
{
#ifdef __APPLE__
	// Darwin's condition variables wait on no monotonic clock
	int64_t left = until - now_ns();
	if (left <= 0)
		return;
	struct timespec ts = {left / 1000000000, left % 1000000000};
	pthread_cond_timedwait_relative_np(&s->wake, &s->lock, &ts);
#else
	struct timespec ts = {until / 1000000000, until % 1000000000};
	pthread_cond_timedwait(&s->wake, &s->lock, &ts);
#endif
}

static void *allocate(size_t size)
{
	void *new = calloc(1, size);
	if (!new)
		abort();
	return new;
}

static char *copy(const char *string)
{
	char *new = string ? strdup(string) : NULL;
	if (string && !new)
		abort();
	return new;
}

static struct speech_app *speech_app_of(struct atl_app *app)
{
	static pthread_mutex_t making = PTHREAD_MUTEX_INITIALIZER;
	pthread_mutex_lock(&making);
	struct speech_app **at = atl_app_speech(app);
	if (!*at) {
		struct speech_app *s = allocate(sizeof(*s));
		s->app = app;
		s->tail = &s->head;
		pthread_mutex_init(&s->lock, NULL);
		pthread_condattr_t attr;
		pthread_condattr_init(&attr);
#ifndef __APPLE__
		pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
#endif
		pthread_cond_init(&s->wake, &attr);
		pthread_condattr_destroy(&attr);
		*at = s;
	}
	struct speech_app *s = *at;
	pthread_mutex_unlock(&making);
	return s;
}

// under the lock
static void unref(struct speech_client *client)
{
	if (--client->refs == 0)
		free(client);
}

static void deliver(void *data)
{
	struct event *event = data;
	struct speech_app *s = event->client->app;
	pthread_mutex_lock(&s->lock);
	void *object = event->client->object ? speech_object_dup(event->client->object) : NULL;
	unref(event->client);
	pthread_mutex_unlock(&s->lock);
	if (object) {
		if (event->init)
			speech_object_init(object, event->arg);
		else
			speech_object_event(object, event->event, event->id, event->arg);
	}
	free(event->id);
	free(event);
}

// under the lock, which keeps the events in order; takes id
static void post(struct speech_client *client, bool init, enum speech_event what, char *id, int arg)
{
	if (!client->object || (!init && !id)) {
		free(id);
		return;
	}
	struct event *event = allocate(sizeof(*event));
	*event = (struct event){client, init, what, id, arg};
	client->refs++;
	if (!loop_main_post(atl_app_loop(client->app->app), deliver, event)) {
		unref(client);
		free(id);
		free(event);
	}
}

// under the lock
static void free_utterance(struct utterance *u)
{
	unref(u->client);
	free(u->id);
	free(u->text);
	free(u->voice);
	free(u);
}

// under the lock: the current one started, unless that was told
static void started(struct speech_app *s)
{
	if (s->current_started)
		return;
	s->current_started = true;
	post(s->current->client, false, SPEECH_STARTED, copy(s->current->id), 0);
}

// under the lock: the last event of the current one
static void finish(struct speech_app *s, enum speech_event event, int arg)
{
	struct utterance *u = s->current;
	s->current = NULL;
	post(u->client, false, event, u->id, arg);
	u->id = NULL;
	free_utterance(u);
	pthread_cond_broadcast(&s->wake);
}

// under the lock: client's utterances, everyone's for NULL, are dropped with a STOPPED each
static void drop(struct speech_app *s, struct speech_client *client)
{
	if (s->current && (!client || s->current->client == client)) {
		if (s->current->silence_ms < 0)
			s->stop_wanted = true;
		finish(s, SPEECH_STOPPED, s->current_started);
	}
	for (struct utterance **at = &s->head; *at;) {
		struct utterance *u = *at;
		if (client && u->client != client) {
			at = &u->next;
			continue;
		}
		*at = u->next;
		post(u->client, false, SPEECH_STOPPED, u->id, false);
		u->id = NULL;
		free_utterance(u);
	}
	s->tail = &s->head;
	while (*s->tail)
		s->tail = &(*s->tail)->next;
}

// under the lock
static void fail_all(struct speech_app *s, int error)
{
	if (s->current)
		finish(s, SPEECH_FAILED, error);
	while (s->head) {
		struct utterance *u = s->head;
		s->head = u->next;
		post(u->client, false, SPEECH_FAILED, u->id, error);
		u->id = NULL;
		free_utterance(u);
	}
	s->tail = &s->head;
}

void speech_service_free_voices(struct media_speech_voice *voices, int n)
{
	for (int i = 0; i < n; i++) {
		free(voices[i].id);
		free(voices[i].language);
	}
	free(voices);
}

// under the lock
static void answer_opening(struct speech_app *s, bool ok)
{
	for (struct speech_client *client = s->clients; client; client = client->next) {
		if (client->opening) {
			client->opening = false;
			post(client, true, 0, NULL, ok);
		}
	}
}

// under the lock
static bool any_opening(struct speech_app *s)
{
	for (struct speech_client *client = s->clients; client; client = client->next) {
		if (client->opening)
			return true;
	}
	return false;
}

static void *work(void *arg)
{
	struct speech_app *s = arg;
	struct media_speech *speech = NULL;
	bool fresh = false; // speech was asked to say nothing yet
	int64_t silence_until = 0;
	pthread_mutex_lock(&s->lock);
	for (;;) {
		if (s->stop_wanted) {
			s->stop_wanted = false;
			if (speech) {
				pthread_mutex_unlock(&s->lock);
				atl_media_speech_stop(speech);
				pthread_mutex_lock(&s->lock);
			}
		} else if (!s->clients) {
			if (!speech)
				break;
			pthread_mutex_unlock(&s->lock);
			atl_media_speech_close(speech);
			pthread_mutex_lock(&s->lock);
			speech = NULL;
		} else if (!speech && (s->head || any_opening(s))) {
			pthread_mutex_unlock(&s->lock);
			struct media_speech_voice *voices = NULL;
			int n = 0;
			speech = atl_media_speech_open(s, &voices, &n);
			fresh = true;
			pthread_mutex_lock(&s->lock);
			if (speech) {
				speech_service_free_voices(s->voices, s->n_voices);
				s->voices = voices;
				s->n_voices = n;
			} else {
				answer_opening(s, false);
				fail_all(s, SPEECH_ERROR_SERVICE);
			}
		} else if (any_opening(s)) {
			answer_opening(s, true);
		} else if (!s->current && s->head && !fresh) {
			// one that died while idle: the next open says what waits
			pthread_mutex_unlock(&s->lock);
			fresh = atl_media_speech_alive(speech);
			if (!fresh)
				atl_media_speech_close(speech);
			pthread_mutex_lock(&s->lock);
			if (!fresh)
				speech = NULL;
		} else if (!s->current && s->head) {
			fresh = false;
			struct utterance *u = s->current = s->head;
			s->head = u->next;
			if (!s->head)
				s->tail = &s->head;
			s->current_started = false;
			if (u->silence_ms >= 0) {
				started(s);
				silence_until = now_ns() + u->silence_ms * 1000000;
				continue;
			}
			// its own from here: a drop while it is handed over frees the utterance
			uint64_t token = u->token;
			char *text = u->text, *voice = u->voice;
			struct media_speech_params params = u->params;
			params.voice = voice;
			u->text = u->voice = NULL;
			pthread_mutex_unlock(&s->lock);
			bool said = atl_media_speech_say(speech, token, text, &params);
			free(text);
			free(voice);
			bool alive = said || atl_media_speech_alive(speech);
			if (!alive)
				atl_media_speech_close(speech);
			pthread_mutex_lock(&s->lock);
			if (!alive)
				speech = NULL;
			if (!said && s->current && s->current->token == token)
				finish(s, SPEECH_FAILED, alive ? SPEECH_ERROR_SYNTHESIS : SPEECH_ERROR_SERVICE);
		} else if (s->current && s->current->silence_ms >= 0) {
			if (now_ns() >= silence_until)
				finish(s, SPEECH_DONE, 0);
			else
				wait_until(s, silence_until);
		} else if (s->current) {
			uint64_t token = s->current->token;
			int64_t check = now_ns() + ALIVE_CHECK_MS * 1000000LL;
			while (s->current && s->current->token == token && !s->stop_wanted && !any_opening(s) && now_ns() < check)
				wait_until(s, check);
			if (!s->current || s->current->token != token || s->stop_wanted || any_opening(s))
				continue;
			pthread_mutex_unlock(&s->lock);
			bool alive = atl_media_speech_alive(speech);
			if (!alive)
				atl_media_speech_close(speech);
			pthread_mutex_lock(&s->lock);
			if (!alive) {
				speech = NULL;
				fail_all(s, SPEECH_ERROR_SERVICE);
			}
		} else {
			pthread_cond_wait(&s->wake, &s->lock);
		}
	}
	s->working = false;
	pthread_cond_broadcast(&s->wake);
	pthread_mutex_unlock(&s->lock);
	return NULL;
}

struct speech_client *speech_service_open(struct atl_app *app, void *object)
{
	struct speech_app *s = speech_app_of(app);
	struct speech_client *client = NULL;
	pthread_mutex_lock(&s->lock);
	if (!atl_app_services_over(app)) {
		if (!s->working) {
			pthread_t thread;
			if (pthread_create(&thread, NULL, work, s)) {
				fprintf(stderr, "speech: no thread\n");
				pthread_mutex_unlock(&s->lock);
				return NULL;
			}
			pthread_detach(thread);
			s->working = true;
		}
		client = allocate(sizeof(*client));
		*client = (struct speech_client){.next = s->clients, .app = s, .refs = 1, .object = object, .opening = true};
		s->clients = client;
		pthread_cond_broadcast(&s->wake);
	}
	pthread_mutex_unlock(&s->lock);
	return client;
}

// under the lock; returns the object to free without it
static void *close_client(struct speech_app *s, struct speech_client *client)
{
	void *object = client->object;
	client->object = NULL; // first: the drop's events go nowhere
	drop(s, client);
	for (struct speech_client **at = &s->clients; *at; at = &(*at)->next) {
		if (*at == client) {
			*at = client->next;
			break;
		}
	}
	pthread_cond_broadcast(&s->wake);
	return object;
}

void speech_service_close(struct speech_client *client)
{
	struct speech_app *s = client->app;
	pthread_mutex_lock(&s->lock);
	void *object = client->object ? close_client(s, client) : NULL;
	unref(client);
	pthread_mutex_unlock(&s->lock);
	if (object)
		speech_object_free(object);
}

static bool blank(const char *text)
{
	return !text[strspn(text, " \t\r\n\f\v")];
}

static bool enqueue(struct speech_client *client, struct utterance *u, enum speech_queue_mode mode, const char *id)
{
	struct speech_app *s = client->app;
	pthread_mutex_lock(&s->lock);
	bool open = client->object;
	u->client = client;
	client->refs++;
	if (open) {
		if (mode == SPEECH_QUEUE_FLUSH || mode == SPEECH_QUEUE_DESTROY)
			drop(s, mode == SPEECH_QUEUE_DESTROY ? NULL : client);
		u->token = ++s->last_token;
		u->id = copy(id);
		*s->tail = u;
		s->tail = &u->next;
		pthread_cond_broadcast(&s->wake);
	} else {
		free_utterance(u);
	}
	pthread_mutex_unlock(&s->lock);
	return open;
}

bool speech_service_speak(struct speech_client *client, const char *text, enum speech_queue_mode mode, const char *id,
                          const struct media_speech_params *params)
{
	struct utterance *u = allocate(sizeof(*u));
	// a synthesizer may give no event for a text with nothing to say; libspeechd hangs on an empty one
	if (!blank(text)) {
		u->silence_ms = -1;
		u->text = copy(text);
		u->voice = copy(params->voice);
		u->params = *params;
	}
	return enqueue(client, u, mode, id);
}

bool speech_service_silence(struct speech_client *client, int64_t duration_ms, enum speech_queue_mode mode, const char *id)
{
	struct utterance *u = allocate(sizeof(*u));
	int64_t max_ms = INT64_C(1) << 40; // the deadline in ns stays in range
	u->silence_ms = duration_ms < 0 ? 0 : duration_ms > max_ms ? max_ms : duration_ms;
	return enqueue(client, u, mode, id);
}

bool speech_service_stop(struct speech_client *client)
{
	struct speech_app *s = client->app;
	pthread_mutex_lock(&s->lock);
	bool open = client->object;
	if (open)
		drop(s, client);
	pthread_mutex_unlock(&s->lock);
	return open;
}

bool speech_service_speaking(struct speech_client *client)
{
	struct speech_app *s = client->app;
	pthread_mutex_lock(&s->lock);
	bool speaking = s->current || s->head;
	pthread_mutex_unlock(&s->lock);
	return speaking;
}

int speech_service_voices(struct speech_client *client, struct media_speech_voice **voices)
{
	struct speech_app *s = client->app;
	pthread_mutex_lock(&s->lock);
	int n = s->n_voices;
	struct media_speech_voice *copies = allocate((n + 1) * sizeof(*copies));
	for (int i = 0; i < n; i++) {
		copies[i] = s->voices[i];
		copies[i].id = copy(s->voices[i].id);
		copies[i].language = copy(s->voices[i].language);
	}
	pthread_mutex_unlock(&s->lock);
	*voices = copies;
	return n;
}

void atl_upcall_media_speech(void *owner, uint64_t utterance, enum media_speech_event event)
{
	struct speech_app *s = owner;
	pthread_mutex_lock(&s->lock);
	if (s->current && s->current->token == utterance) {
		if (event != MEDIA_SPEECH_FAILED)
			started(s);
		if (event == MEDIA_SPEECH_DONE)
			finish(s, SPEECH_DONE, 0);
		else if (event == MEDIA_SPEECH_FAILED)
			finish(s, SPEECH_FAILED, SPEECH_ERROR_SYNTHESIS);
	}
	pthread_mutex_unlock(&s->lock);
}

void speech_service_app_end(struct atl_app *app)
{
	struct speech_app *s = speech_app_of(app);
	int64_t until = now_ns() + SPEECH_END_MS * 1000000LL;
	pthread_mutex_lock(&s->lock);
	while (s->clients) {
		void *object = close_client(s, s->clients);
		pthread_mutex_unlock(&s->lock);
		speech_object_free(object);
		pthread_mutex_lock(&s->lock);
	}
	while (s->working && now_ns() < until)
		wait_until(s, until);
	pthread_mutex_unlock(&s->lock);
}
