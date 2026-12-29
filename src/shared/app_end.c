/* SPDX-License-Identifier: MIT */
#define _GNU_SOURCE // asprintf
#include <limits.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include <art_embedder.h>

#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/host.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "app.h"
#include "app_end.h"
#include "device_delivery.h"
#include "failure_exception.h"
#include "input.h"
#include "media_focus.h"
#include "test_ends.h"
#include "test_fail.h"
#include "timed_wait.h"
#include "watchdog.h"

#define END_STACK          (2 * 1024 * 1024) // a Java thread's 1 MiB and what ART adds to it
#define START_FAILED_STATUS 1
#ifndef TEXTS_MS // else a test's
#define TEXTS_MS           2000          // for a failure's texts, which the app's own code makes
#endif
#define FIRST_FAILURE_MS   5000
#ifndef GONE_MS
#define GONE_MS            7000          // for the app's threads, the deadline of ART's own line about them
#endif
#ifndef HOOKS_MS
#define HOOKS_MS           5000
#endif
#ifndef CLEAN_UP_MS
#define CLEAN_UP_MS        3000
#endif
#ifndef OVER_SPARE_MS
#define OVER_SPARE_MS      3000          // for the ends before it and a slow device
#endif
#define OVER_MS            (TEXTS_MS + HOOKS_MS + GONE_MS + CLEAN_UP_MS + OVER_SPARE_MS) // all that an end waits for
#ifndef LOOK_MS
#define LOOK_MS            1000          // at threads left over: the first look, each next one after twice the time
#endif
#define LOOK_MAX_MS        30000
#define THREADS_SLICE_MS   10
#define WAIT_SLICE_MS      100
#define SUSPENDED_MS       1000          // a slice that comes back this late: the process slept
#define OUTSIDE_KINDS      16
#define RECORDED           16   // of ART's failures of no app, until "atl-ends" takes them
#define ATTACH_MS          1000 // for the next "atl-end" thread
#define OUTSIDE_FORGOTTEN_MS 60000

jobject atl_no_app_group;

static void start_failed(JNIEnv *env, struct atl_app *app, enum atl_failure_code code, const char *summary);

bool atl_app_has_ended(struct atl_app *app)
{
	return app->outcome != 0;
}

static bool win(struct atl_app *app, enum atl_end_reason reason, int status)
{
	pthread_mutex_lock(&app->end_lock);
	bool first = !app->outcome;
	if (first) {
		app->end_status = status; // before the outcome, which is read without the lock
		app->outcome = reason + 1;
	}
	pthread_mutex_unlock(&app->end_lock);
	if (first)
		atl_watch_over(app);
	return first;
}

// under end_lock, for at most ms; the time that counts as waited, little of what the process was suspended
static int wait_slice(struct atl_app *app, int ms)
{
	int64_t before = atl_uptime_ms();
	atl_cond_wait_ms(&app->end_changed, &app->end_lock, ms);
	int64_t waited = atl_uptime_ms() - before;
	return waited > ms + SUSPENDED_MS ? ms : waited;
}

bool atl_app_end_wait(struct atl_app *app, bool (*done)(const struct atl_app *app), int ms)
{
	int64_t waited = 0;
	pthread_mutex_lock(&app->end_lock);
	bool is_done;
	while (!(is_done = done(app)) && (ms < 0 || waited < ms))
		waited += wait_slice(app, WAIT_SLICE_MS);
	pthread_mutex_unlock(&app->end_lock);
	return is_done;
}

static void set_flag(struct atl_app *app, bool *flag)
{
	pthread_mutex_lock(&app->end_lock);
	*flag = true;
	pthread_cond_broadcast(&app->end_changed);
	pthread_mutex_unlock(&app->end_lock);
}

void atl_app_set_preparing(struct atl_app *app, bool preparing)
{
	pthread_mutex_lock(&app->end_lock);
	app->preparing = preparing;
	pthread_cond_broadcast(&app->end_changed);
	pthread_mutex_unlock(&app->end_lock);
}

static bool is_over(const struct atl_app *app)
{
	return app->over && !app->preparing;
}

bool atl_app_is_over(struct atl_app *last)
{
	pthread_mutex_lock(&last->end_lock);
	bool over = is_over(last);
	pthread_mutex_unlock(&last->end_lock);
	return over;
}

bool atl_app_await_over(JNIEnv *env, struct atl_app *last, struct atl_app *next)
{
	int64_t waited = 0;
	bool over;
	atl_watch_person(next, true); // not a start that hangs
	pthread_mutex_lock(&last->end_lock);
	while (!(over = is_over(last)) && !next->outcome && waited < OVER_MS)
		waited += wait_slice(last, WAIT_SLICE_MS);
	pthread_mutex_unlock(&last->end_lock);
	atl_watch_person(next, false);
	if (!over && !next->outcome)
		start_failed(env, next, ATL_FAILURE_NOT_OVER, "its last run hasn't finished ending");
	return !next->outcome;
}

static bool failed(const struct atl_app *app)
{
	return app->outcome == ATL_END_FAILED + 1;
}

static void free_texts(const struct atl_failure *failure)
{
	free((char *)failure->thread);
	free((char *)failure->summary);
	free((char *)failure->details);
	free((char *)failure->threads);
}

// failure's texts become app's, or are freed when its report didn't wait for them
static void hand_over(struct atl_app *app, const struct atl_failure *failure)
{
	pthread_mutex_lock(&app->end_lock);
	bool late = app->texts_closed;
	if (!late) {
		free_texts(&app->failure);
		app->failure = *failure;
		app->texts_here = true;
		pthread_cond_broadcast(&app->end_changed);
	}
	pthread_mutex_unlock(&app->end_lock);
	if (late)
		free_texts(failure);
}

