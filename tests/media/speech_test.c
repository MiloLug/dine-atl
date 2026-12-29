/* SPDX-License-Identifier: MIT */
/* The shared speech service on a fake backend that logs what it says and ends it when told: the
 * queue in order, a flush or stop of one client's utterances and not another's, one that comes
 * while the backend takes the text, blank texts and silences, failures, a backend that died, the
 * close with the last client and an app's end: its queue empty, its connection closed, its objects
 * freed with events undelivered, within a bound while the backend hangs. The main loop is a queue
 * the test runs, so an event shows where the app's looper would. The fake counts overlapping calls,
 * and each of its calls sends a stale event, which hangs a service that holds its lock. */

#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "src/slots/loop.h"
#include "src/shared/speech_service.h"
#include "src/shared/upcall.h"
#include "tests/shared/services_over.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int64_t now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static void sleep_ms(int ms)
{
	struct timespec ts = {ms / 1000, (ms % 1000) * 1000000L};
	nanosleep(&ts, NULL);
}

// the app's loop

struct post {
	struct post *next;
	void (*fn)(void *data);
	void *data;
};

struct loop_main {
	pthread_mutex_t lock;
	struct post *head, **tail;
	bool quit;
};

struct atl_app {
	struct loop_main loop;
	struct speech_app *speech;
};

static struct atl_app *new_app(void)
{
	struct atl_app *app = calloc(1, sizeof(*app));
	pthread_mutex_init(&app->loop.lock, NULL);
	app->loop.tail = &app->loop.head;
	return app;
}

struct loop_main *atl_app_loop(struct atl_app *app)
{
	return &app->loop;
}

struct speech_app **atl_app_speech(struct atl_app *app)
{
	return &app->speech;
}

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	pthread_mutex_lock(&loop->lock);
	bool taken = !loop->quit;
	if (taken) {
		struct post *post = calloc(1, sizeof(*post));
		*post = (struct post){NULL, fn, data};
		*loop->tail = post;
		loop->tail = &post->next;
	}
	pthread_mutex_unlock(&loop->lock);
	return taken;
}

static void run_loop(struct atl_app *app)
{
	for (;;) {
		pthread_mutex_lock(&app->loop.lock);
		struct post *post = app->loop.head;
		if (post && !(app->loop.head = post->next))
			app->loop.tail = &app->loop.head;
		pthread_mutex_unlock(&app->loop.lock);
		if (!post)
			return;
		post->fn(post->data);
		free(post);
	}
}

// the objects: an event log each, on the test's thread

struct object {
	char log[1024];
	int init; // -1: none yet
	atomic_int freed;
};

static pthread_t main_thread;
static int off_main, dead_events;

static struct object *new_object(void)
{
	struct object *object = calloc(1, sizeof(*object));
	object->init = -1;
	return object;
}

void speech_object_free(void *object)
{
	((struct object *)object)->freed++;
}

void *speech_object_dup(void *object)
{
	dead_events += ((struct object *)object)->freed;
	return object;
}

void speech_object_init(void *data, bool ok)
{
	((struct object *)data)->init = ok;
	off_main += !pthread_equal(pthread_self(), main_thread);
}

void speech_object_event(void *data, enum speech_event event, const char *id, int arg)
{
	struct object *object = data;
	static const char *const NAMES[] = {"start", "done", "stop", "error"};
	size_t at = strlen(object->log);
	snprintf(object->log + at, sizeof(object->log) - at, "%s %s", NAMES[event], id);
	if (event == SPEECH_STOPPED || event == SPEECH_FAILED)
		snprintf(object->log + strlen(object->log), sizeof(object->log) - strlen(object->log), " %d", arg);
	strncat(object->log, "\n", sizeof(object->log) - strlen(object->log) - 1);
	off_main += !pthread_equal(pthread_self(), main_thread);
}

// the backend; under fake_lock, but for the calls' count

struct media_speech {
	void *owner;
	bool closed;
};

static pthread_mutex_t fake_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t fake_wake = PTHREAD_COND_INITIALIZER;
static struct media_speech *live;
static uint64_t saying;
static char said[1024];
static int opens, closes, stops;
static bool refuse_open, refuse_say, dead, hold_open, hold_say, in_open, in_say;
static atomic_int calls, overlaps, after_close;

static void enter(struct media_speech *speech)
{
	overlaps += atomic_fetch_add(&calls, 1) != 0;
	if (speech) {
		after_close += speech->closed;
		atl_upcall_media_speech(speech->owner, UINT64_MAX, MEDIA_SPEECH_DONE);
	}
}

static void leave(void)
{
	atomic_fetch_sub(&calls, 1);
}

struct media_speech *media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices)
{
	enter(NULL);
	pthread_mutex_lock(&fake_lock);
	in_open = true;
	while (hold_open)
		pthread_cond_wait(&fake_wake, &fake_lock);
	in_open = false;
	struct media_speech *speech = NULL;
	opens++;
	if (!refuse_open) {
		speech = live = calloc(1, sizeof(*speech)); // never freed: a call after its close stays safe to count
		speech->owner = owner;
		*voices = calloc(1, sizeof(**voices));
		**voices = (struct media_speech_voice){strdup("a voice"), strdup("en-US"), 300, true};
		*n_voices = 1;
		dead = false;
	}
	pthread_mutex_unlock(&fake_lock);
	leave();
	return speech;
}

bool media_speech_say(struct media_speech *speech, uint64_t utterance, const char *text, const struct media_speech_params *params)
{
	enter(speech);
	pthread_mutex_lock(&fake_lock);
	size_t at = strlen(said);
	snprintf(said + at, sizeof(said) - at, "%s|", text);
	in_say = true;
	while (hold_say)
		pthread_cond_wait(&fake_wake, &fake_lock);
	in_say = false;
	bool ok = !refuse_say && !dead;
	saying = ok ? utterance : 0;
	pthread_mutex_unlock(&fake_lock);
	if (ok)
		atl_upcall_media_speech(speech->owner, utterance, MEDIA_SPEECH_STARTED);
	leave();
	return ok;
}

void media_speech_stop(struct media_speech *speech)
{
	enter(speech);
	pthread_mutex_lock(&fake_lock);
	uint64_t stopped = saying;
	saying = 0;
	stops++;
	pthread_mutex_unlock(&fake_lock);
	if (stopped)
		atl_upcall_media_speech(speech->owner, stopped, MEDIA_SPEECH_FAILED);
	leave();
}

bool media_speech_alive(struct media_speech *speech)
{
	enter(speech);
	pthread_mutex_lock(&fake_lock);
	bool alive = !dead;
	pthread_mutex_unlock(&fake_lock);
	leave();
	return alive;
}

void media_speech_close(struct media_speech *speech)
{
	enter(speech);
	pthread_mutex_lock(&fake_lock);
	speech->closed = true;
	saying = 0;
	live = NULL;
	closes++;
	pthread_mutex_unlock(&fake_lock);
	leave();
}

static bool end_speech(enum media_speech_event event)
{
	pthread_mutex_lock(&fake_lock);
	uint64_t utterance = saying;
	struct media_speech *speech = live;
	saying = 0;
	pthread_mutex_unlock(&fake_lock);
	if (utterance)
		atl_upcall_media_speech(speech->owner, utterance, event);
	return utterance != 0;
}

static void set(bool *flag, bool value)
{
	pthread_mutex_lock(&fake_lock);
	*flag = value;
	pthread_cond_broadcast(&fake_wake);
	pthread_mutex_unlock(&fake_lock);
}

static int get(int *value)
{
	pthread_mutex_lock(&fake_lock);
	int now = *value;
	pthread_mutex_unlock(&fake_lock);
	return now;
}

static bool get_flag(bool *value)
{
	pthread_mutex_lock(&fake_lock);
	bool now = *value;
	pthread_mutex_unlock(&fake_lock);
	return now;
}

static bool said_is(const char *want)
{
	pthread_mutex_lock(&fake_lock);
	bool is = !strcmp(said, want);
	pthread_mutex_unlock(&fake_lock);
	return is;
}

static void reset_said(void)
{
	pthread_mutex_lock(&fake_lock);
	said[0] = '\0';
	pthread_mutex_unlock(&fake_lock);
}