// with what hand_over brought so far; once per app
static void report(struct atl_app *app)
{
	pthread_mutex_lock(&app->end_lock);
	bool first = !app->texts_closed;
	app->texts_closed = true; // from here on failure is this thread's
	if (first) {
		app->failure.threads = app->threads;
		app->threads = NULL;
	}
	pthread_mutex_unlock(&app->end_lock);
	if (!first)
		return;
	pthread_mutex_lock(&app->insets_lock); // the bind may be publishing them
	app->failure.app = app->label ?: app->host_name ?: "";
	app->failure.package = app->package ?: app->host_name;
	app->failure.version = app->version;
	pthread_mutex_unlock(&app->insets_lock);
	char path[PATH_MAX];
	if (atl_failure_report(&app->failure, path, sizeof(path)))
		app->report = strdup(path);
	host_app_failed(app, &app->failure, app->report);
	set_flag(app, &app->report_written);
}

// what on_app_exit kept
static void describe_handled(JNIEnv *env, struct atl_app *app)
{
	struct atl_failed_exception described = atl_failure_describe(env, app->handled);
	hand_over(app, &(struct atl_failure){
		.code = ATL_FAILURE_OWN_HANDLER, .thread = app->handled_thread ? strdup(app->handled_thread) : NULL,
		.summary = described.summary, .details = described.details,
	});
	free(app->handled_thread);
	app->handled_thread = NULL;
	(*env)->DeleteGlobalRef(env, app->handled);
	app->handled = NULL;
}

static void send_ending(struct atl_app *app)
{
	app->ending_sent = true;
#if ATL_ONE_PROCESS
	ui_app_ending(app);
#endif
	host_app_ending(app);
}

static void send_ended(struct atl_app *app)
{
	if (atomic_exchange(&app->ended_sent, true))
		return;
	host_app_ended(app, failed(app) ? &app->failure : NULL, app->report, app->end_status);
	if (failed(app)) {
		free_texts(&app->failure);
		app->failure = (struct atl_failure){.code = app->failure.code};
	}
	free(app->report);
	app->report = NULL;
}

static void quit_loop(struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	bool quit = !app->loop_over && app->loop;
	app->loop_over = true; // atl_app_create runs no loop that comes later
	app->running = false;
	pthread_mutex_unlock(&app->insets_lock);
	if (quit)
		host_app_end(app);
}

void atl_end_at(struct atl_app *app, enum atl_end_part_id part, const char *what)
{
	app->end_parts[part].at = what;
}

static void clean_up_java(JNIEnv *env, struct atl_app *app)
{
	atl_test_clean_up(app);
	media_java_app_end(app);
	if (!app->record)
		return;
	atl_end_at(app, ATL_END_CLEANUP, "ATLShell");
	jc_ATLShell_appEnded(env, app->record);
#if ATL_ONE_PROCESS
	clear_app_exception(env);
	atl_end_at(app, ATL_END_CLEANUP, "ATLClipboard");
	jc_ATLClipboard_appEnded(env, app->record);
	clear_app_exception(env);
	atl_end_at(app, ATL_END_CLEANUP, "ATLInstallSession");
	jc_ATLInstallSession_appEnded(env, app->record);
	clear_app_exception(env);
#ifdef ATL_TEST_HOOKS
	atl_end_at(app, ATL_END_CLEANUP, "ATLTestHooks");
	jc_ATLTestHooks_appEnded(env, app->record);
	clear_app_exception(env);
#endif
	atl_end_at(app, ATL_END_CLEANUP, "the main looper");
	jc_ATLLoadedApp_atlQuitMainQueue(env, app->record);
	clear_app_exception(env);
#else
	exit_on_exception(env);
#endif
}

/* Failures of no app. */

enum outside_kind { OUTSIDE_UNCAUGHT, OUTSIDE_TIMED_OUT, OUTSIDE_JNI };

static struct outside {
	char *key;
	int times;
	int64_t last_ms;
} outsides[OUTSIDE_KINDS];
static pthread_mutex_t outsides_lock = PTHREAD_MUTEX_INITIALIZER;

// of a stack trace, Java's or ART's; "" without one
static const char *first_frame(const char *details, int *length)
{
	for (const char *line = details; line; line = strchr(line, '\n')) {
		line += strspn(line, "\n\t ");
		if (!strncmp(line, "at ", 3)) {
			*length = strcspn(line, "\n");
			return line;
		}
	}
	*length = 0;
	return "";
}

// how often the like came, this one included; 1 again after a minute without
static int count_outside(enum outside_kind kind, const struct atl_failure *failure)
{
	const char *thread = failure->thread ?: "", *summary = failure->summary ?: "";
	int frame_length, class_length = kind == OUTSIDE_JNI ? strlen(summary) : strcspn(summary, ":");
	const char *frame = first_frame(failure->details, &frame_length);
	char *key;
	if (asprintf(&key, "%d\n%s\n%.*s\n%.*s", kind, thread, class_length, summary, frame_length, frame) < 0)
		return 1;
	int64_t now = atl_uptime_ms();
	pthread_mutex_lock(&outsides_lock);
	struct outside *found = &outsides[0]; // the like, else the one unseen for longest
	for (struct outside *o = outsides; o < outsides + OUTSIDE_KINDS; o++) {
		if (o->key && !strcmp(o->key, key)) {
			found = o;
			break;
		}
		if (o->last_ms < found->last_ms)
			found = o;
	}
	bool again = found->key && !strcmp(found->key, key) && now - found->last_ms < OUTSIDE_FORGOTTEN_MS;
	int times = found->times = again ? found->times + 1 : 1;
	found->last_ms = now;
	char *old = found->key;
	found->key = key;
	pthread_mutex_unlock(&outsides_lock);
	free(old);
	return times;
}

static void report_outside(const struct atl_failure *failure)
{
	struct atl_failure outside = *failure;
	outside.code = ATL_FAILURE_OUTSIDE_APPS;
	char path[PATH_MAX];
	host_failed_outside(atl_failure_report(&outside, path, sizeof(path)) ? path : NULL);
}

static void fail_outside(enum outside_kind kind, const struct atl_failure *failure)
{
	int times = count_outside(kind, failure);
	if (times == 1)
		report_outside(failure);
	else if (!(times & (times - 1)))
		fprintf(stderr, "atl: D02 again, %d times: %s\n", times, failure->summary ?: "");
}

#if ATL_ONE_PROCESS
/* The queue of ends. Its lock is taken last of all, also under ART's locks. */
static pthread_mutex_t queue_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t queue_changed;
static struct atl_app *queue_head, **queue_tail = &queue_head;
static struct atl_failure recorded[RECORDED]; // ART's of no app, texts copied
static int n_recorded;

static struct atl_app *begun; // the ends that go on later: those without a thread, and with threads left over
static bool no_vm;            // for good

/* An "atl-end" thread, on its stack. One waits attached, since a full heap lets no thread attach. */
struct ender {
	struct atl_app *app; // to end
};
static struct ender *spare; // the waiting one
static bool spare_starts;

static const char *name_of(struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	const char *name = app->package ?: app->host_name ?: "an app";
	pthread_mutex_unlock(&app->insets_lock);
	return name;
}

static void end_without_vm(struct atl_app *app)
{
	if (!app->ending_sent)
		send_ending(app);
	if (failed(app))
		report(app);
	send_ended(app);
}

static void enqueue(struct atl_app *app)
{
	pthread_mutex_lock(&queue_lock);
	bool queued = !no_vm;
	if (queued) {
		*queue_tail = app;
		queue_tail = &app->next_end;
		pthread_cond_broadcast(&queue_changed);
	}
	pthread_mutex_unlock(&queue_lock);
	if (!queued)
		end_without_vm(app);
}

void atl_ends_no_vm(void)
{
	pthread_mutex_lock(&queue_lock);
	no_vm = true;
	struct atl_app *app = queue_head;
	queue_head = NULL;
	queue_tail = &queue_head;
	pthread_mutex_unlock(&queue_lock);
	for (struct atl_app *next; app; app = next) {
		next = app->next_end;
		end_without_vm(app);
	}
}

// under queue_lock; app goes on after ms
static void go_on_later(struct atl_app *app, int ms)
{
	app->look_ms = atl_uptime_ms() + ms;
	app->next_end = begun;
	begun = app;
	pthread_cond_broadcast(&queue_changed);
}

static bool has_texts(const struct atl_app *app)
{
	return app->texts_here;
}

static bool has_texts_or_none(const struct atl_app *app)
{
	return app->texts_here || app->exit_thread_done;
}

static bool hooks_are_over(const struct atl_app *app)
{
	return app->hooks_over;
}

static bool start_thread(void *(*run)(void *data), void *data)
{
	pthread_attr_t attr;
	pthread_attr_init(&attr);
	pthread_attr_setstacksize(&attr, END_STACK);
	pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
	pthread_t thread;
	int error = pthread_create(&thread, &attr, run, data);
	pthread_attr_destroy(&attr);
	return !error;
}

static JNIEnv *attach(const char *name, jobject group)
{
	JavaVMAttachArgs args = {.version = JNI_VERSION_1_6, .name = (char *)name, .group = group};
	JNIEnv *env;
	return (*jvm)->AttachCurrentThreadAsDaemon(jvm, (void *)&env, &args) == JNI_OK ? env : NULL;
}

/* The parts of an end that can hang. */

static void end_services(JNIEnv *env, struct atl_app *app)
{
	atl_app_services_end(app);
	atl_end_at(app, ATL_END_SERVICES, "device delivery");
	atl_device_delivery_end(app);
}

static void end_pools(JNIEnv *env, struct atl_app *app)
{
	atl_end_at(app, ATL_END_POOLS, "pools");
	jc_ATLLoadedApp_atlCloseServices(env, app->record);
	clear_app_exception(env);
}

static const struct {
	const char *thread;
	void (*run)(JNIEnv *env, struct atl_app *app);
} parts[ATL_END_PARTS] = {
	[ATL_END_SERVICES] = {"atl-services", end_services},
	[ATL_END_POOLS] = {"atl-pools", end_pools},
	[ATL_END_CLEANUP] = {"atl-cleanup", clean_up_java},
};

static void set_part(struct atl_end_part *part, int state)
{
	pthread_mutex_lock(&part->app->end_lock);
	part->state = state;
	pthread_cond_broadcast(&part->app->end_changed);
	pthread_mutex_unlock(&part->app->end_lock);
}

static void *run_part(void *data)
{
	struct atl_end_part *part = data;
	int id = part - part->app->end_parts;
	JNIEnv *env = attach(parts[id].thread, atl_no_app_group);
	if (env) {
		parts[id].run(env, part->app);
		(*jvm)->DetachCurrentThread(jvm);
	}
	set_part(part, env ? ATL_END_PART_DONE : ATL_END_PART_REFUSED);
	return NULL;
}

// only "atl-end" starts one
static void start_part(struct atl_app *app, enum atl_end_part_id id)
{
	struct atl_end_part *part = &app->end_parts[id];
	if (part->state != ATL_END_PART_WAITS)
		return;
	part->app = app;
	part->at = parts[id].thread;
	set_part(part, ATL_END_PART_RUNS);
	if (!start_thread(run_part, part))
		set_part(part, ATL_END_PART_REFUSED);
}

static int part_state(struct atl_app *app, enum atl_end_part_id id)
{
	pthread_mutex_lock(&app->end_lock);
	int state = app->end_parts[id].state;
	pthread_mutex_unlock(&app->end_lock);
	return state;
}

/* "atl-end" */

static jobject group_of(struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	jobject group = app->group;
	pthread_mutex_unlock(&app->insets_lock);
	return group;
}

// also when the bind comes after the end has begun: whoever sees the group first
static void stop(JNIEnv *env, struct atl_app *app)
{
	jobject group = app->group_stopped ? NULL : group_of(app);
	if (!group)
		return;
	app->group_stopped = true;
	atl_test_before_stop(app);
	if (!art_stop_app(env, group))
		fprintf(stderr, "error: the threads of %s go on after its end\n", name_of(app));
}

static bool is_gone(JNIEnv *env, struct atl_app *app)
{
	pthread_mutex_lock(&app->end_lock);
	bool main_over = app->main_over, exit_over = !app->exit_thread_started || app->exit_thread_done;
	pthread_mutex_unlock(&app->end_lock);
	if (!main_over || !app->group_stopped)
		return main_over && !group_of(app); // its main thread binds it
	// ART doesn't count a native thread before it attaches
	return exit_over && atl_device_delivery_over(app) && !art_app_threads(env, app, NULL, NULL);
}

static bool cleaned_up(const struct atl_app *app)
{
	return app->end_parts[ATL_END_CLEANUP].state != ATL_END_PART_RUNS;
}