#define UNTIL(app, condition, what) \
	do { \
		int64_t until_ = now_ms() + 10000; \
		bool ok_; \
		while (run_loop(app), !(ok_ = (condition)) && now_ms() < until_) \
			sleep_ms(1); \
		check(ok_, what); \
	} while (0)

#define LOG_IS(app, object, text, what) \
	do { \
		UNTIL(app, !strcmp((object)->log, text), what); \
		if (strcmp((object)->log, text)) \
			printf("  got:\n%s", (object)->log); \
		(object)->log[0] = '\0'; \
	} while (0)

static const struct media_speech_params PARAMS = {"a voice", 100, 100, 1};

static bool speak(struct speech_client *client, const char *text, enum speech_queue_mode mode, const char *id)
{
	return speech_service_speak(client, text, mode, id, &PARAMS);
}

static struct speech_client *open_client(struct atl_app *app, struct object **object)
{
	*object = new_object();
	struct speech_client *client = speech_service_open(app, *object);
	check(client != NULL, "a client opens");
	return client;
}

static void queue(void)
{
	struct atl_app *app = new_app();
	struct object *a, *b;
	struct speech_client *one = open_client(app, &a);
	UNTIL(app, a->init == 1, "the init's answer comes on the loop");
	struct speech_client *two = open_client(app, &b);
	UNTIL(app, b->init == 1, "a second client's too");
	check(get(&opens) == 1, "on the app's one speech");
	struct media_speech_voice *voices;
	int n = speech_service_voices(one, &voices);
	check(n == 1 && !strcmp(voices[0].id, "a voice") && !strcmp(voices[0].language, "en-US"), "the backend's voices");
	speech_service_free_voices(voices, n);

	check(speak(one, "first", SPEECH_QUEUE_ADD, "1") && speak(one, "second", SPEECH_QUEUE_ADD, "2"), "utterances queue");
	speak(two, "third", SPEECH_QUEUE_ADD, "3");
	LOG_IS(app, a, "start 1\n", "the first starts");
	check(said_is("first|"), "one at a time");
	check(speech_service_speaking(one) && speech_service_speaking(two), "the app speaks");
	end_speech(MEDIA_SPEECH_DONE);
	LOG_IS(app, a, "done 1\nstart 2\n", "its end starts the next");
	end_speech(MEDIA_SPEECH_FAILED);
	LOG_IS(app, a, "error 2 -3\n", "a synthesis failure");
	LOG_IS(app, b, "start 3\n", "then the other client's");
	end_speech(MEDIA_SPEECH_DONE);
	LOG_IS(app, b, "done 3\n", "in the order they came");
	check(said_is("first|second|third|"), "all said once, in order");
	check(!speech_service_speaking(one), "nothing left");
	reset_said();

	speak(one, "a1", SPEECH_QUEUE_ADD, "a1");
	speak(two, "b1", SPEECH_QUEUE_ADD, "b1");
	speak(one, "a2", SPEECH_QUEUE_ADD, "a2");
	LOG_IS(app, a, "start a1\n", "a1 starts");
	speak(one, "a3", SPEECH_QUEUE_FLUSH, "a3");
	LOG_IS(app, a, "stop a1 1\nstop a2 0\n", "a flush drops the client's own, started and not");
	LOG_IS(app, b, "start b1\n", "another client's stays");
	end_speech(MEDIA_SPEECH_DONE);
	LOG_IS(app, a, "start a3\n", "the flushing one comes after it");
	check(said_is("a1|b1|a3|"), "the dropped one was never said");
	b->log[0] = '\0';

	int64_t asked = now_ms();
	struct object *c;
	struct speech_client *three = open_client(app, &c);
	UNTIL(app, c->init == 1, "one that opens meanwhile");
	check(now_ms() - asked < 700, "waits for no alive check");
	speech_service_close(three);
	speak(two, "b2", SPEECH_QUEUE_ADD, "b2");
	speak(two, "b2+", 3, "b2+");
	run_loop(app);
	check(!b->log[0] && !a->log[0], "an unknown mode adds");
	check(speech_service_stop(two), "a stop");
	LOG_IS(app, b, "stop b2 0\nstop b2+ 0\n", "a stop drops the client's queue");
	check(!a->log[0] && speech_service_speaking(one), "and leaves another's utterance on");
	speak(two, "b3", SPEECH_QUEUE_ADD, NULL);
	speak(two, "b4", SPEECH_QUEUE_DESTROY, "b4");
	LOG_IS(app, a, "stop a3 1\n", "QUEUE_DESTROY drops the app's");
	LOG_IS(app, b, "start b4\n", "one without an id tells nothing");
	speech_service_stop(two);
	LOG_IS(app, b, "stop b4 1\n", "the current one stopped");
	reset_said();

	set(&hold_say, true);
	speak(one, "held", SPEECH_QUEUE_ADD, "held");
	UNTIL(app, get_flag(&in_say), "the backend takes a text");
	int stopped = get(&stops);
	speak(one, "after", SPEECH_QUEUE_FLUSH, "after");
	LOG_IS(app, a, "stop held 0\n", "a flush meanwhile doesn't wait for it");
	set(&hold_say, false);
	LOG_IS(app, a, "start after\n", "the dropped one's start isn't told");
	check(get(&stops) == stopped + 1, "it was stopped");
	end_speech(MEDIA_SPEECH_DONE);
	LOG_IS(app, a, "done after\n", "the next one goes on");

	speech_service_close(one);
	check(a->freed == 1 && get(&closes) == 0, "a closed client's object is freed, the speech stays for the other");
	speak(two, "last", SPEECH_QUEUE_ADD, "last");
	LOG_IS(app, b, "start last\n", "the other goes on");
	speech_service_close(two);
	UNTIL(app, get(&closes) == 1, "the last client closes the speech");
	run_loop(app);
	check(!b->log[0] && b->freed == 1, "a closed client gets no event");
}