static bool stacks_run(struct atl_app *app)
{
	pthread_mutex_lock(&app->end_lock);
	bool runs = app->threads_record && !app->threads_over;
	pthread_mutex_unlock(&app->end_lock);
	return runs;
}

static bool can_go_on(JNIEnv *env, struct atl_app *app)
{
	if (app->wants_ender || (!app->group_stopped && group_of(app)))
		return true;
	for (int id = 0; id < ATL_END_PARTS; id++) {
		if (part_state(app, id) == ATL_END_PART_RUNS)
			return false;
	}
	return !stacks_run(app) && is_gone(env, app);
}

static bool exit_thread_is_done(const struct atl_app *app)
{
	return app->exit_thread_done;
}

/* On a thread of the run: the texts of what its handler dealt with, then its exit hooks. Both are the
 * app's code. */
static void *run_exit(void *data)
{
	struct atl_app *app = data;
	JNIEnv *env = attach("atl-exit-hooks", app->group);
	if (env) {
		if (app->handled)
			describe_handled(env, app);
		if (app->run_hooks && !art_thread_is_stopping()) {
			jobject runtime = jc_Runtime_getRuntime(env);
			if (runtime)
				jc_Runtime_runShutdownHooks(env, runtime);
			clear_app_exception(env);
		}
		(*jvm)->DetachCurrentThread(jvm);
	} else {
		fprintf(stderr, "atl: no thread for the exit hooks of %s\n", name_of(app));
	}
	set_flag(app, &app->exit_thread_done);
	return NULL;
}

/* The threads of a hang */

// text becomes app's in place of an earlier one, or is freed when the report didn't wait for it
static void take_threads(struct atl_app *app, char *text)
{
	pthread_mutex_lock(&app->end_lock);
	char *unused = text;
	if (text && !app->texts_closed) {
		unused = app->threads;
		app->threads = text;
	}
	pthread_mutex_unlock(&app->end_lock);
	free(unused);
}

static void add_name(const char *name, void *data)
{
	char **text = data, *longer;
	if (asprintf(&longer, "%s%s\n", *text, name) < 0)
		abort();
	free(*text);
	*text = longer;
}

/* On a thread of no app that nothing waits for without a limit: a thread that can't be paused holds up
 * its stack for 10 s. The names come first, for a report without the stacks. */
static void *run_stacks(void *data)
{
	struct atl_app *app = data;
	JNIEnv *env = attach("atl-stacks", atl_no_app_group);
	if (env) {
		char *names = strdup("(no stacks: they didn't come in time)\n");
		art_app_threads(env, app, add_name, &names);
		take_threads(app, names);
		take_threads(app, jstring_to_utf8(env, jc_ATLFailures_threads(env, app->threads_record)));
		clear_app_exception(env);
		(*jvm)->DetachCurrentThread(jvm);
	}
	set_flag(app, &app->threads_over);
	return NULL;
}

// false: none come
static bool start_stacks(JNIEnv *env, struct atl_app *app)
{
	pthread_mutex_lock(&app->end_lock);
	int code = app->failure.code;
	pthread_mutex_unlock(&app->end_lock);
	pthread_mutex_lock(&app->insets_lock); // the bind may be publishing it
	jobject record = app->record;
	pthread_mutex_unlock(&app->insets_lock);
	if (!failed(app) || !record || (code != ATL_FAILURE_FINALIZER && code != ATL_FAILURE_HUNG && code != ATL_FAILURE_START_HUNG))
		return false;
	app->threads_record = (*env)->NewGlobalRef(env, record);
	if (app->threads_record && start_thread(run_stacks, app))
		return true;
	set_flag(app, &app->threads_over);
	return false;
}

static bool threads_are_over(const struct atl_app *app)
{
	return app->threads_over;
}

// before the stop, which would take the hooks' threads
static void begin(JNIEnv *env, struct atl_app *app)
{
	app->end_began = true;
	bool exits = app->handled || app->run_hooks;
	app->exit_thread_started = exits;
	if (exits && !start_thread(run_exit, app)) {
		fprintf(stderr, "atl: no thread for the exit hooks of %s\n", name_of(app));
		set_flag(app, &app->exit_thread_done);
	}
	bool described = true;
	if (failed(app)) {
		int64_t until = atl_uptime_ms() + TEXTS_MS;
		bool stacks = start_stacks(env, app);
		described = atl_app_end_wait(app, exits ? has_texts_or_none : has_texts, TEXTS_MS);
		int left = until - atl_uptime_ms();
		if (stacks && left > 0)
			atl_app_end_wait(app, threads_are_over, left);
		report(app);
	}
	if (exits && !described)
		fprintf(stderr, "atl: the end of %s: the exception's texts hang, its exit hooks don't run\n", name_of(app));
	else if (exits && !atl_app_end_wait(app, exit_thread_is_done, HOOKS_MS))
		fprintf(stderr, "atl: the end of %s: an exit hook hangs\n", name_of(app));
	set_flag(app, &app->hooks_over);
	atl_fail_wait(app, false);
}

// the main thread is left over: nothing of the window may reach the host's view any more
static void detach_window(struct atl_app *app)
{
	pthread_mutex_lock(&app->end_lock);
	bool main_over = app->main_over;
	pthread_mutex_unlock(&app->end_lock);
	pthread_mutex_lock(&app->insets_lock);
	struct ui_window *window = app->window;
	pthread_mutex_unlock(&app->insets_lock);
	if (!main_over && window)
		ui_window_detach(window);
}

static void name_thread(const char *name, void *data)
{
	fprintf(stderr, "atl: the thread \"%s\" of %s is left over\n", name, (const char *)data);
}

static void say_what_stays(JNIEnv *env, struct atl_app *app)
{
	const char *name = name_of(app);
	for (int id = 0; id < ATL_END_PARTS; id++) {
		if (part_state(app, id) == ATL_END_PART_RUNS)
			fprintf(stderr, "atl: the end of %s: %s hangs\n", name, app->end_parts[id].at);
	}
	if (app->group_stopped)
		art_app_threads(env, app, name_thread, (void *)name);
	else if (!is_gone(env, app))
		fprintf(stderr, "atl: the start of %s goes on after its end\n", name);
}

static void let_go(JNIEnv *env, struct atl_app *app)
{
	(*env)->DeleteGlobalRef(env, app->threads_record);
	app->threads_record = NULL;
	if (app->group_stopped) {
#ifdef ATL_TEST_HOOKS
		jc_ATLTestHooks_letGo(env, app->record);
		clear_app_exception(env);
#endif
		jc_ATLLoadedApp_atlLetGo(env, app->record);
		clear_app_exception(env);
		atl_app_release(env, app);
	}
	jc_ATLFailures_takeReserve(env);
	clear_app_exception(env);
	app->end_done = true;
	atl_test_let_go(name_of(app));
}

static void start_first_parts(struct atl_app *app)
{
	if (app->group_stopped) {
		start_part(app, ATL_END_POOLS);
		start_part(app, ATL_END_SERVICES);
	}
}

static bool first_parts_run(struct atl_app *app)
{
	return part_state(app, ATL_END_SERVICES) == ATL_END_PART_RUNS || part_state(app, ATL_END_POOLS) == ATL_END_PART_RUNS;
}

static void wait_for_threads(JNIEnv *env, struct atl_app *app)
{
	for (int waited = 0; (first_parts_run(app) || !is_gone(env, app)) && waited < GONE_MS;) {
		pthread_mutex_lock(&app->end_lock);
		waited += wait_slice(app, THREADS_SLICE_MS);
		pthread_mutex_unlock(&app->end_lock);
		stop(env, app);
		start_first_parts(app);
	}
}

/* Goes on where an earlier call left off. Afterwards the host has heard that app is over; end_done is
 * unset while a thread or a part is left over. */
static void end_app(JNIEnv *env, struct atl_app *app)
{
	if (!app->end_began)
		begin(env, app);
	stop(env, app);
	if (!app->ended_sent)
		atl_fail_wait(app, true);
	quit_loop(app);
	start_first_parts(app);
	wait_for_threads(env, app);
	// after the threads: one that is left over may have the Java locks this takes
	if (app->group_stopped) {
		start_part(app, ATL_END_CLEANUP);
		atl_app_end_wait(app, cleaned_up, CLEAN_UP_MS);
	}
	if (!app->ended_sent) {
		detach_window(app);
		say_what_stays(env, app);
		atl_test_before_ended(app);
		send_ended(app);
	}
	bool runs = false;
	for (int id = 0; id < ATL_END_PARTS; id++) {
		if (part_state(app, id) == ATL_END_PART_REFUSED) {
			set_flag(app, &app->over); // nothing limits what follows
			fprintf(stderr, "atl: no thread for %s of %s\n", parts[id].thread, name_of(app));
			parts[id].run(env, app);
			set_part(&app->end_parts[id], ATL_END_PART_DONE);
		}
		runs |= part_state(app, id) == ATL_END_PART_RUNS;
	}
	if (!runs && !stacks_run(app) && is_gone(env, app))
		let_go(env, app);
	set_flag(app, &app->over);
}

/* No thread can be had: what the host waits for, on "atl-ends", which waits for no app. */
static void begin_unthreaded(JNIEnv *env, struct atl_app *app)
{
	app->end_began = true;
	app->unthreaded_ms = atl_uptime_ms();
	set_flag(app, &app->hooks_over);
	stop(env, app);
	if (failed(app))
		report(app);
	quit_loop(app);
}

static void go_on_unthreaded(JNIEnv *env, struct atl_app *app)
{
	stop(env, app); // of a start that went on
	if (app->ended_sent || atl_uptime_ms() - app->unthreaded_ms < GONE_MS)
		return;
	detach_window(app);
	fprintf(stderr, "atl: no thread to end %s: what it holds stays\n", name_of(app));
	send_ended(app);
	set_flag(app, &app->over);
	app->look_step_ms = LOOK_MS;
}

static void *run_ender(void *data)
{
	JNIEnv *env = attach("atl-end", atl_no_app_group);
	struct ender own = {0};
	pthread_mutex_lock(&queue_lock);
	spare_starts = false;
	while (env && !spare) {
		spare = &own;
		pthread_cond_broadcast(&queue_changed);
		while (!own.app)
			pthread_cond_wait(&queue_changed, &queue_lock);
		struct atl_app *app = own.app;
		own.app = NULL;
		pthread_mutex_unlock(&queue_lock);
		end_app(env, app);
		pthread_mutex_lock(&queue_lock);
		if (!app->end_done) {
			app->look_step_ms = LOOK_MS;
			go_on_later(app, LOOK_MS);
		}
		if (spare_starts)
			break;
	}
	pthread_cond_broadcast(&queue_changed);
	pthread_mutex_unlock(&queue_lock);
	if (env)
		(*jvm)->DetachCurrentThread(jvm);
	return NULL;
}

// under queue_lock
static void want_spare(void)
{
	if (!spare && !spare_starts)
		spare_starts = start_thread(run_ender, NULL);
}

// under queue_lock; false: no thread now
static bool give(struct atl_app *app)
{
	want_spare();
	app->wants_ender = true;
	int64_t end = atl_uptime_ms() + ATTACH_MS;
	while (!spare && spare_starts && atl_uptime_ms() < end)
		atl_cond_wait_ms(&queue_changed, &queue_lock, WAIT_SLICE_MS);
	if (!spare)
		return false;
	app->wants_ender = false;
	spare->app = app;
	spare = NULL;
	pthread_cond_broadcast(&queue_changed);
	want_spare();
	return true;
}

// what fail_outside needs, from the ring; false: none
static bool take_recorded(struct atl_failure *failure)
{
	if (!n_recorded)
		return false;
	*failure = recorded[0];
	memmove(recorded, recorded + 1, --n_recorded * sizeof(*recorded));
	return true;
}

struct ends_start {
	bool done, attached;
};

// under queue_lock; the one to look at now, taken out, else NULL with the time until the next in ms, -1: none
static struct atl_app *take_due(int *ms)
{
	int64_t now = atl_uptime_ms(), next = -1;
	for (struct atl_app **link = &begun, *app; (app = *link); link = &app->next_end) {
		if (app->look_ms <= now) {
			*link = app->next_end;
			app->next_end = NULL;
			return app;
		}
		if (next < 0 || app->look_ms < next)
			next = app->look_ms;
	}
	*ms = next < 0 ? -1 : next - now;
	return NULL;
}