static void silences(void)
{
	struct atl_app *app = new_app();
	struct object *a;
	struct speech_client *client = open_client(app, &a);
	UNTIL(app, a->init == 1, "init");
	reset_said();
	speak(client, "", SPEECH_QUEUE_ADD, "empty");
	speak(client, " \n", SPEECH_QUEUE_ADD, "blank");
	LOG_IS(app, a, "start empty\ndone empty\nstart blank\ndone blank\n", "blank texts end");
	check(said_is(""), "the backend never gets one");
	int64_t before = now_ms();
	speech_service_silence(client, 80, SPEECH_QUEUE_ADD, "s");
	speak(client, "then", SPEECH_QUEUE_ADD, "then");
	LOG_IS(app, a, "start s\ndone s\nstart then\n", "a silence, then the next");
	check(now_ms() - before >= 80, "it lasts");
	speech_service_silence(client, INT64_MAX, SPEECH_QUEUE_FLUSH, "long");
	LOG_IS(app, a, "stop then 1\nstart long\n", "a long one");
	speech_service_stop(client);
	LOG_IS(app, a, "stop long 1\n", "a stop cuts a silence");
	int closed = get(&closes);
	speech_service_close(client);
	UNTIL(app, get(&closes) == closed + 1, "closed");
}

static void broken(void)
{
	struct atl_app *app = new_app();
	struct object *a, *b;
	set(&refuse_open, true);
	struct speech_client *client = open_client(app, &a);
	UNTIL(app, a->init == 0, "a failed open answers false");
	speech_service_close(client);
	set(&refuse_open, false);
	client = open_client(app, &b);
	UNTIL(app, b->init == 1, "a later client opens anew");
	set(&refuse_say, true);
	speak(client, "no", SPEECH_QUEUE_ADD, "no");
	LOG_IS(app, b, "error no -3\n", "a refused text fails");
	set(&refuse_say, false);

	speak(client, "one", SPEECH_QUEUE_ADD, "1");
	speak(client, "two", SPEECH_QUEUE_ADD, "2");
	LOG_IS(app, b, "start 1\n", "speaks");
	int opened = get(&opens), closed = get(&closes);
	set(&dead, true);
	LOG_IS(app, b, "error 1 -4\nerror 2 -4\n", "a backend that died fails what is queued");
	UNTIL(app, get(&closes) == closed + 1, "it is closed");
	set(&dead, false);
	speak(client, "three", SPEECH_QUEUE_ADD, "3");
	LOG_IS(app, b, "start 3\n", "the next utterance opens anew");
	check(get(&opens) == opened + 1, "one more open");
	end_speech(MEDIA_SPEECH_DONE);
	LOG_IS(app, b, "done 3\n", "it ends");
	set(&dead, true);
	speak(client, "four", SPEECH_QUEUE_ADD, "4");
	LOG_IS(app, b, "start 4\n", "a backend that died while idle opens anew for the next");
	check(get(&opens) == opened + 2, "once");
	end_speech(MEDIA_SPEECH_DONE);
	set(&hold_say, true);
	speak(client, "five", SPEECH_QUEUE_ADD, "5");
	LOG_IS(app, b, "done 4\n", "the next is on its way");
	UNTIL(app, get_flag(&in_say), "the backend takes it");
	set(&dead, true);
	set(&hold_say, false);
	LOG_IS(app, b, "error 5 -4\n", "a text refused by one that died meanwhile");
	UNTIL(app, get(&closes) == closed + 3, "it is closed");
	speech_service_close(client);
}