// under queue_lock; app's end has begun
static void go_on(JNIEnv *env, struct atl_app *app)
{
	bool unthreaded = app->wants_ender;
	pthread_mutex_unlock(&queue_lock);
	bool ready = can_go_on(env, app);
	pthread_mutex_lock(&queue_lock);
	if (ready && give(app))
		return;
	if (unthreaded && !app->ended_sent) {
		pthread_mutex_unlock(&queue_lock);
		go_on_unthreaded(env, app);
		pthread_mutex_lock(&queue_lock);
		go_on_later(app, WAIT_SLICE_MS);
		return;
	}
	app->look_step_ms = ready && !unthreaded ? LOOK_MS : app->look_step_ms * 2 < LOOK_MAX_MS ? app->look_step_ms * 2 : LOOK_MAX_MS;
	go_on_later(app, app->look_step_ms);
}

static void *run_ends(void *data)
{
	JNIEnv *env = attach("atl-ends", atl_no_app_group);
	struct ends_start *start = data;
	pthread_mutex_lock(&queue_lock);
	start->attached = env;
	start->done = true;
	pthread_cond_broadcast(&queue_changed);
	while (env) {
		struct atl_failure failure;
		struct atl_app *app = queue_head;
		int ms;
		if (take_recorded(&failure)) {
			pthread_mutex_unlock(&queue_lock);
			fail_outside(OUTSIDE_JNI, &failure);
			free_texts(&failure);
			pthread_mutex_lock(&queue_lock);
		} else if (app) {
			queue_head = app->next_end;
			if (!queue_head)
				queue_tail = &queue_head;
			app->next_end = NULL;
			if (!app->ending_sent) {
				pthread_mutex_unlock(&queue_lock);
				send_ending(app);
				pthread_mutex_lock(&queue_lock);
			}
			if (!give(app)) {
				pthread_mutex_unlock(&queue_lock);
				begin_unthreaded(env, app);
				pthread_mutex_lock(&queue_lock);
				go_on_later(app, WAIT_SLICE_MS);
			}
		} else if ((app = take_due(&ms))) {
			go_on(env, app);
		} else if (ms >= 0) {
			atl_cond_wait_ms(&queue_changed, &queue_lock, ms);
		} else {
			pthread_cond_wait(&queue_changed, &queue_lock);
		}
	}
	pthread_mutex_unlock(&queue_lock);
	return NULL;
}

static int start_ends(void)
{
	atl_cond_init(&queue_changed);
	struct ends_start start = {0};
	bool started = start_thread(run_ends, &start);
	pthread_mutex_lock(&queue_lock);
	while (started && !start.done)
		pthread_cond_wait(&queue_changed, &queue_lock);
	want_spare();
	while (spare_starts)
		pthread_cond_wait(&queue_changed, &queue_lock);
	bool ready = start.attached && spare;
	pthread_mutex_unlock(&queue_lock);
	return ready ? 0 : -1;
}

static char *copy(const char *text)
{
	return text ? strdup(text) : NULL;
}

bool atl_app_end_recorded(struct atl_app *app, const struct atl_failure *failure)
{
	if (!win(app, ATL_END_FAILED, ATL_FAILED_STATUS))
		return false;
	hand_over(app, &(struct atl_failure){
		.code = failure->code, .thread = copy(failure->thread), .summary = copy(failure->summary),
		.details = copy(failure->details), .threads = copy(failure->threads),
	});
	enqueue(app); // "atl-ends" tells the host
	return true;
}

static void on_art_failure(enum art_failure kind, void *tag, const char *thread, const char *summary, const char *details)
{
	struct atl_failure failure = {
		.code = kind == ART_FAILURE_JNI ? ATL_FAILURE_JNI : ATL_FAILURE_REFERENCES,
		.thread = thread, .summary = summary, .details = details,
	};
	if (tag) {
		atl_app_end_recorded(tag, &failure);
		return;
	}
	struct atl_failure copied = {.thread = copy(thread), .summary = copy(summary), .details = copy(details)};
	pthread_mutex_lock(&queue_lock);
	bool full = n_recorded == RECORDED;
	if (!full)
		recorded[n_recorded++] = copied;
	pthread_cond_broadcast(&queue_changed);
	pthread_mutex_unlock(&queue_lock);
	if (full) {
		fprintf(stderr, "atl: D02, too many at once to report: %s\n", summary);
		free_texts(&copied);
	}
}
#endif

static char *thread_name(JNIEnv *env, jobject thread)
{
	jstring name = jc_Thread_getName(env, thread);
	char *utf8 = jstring_to_utf8(env, name);
	(*env)->ExceptionClear(env);
	(*env)->DeleteLocalRef(env, name);
	return utf8;
}

static jthrowable take_exception(JNIEnv *env)
{
	jthrowable exception = (*env)->ExceptionOccurred(env);
	if (exception)
		(*env)->ExceptionClear(env);
	return exception;
}

// the winner's: the host hears of it, and with several apps "atl-end" goes on
static void begin_end(struct atl_app *app)
{
	send_ending(app);
#if ATL_ONE_PROCESS
	enqueue(app);
#endif
}

#if !ATL_ONE_PROCESS
static bool is_reported(const struct atl_app *app)
{
	return app->report_written;
}
#endif

// app has ended by another's doing
static void fail_late(JNIEnv *env, struct atl_app *app, jthrowable exception)
{
#if ATL_ONE_PROCESS
	// a thread that is stopped later than others can get their ThreadDeath
	if (!art_thread_is_stopping() && !(*env)->IsInstanceOf(env, exception, jc_class(env, JC_CLASS_ThreadDeath)))
		fprintf(stderr, "atl: another failure of %s, after its end\n", app->package);
#else
	if (failed(app)) // the process ends with the first failure's report and window
		atl_app_end_wait(app, is_reported, FIRST_FAILURE_MS);
#endif
}

static void fail_app(JNIEnv *env, struct atl_app *app, jobject thread, jthrowable exception, bool timed_out)
{
	if (!win(app, ATL_END_FAILED, ATL_FAILED_STATUS)) {
		fail_late(env, app, exception);
		return;
	}
	if (timed_out)
		app->failure.code = ATL_FAILURE_FINALIZER; // should the texts not come
	begin_end(app);
	struct atl_failed_exception described = atl_failure_describe(env, exception);
	hand_over(app, &(struct atl_failure){
		.code = timed_out ? ATL_FAILURE_FINALIZER : described.code, .thread = thread_name(env, thread),
		.summary = described.summary, .details = described.details,
	});
#if !ATL_ONE_PROCESS
	report(app);
#endif
}

void atl_app_failed(JNIEnv *env, struct atl_app *app, jthrowable exception)
{
	jobject thread = jc_Thread_currentThread(env);
	fail_app(env, app, thread, exception, false);
	(*env)->DeleteLocalRef(env, thread);
#if ATL_ONE_PROCESS
	art_stop_current_thread();
#endif
}

#if !ATL_ONE_PROCESS
// on a thread of the VM
static void end_here(struct atl_app *app)
{
	atl_app_services_end(app);
	clean_up_java(get_jni_env(), app);
	atl_device_delivery_end(app);
	quit_loop(app);
	set_flag(app, &app->end_done);
}

static bool end_is_done(const struct atl_app *app)
{
	return app->end_done;
}

// another thread may be ending app; the process ends after the main thread
static void wait_for_end(struct atl_app *app)
{
	if (!failed(app)) {
		atl_app_end_wait(app, end_is_done, GONE_MS);
		return;
	}
	atl_app_end_wait(app, is_reported, FIRST_FAILURE_MS);
	report(app); // without the texts, if they still haven't come
	atl_app_end_wait(app, is_reported, -1);
}
#endif

void atl_app_end(struct atl_app *app, enum atl_end_reason reason, int status)
{
	bool first = win(app, reason, status);
	if (first)
		begin_end(app);
#if ATL_ONE_PROCESS
	else if (app == atl_app_current())
		art_stop_current_thread();
#else
	if (first)
		end_here(app);
#endif
}

void atl_app_close(struct atl_app *app)
{
#if ATL_ONE_PROCESS
	int limit_ms;
	enum atl_hang hang = atl_watch_asked(app, &limit_ms);
	if (hang) {
		if (!win(app, ATL_END_FAILED, ATL_FAILED_STATUS))
			return;
		struct atl_failure failure = {.code = hang == ATL_HANG_START ? ATL_FAILURE_START_HUNG : ATL_FAILURE_HUNG, .thread = strdup("main")};
		if (asprintf((char **)&failure.summary, hang == ATL_HANG_START ? "the start didn't finish in %g s" : "no answer to an input for %g s",
		             limit_ms / 1000.0) < 0)
			abort();
		hand_over(app, &failure);
		begin_end(app); // the host hears of it here: "atl-ends" isn't there while the VM is made
		return;
	}
#endif
	atl_app_end(app, ATL_END_CLOSED, 0);
}

static void start_failed(JNIEnv *env, struct atl_app *app, enum atl_failure_code code, const char *summary)
{
	jthrowable exception = env ? take_exception(env) : NULL;
	if (win(app, ATL_END_FAILED, START_FAILED_STATUS)) {
		app->failure.code = code;
		struct atl_failure failure = {.code = code, .summary = summary ? strdup(summary) : NULL};
		if (!exception || summary) // texts first: without a VM the end is over when begin_end returns
			hand_over(app, &failure);
		begin_end(app);
		if (exception && !summary) {
			struct atl_failed_exception described = atl_failure_describe(env, exception);
			failure.summary = described.summary;
			failure.details = described.details;
			hand_over(app, &failure);
		}
#if !ATL_ONE_PROCESS
		report(app);
#endif
	}
	if (exception)
		(*env)->DeleteLocalRef(env, exception);
}

void atl_app_start_failed(JNIEnv *env, struct atl_app *app, const char *summary)
{
	start_failed(env, app, ATL_FAILURE_NO_START, summary);
}

struct unfreed {
	void (*free_fn)(void *data);
	void *data;
	struct unfreed *next;
};

static void free_all(struct unfreed *list)
{
	for (struct unfreed *next; list; list = next) {
		next = list->next;
		list->free_fn(list->data);
		free(list);
	}
}

// under free_lock
static struct unfreed *take_unfreed(struct atl_app *app)
{
	struct unfreed *list = app->unfreed;
	app->unfreed = NULL;
	app->unfreed_tail = &app->unfreed;
	return list;
}

static void free_posted(void *data)
{
	struct atl_app *app = data;
	pthread_mutex_lock(&app->free_lock);
	app->free_posted = false;
	struct unfreed *list = take_unfreed(app);
	pthread_mutex_unlock(&app->free_lock);
	free_all(list);
}

// a loop that quits drops what it took, so the list is the app's and a post only looks at it
void atl_app_free_on_main(struct atl_app *app, void (*free_fn)(void *data), void *data)
{
	pthread_mutex_lock(&app->free_lock);
	bool posts = !app->free_here && !app->free_posted;
	if (app->free_here) {
		free_fn(data);
	} else {
		struct unfreed *kept = malloc(sizeof(*kept));
		*kept = (struct unfreed){free_fn, data, NULL};
		*app->unfreed_tail = kept;
		app->unfreed_tail = &kept->next;
		app->free_posted = true;
	}
	pthread_mutex_unlock(&app->free_lock);
	if (posts)
		loop_main_post(app->loop, free_posted, app); // refused: the loop has quit, atl_app_main_over follows
}

// one post each, unlike free_posted's: it has to come after the posts before it
struct free_after {
	struct atl_app *app;
	void (*free_fn)(void *data);
	void *data;
	struct free_after *next, **link; // what points to it
};

static void free_after_posted(void *data)
{
	struct free_after *item = data;
	pthread_mutex_lock(&item->app->end_lock);
	*item->link = item->next;
	if (item->next)
		item->next->link = item->link;
	pthread_mutex_unlock(&item->app->end_lock);
	item->free_fn(item->data);
	free(item);
}