static void ends(void)
{
	struct atl_app *app = new_app(), *other = new_app();
	struct object *a, *b, *c;
	struct speech_client *one = open_client(app, &a), *two = open_client(app, &b);
	struct speech_client *far = open_client(other, &c);
	UNTIL(app, a->init == 1 && b->init == 1, "init");
	UNTIL(other, c->init == 1, "another app's");
	speak(one, "x", SPEECH_QUEUE_ADD, "x");
	UNTIL(app, !strcmp(a->log, "start x\n"), "speaks");
	speak(one, "y", SPEECH_QUEUE_FLUSH, "y");
	speak(two, "z", SPEECH_QUEUE_ADD, "z"); // the events of these stay undelivered
	int closed = get(&closes);
	end_app(app, speech_service_app_end);
	check(get(&closes) == closed + 1, "an app's end closes its speech before it returns");
	check(a->freed == 1 && b->freed == 1, "every object is freed, with events on their way");
	a->log[0] = '\0';
	run_loop(app);
	check(!a->log[0] && !b->log[0], "none reaches an ended app");
	check(!speech_service_speaking(one) && !speak(one, "late", SPEECH_QUEUE_ADD, "late") && !speech_service_stop(two), "its queue is empty and takes nothing");
	check(!speech_service_open(app, a), "no client opens after it");
	speech_service_close(one);
	speech_service_close(two);
	check(a->freed == 1 && b->freed == 1, "a shutdown after the end frees nothing twice");
	speak(far, "far", SPEECH_QUEUE_ADD, "far");
	LOG_IS(other, c, "start far\n", "another app speaks on");
	end_app(other, speech_service_app_end);

	struct atl_app *stuck = new_app(), *silent = new_app();
	struct object *d;
	set(&hold_open, true);
	struct speech_client *waiting = open_client(stuck, &d);
	UNTIL(stuck, get_flag(&in_open), "a backend that doesn't answer");
	int64_t before = now_ms();
	end_app(stuck, speech_service_app_end);
	int64_t took = now_ms() - before;
	check(took >= SPEECH_END_MS && took < SPEECH_END_MS + 2000, "holds an end no longer than its bound");
	check(d->freed == 1, "the object is freed even so");
	closed = get(&closes);
	set(&hold_open, false);
	UNTIL(stuck, get(&closes) == closed + 1, "a late open is closed");
	check(d->init == -1, "and answers nobody");
	speech_service_close(waiting);
	end_app(silent, speech_service_app_end);
	check(!speech_service_open(silent, d), "an app that ended before it spoke opens none");
}

int main(void)
{
	alarm(60);
	main_thread = pthread_self();
	queue();
	silences();
	broken();
	ends();
	check(!off_main, "every event on the app's thread");
	check(!dead_events, "no event for a freed object");
	check(!overlaps, "the backend's calls never overlap");
	check(!after_close, "no call on a closed speech");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