void atl_app_free_after_posts(struct atl_app *app, void (*free_fn)(void *data), void *data)
{
	struct free_after *item = malloc(sizeof(*item));
	if (!item)
		abort();
	pthread_mutex_lock(&app->end_lock);
	bool over = app->free_after_over;
	if (!over) {
		*item = (struct free_after){app, free_fn, data, app->free_after, &app->free_after};
		if (item->next)
			item->next->link = &item->next;
		app->free_after = item;
	}
	pthread_mutex_unlock(&app->end_lock);
	if (over) {
		free(item);
		free_fn(data);
	} else {
		loop_main_post(app->loop, free_after_posted, item); // refused or dropped by a quit: atl_app_main_over frees it
	}
}

#if ATL_ONE_PROCESS
// the main thread runs no post any more
static void free_after_rest(struct atl_app *app)
{
	pthread_mutex_lock(&app->end_lock);
	app->free_after_over = true;
	struct free_after *list = app->free_after;
	app->free_after = NULL;
	pthread_mutex_unlock(&app->end_lock);
	for (struct free_after *next; list; list = next) {
		next = list->next;
		list->free_fn(list->data);
		free(list);
	}
}

static void free_here(struct atl_app *app)
{
	pthread_mutex_lock(&app->free_lock);
	app->free_here = true;
	free_all(take_unfreed(app));
	pthread_mutex_unlock(&app->free_lock);
}
#endif

void atl_app_main_over(struct atl_app *app)
{
	atl_fail_main_over(app);
	if (win(app, ATL_END_FINISHED, 0)) {
		begin_end(app);
#if !ATL_ONE_PROCESS
		end_here(app);
#endif
	}
#if !ATL_ONE_PROCESS
	wait_for_end(app);
#endif
	if (app->window)
		ui_window_close(app->window);
#if ATL_ONE_PROCESS
	free_here(app);
	free_after_rest(app);
#endif
	set_flag(app, &app->main_over);
#if !ATL_ONE_PROCESS
	send_ended(app);
#endif
}

/* With several apps ART stops the calling thread afterwards, else the process ends: only a failure
 * needs anything done there. */
static void on_app_exit(JNIEnv *env, int status, bool run_hooks, jthrowable handled, bool may_wait)
{
	struct atl_app *app = atl_app_current() ?: atl_app_only();
	if (!app || (!ATL_ONE_PROCESS && !handled))
		return;
	if (!win(app, handled ? ATL_END_FAILED : ATL_END_EXITED, status)) {
#if ATL_ONE_PROCESS
		if (!art_thread_is_stopping())
			fprintf(stderr, "atl: another exit of %s, after its end\n", name_of(app));
#else
		if (failed(app))
			atl_app_end_wait(app, is_reported, FIRST_FAILURE_MS);
#endif
		return;
	}
	if (handled) {
		app->failure.code = ATL_FAILURE_OWN_HANDLER; // should the texts not come
		jobject thread = jc_Thread_currentThread(env);
		app->failure.thread = thread_name(env, thread);
		app->handled_thread = app->failure.thread ? strdup(app->failure.thread) : NULL;
		(*env)->DeleteLocalRef(env, thread);
		app->handled = (*env)->NewGlobalRef(env, handled);
	}
	app->run_hooks = run_hooks;
	begin_end(app);
#if ATL_ONE_PROCESS
	if (run_hooks && may_wait)
		atl_app_end_wait(app, hooks_are_over, -1);
#else
	describe_handled(env, app);
	report(app);
#endif
}

static void on_failed(JNIEnv *env, enum art_app_failure what, jobject thread, jthrowable exception)
{
	struct atl_app *app = atl_app_current() ?: atl_app_only();
	if (app) {
		fail_app(env, app, thread, exception, what == ART_APP_TIMED_OUT);
		return;
	}
	struct atl_failed_exception described = atl_failure_describe(env, exception);
	struct atl_failure failure = {.thread = thread_name(env, thread), .summary = described.summary, .details = described.details};
	if (what == ART_APP_SERVICE_LOST) // the process ends now
		report_outside(&failure);
	else
		fail_outside(what == ART_APP_TIMED_OUT ? OUTSIDE_TIMED_OUT : OUTSIDE_UNCAUGHT, &failure);
	free_texts(&failure);
}

int atl_ends_init(JNIEnv *env)
{
	jobject group = jc_get_ThreadGroup_mainThreadGroup(env);
	atl_no_app_group = (*env)->NewGlobalRef(env, group);
	(*env)->DeleteLocalRef(env, group);
#if ATL_ONE_PROCESS
	if (!atl_no_app_group || start_ends() || !art_set_failure_hook(on_art_failure)) {
		fprintf(stderr, "error: can't prepare for the ends of apps\n");
		return -1;
	}
#endif
	art_set_app_hooks(&(struct art_app_hooks){.exit = on_app_exit, .failed = on_failed});
	return 0;
}

// the thread's handler for exception; it may be the app's, which returns
static void dispatch(JNIEnv *env, jthrowable exception)
{
	jobject thread = jc_Thread_currentThread(env);
	jc_Thread_dispatchUncaughtException(env, thread, exception);
	if ((*env)->ExceptionCheck(env)) {
		fprintf(stderr, "error: the uncaught exception handler threw:\n");
		(*env)->ExceptionDescribe(env);
		(*env)->ExceptionClear(env);
	}
	(*env)->DeleteLocalRef(env, thread);
}

void exit_on_exception(JNIEnv *env)
{
	jthrowable exception = take_exception(env);
	if (!exception)
		return;
	struct atl_app *app = atl_app_current() ?: atl_app_only();
#if ATL_ONE_PROCESS
	// after the app's end its handler has run, or won't
	if (!art_thread_is_stopping() && !(app && atl_app_has_ended(app)))
		dispatch(env, exception);
	if (app) {
		if (!art_thread_is_stopping())
			atl_app_failed(env, app, exception);
	}
	(*env)->DeleteLocalRef(env, exception);
#else
	dispatch(env, exception);
	if (app)
		atl_app_failed(env, app, exception);
	fflush(stdout);
	_exit(ATL_FAILED_STATUS); // System.exit would wait for the app's shutdown hooks
#endif
}
