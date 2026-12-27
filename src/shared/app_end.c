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

#include "app.h"
#include "app_end.h"
#include "device_delivery.h"
#include "failure_exception.h"
#include "input.h"
#include "media_focus.h"
#include "test_fail.h"

#define END_STACK          (1024 * 1024) // a Java thread's
#define TEXTS_MS           2000          // for a failure's texts, which the app's own code makes
#define FIRST_FAILURE_MS   5000
#define WAIT_SLICE_MS      100
#define SUSPENDED_MS       1000          // a slice that comes back this late: the process slept
#define OUTSIDE_KINDS      16
#define RECORDED           16   // of ART's failures of no app, until "atl-ends" takes them
#define ATTACH_MS          1000 // for the next "atl-end" thread
#define OUTSIDE_FORGOTTEN_MS 60000

jobject atl_no_app_group;

bool atl_app_has_ended(struct atl_app *app)
{
	return app->outcome != 0;
}

static bool win(struct atl_app *app, enum atl_end_reason reason, int status)
{
	int running = 0;
	if (!atomic_compare_exchange_strong(&app->outcome, &running, reason + 1))
		return false;
	app->end_status = status;
	return true;
}

static void wait_slice(struct atl_app *app)
{
#ifdef __APPLE__
	struct timespec slice = {.tv_nsec = WAIT_SLICE_MS * 1000000};
	pthread_cond_timedwait_relative_np(&app->end_changed, &app->end_lock, &slice);
#else
	struct timespec end;
	clock_gettime(CLOCK_MONOTONIC, &end);
	end.tv_nsec += WAIT_SLICE_MS * 1000000;
	end.tv_sec += end.tv_nsec / 1000000000;
	end.tv_nsec %= 1000000000;
	pthread_cond_timedwait(&app->end_changed, &app->end_lock, &end);
#endif
}

bool atl_app_end_wait(struct atl_app *app, bool (*done)(const struct atl_app *app), int ms)
{
	int64_t waited = 0;
	pthread_mutex_lock(&app->end_lock);
	bool is_done;
	while (!(is_done = done(app)) && (ms < 0 || waited < ms)) {
		int64_t before = atl_uptime_ms();
		wait_slice(app);
		int64_t slice = atl_uptime_ms() - before;
		waited += slice > WAIT_SLICE_MS + SUSPENDED_MS ? WAIT_SLICE_MS : slice;
	}
	pthread_mutex_unlock(&app->end_lock);
	return is_done;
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
		app->failure = *failure;
		app->texts_here = true;
		pthread_cond_broadcast(&app->end_changed);
	}
	pthread_mutex_unlock(&app->end_lock);
	if (late)
		free_texts(failure);
}

// with what hand_over brought so far, whose texts are the caller's now; path: "" without a report. Once per app
static struct atl_failure report_failure(struct atl_app *app, char *path, size_t size)
{
	pthread_mutex_lock(&app->end_lock);
	app->texts_closed = true;
	struct atl_failure failure = app->failure;
	app->failure = (struct atl_failure){.code = failure.code};
	pthread_mutex_unlock(&app->end_lock);
	failure.app = app->label;
	failure.package = app->package;
	failure.version = app->version;
	if (!atl_failure_report(&failure, path, size))
		*path = '\0';
	return failure;
}

static void set_reported(struct atl_app *app)
{
	pthread_mutex_lock(&app->end_lock);
	app->report_written = true;
	pthread_cond_broadcast(&app->end_changed);
	pthread_mutex_unlock(&app->end_lock);
}

static void quit_loop(struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	bool quit = !app->loop_over && app->loop;
	app->loop_over = true; // atl_app_create quits a loop that comes later
	app->running = false;
	pthread_mutex_unlock(&app->insets_lock);
	if (quit)
		host_app_end(app);
}

static void end_java(JNIEnv *env, struct atl_app *app)
{
	media_java_app_end(app);
#if ATL_ONE_PROCESS // else ATLLoadedApp.end calls it
	if (app->record)
		jc_ATLShell_appEnded(env, app->record);
	clear_app_exception(env);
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
	atl_failure_report(&outside, path, sizeof(path));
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

/* An "atl-end" thread, on its stack. One waits attached, since a full heap lets no thread attach. */
struct ender {
	struct atl_app *app; // to end
};
static struct ender *spare; // the waiting one
static bool spare_starts;

static void enqueue(struct atl_app *app)
{
	pthread_mutex_lock(&queue_lock);
	*queue_tail = app;
	queue_tail = &app->next_end;
	pthread_cond_broadcast(&queue_changed);
	pthread_mutex_unlock(&queue_lock);
}

static void timed_wait_queue(int ms)
{
#ifdef __APPLE__
	struct timespec time = {.tv_sec = ms / 1000, .tv_nsec = ms % 1000 * 1000000};
	pthread_cond_timedwait_relative_np(&queue_changed, &queue_lock, &time);
#else
	struct timespec time;
	clock_gettime(CLOCK_MONOTONIC, &time);
	time.tv_nsec += ms % 1000 * 1000000;
	time.tv_sec += ms / 1000 + time.tv_nsec / 1000000000;
	time.tv_nsec %= 1000000000;
	pthread_cond_timedwait(&queue_changed, &queue_lock, &time);
#endif
}

static bool has_texts(const struct atl_app *app)
{
	return app->texts_here;
}

static bool failed(const struct atl_app *app)
{
	return app->outcome == ATL_END_FAILED + 1;
}

static void report_once(struct atl_app *app)
{
	if (!failed(app) || app->report_written)
		return;
	char path[PATH_MAX];
	struct atl_failure failure = report_failure(app, path, sizeof(path));
	free_texts(&failure);
	set_reported(app);
}

// ends app for good; end_unthreaded may have done the first steps
static void end_app(JNIEnv *env, struct atl_app *app)
{
	if (failed(app) && !app->report_written)
		atl_app_end_wait(app, has_texts, TEXTS_MS);
	report_once(app);
	atl_fail_wait(app, false);
	art_stop_app(env, app->group);
	atl_fail_wait(app, true);
	atl_app_services_end(app);
	atl_device_delivery_end(app);
	quit_loop(app);
	// last: a thread that is left over may have the Java locks this takes
	end_java(env, app);
}

/* No thread can be had: what the user sees, on "atl-ends", which waits for no app. The report comes
 * before the loop's end, after which the process may exit. */
static void end_unthreaded(JNIEnv *env, struct atl_app *app)
{
	art_stop_app(env, app->group);
	report_once(app);
	quit_loop(app);
}

static JNIEnv *attach(const char *name)
{
	JavaVMAttachArgs args = {.version = JNI_VERSION_1_6, .name = (char *)name, .group = atl_no_app_group};
	JNIEnv *env;
	return (*jvm)->AttachCurrentThreadAsDaemon(jvm, (void *)&env, &args) == JNI_OK ? env : NULL;
}

static void *run_ender(void *data)
{
	JNIEnv *env = attach("atl-end");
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
		if (spare_starts)
			break;
	}
	pthread_cond_broadcast(&queue_changed);
	pthread_mutex_unlock(&queue_lock);
	if (env)
		(*jvm)->DetachCurrentThread(jvm);
	return NULL;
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
	int64_t end = atl_uptime_ms() + ATTACH_MS;
	while (!spare && spare_starts && atl_uptime_ms() < end)
		timed_wait_queue(WAIT_SLICE_MS);
	if (!spare)
		return false;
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

static void *run_ends(void *data)
{
	JNIEnv *env = attach("atl-ends");
	struct ends_start *start = data;
	struct atl_app *left = NULL; // the ends that end_unthreaded began, newest first
	pthread_mutex_lock(&queue_lock);
	start->attached = env;
	start->done = true;
	pthread_cond_broadcast(&queue_changed);
	while (env) {
		struct atl_failure failure;
		struct atl_app *app = queue_head;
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
			if (!give(app)) {
				pthread_mutex_unlock(&queue_lock);
				end_unthreaded(env, app);
				pthread_mutex_lock(&queue_lock);
				app->next_end = left;
				left = app;
			}
		} else if (left) {
			struct atl_app *next = left->next_end; // give makes left another thread's
			if (give(left))
				left = next;
			else
				timed_wait_queue(WAIT_SLICE_MS);
		} else {
			pthread_cond_wait(&queue_changed, &queue_lock);
		}
	}
	pthread_mutex_unlock(&queue_lock);
	return NULL;
}

static int start_ends(void)
{
#ifdef __APPLE__
	pthread_cond_init(&queue_changed, NULL);
#else
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&queue_changed, &attr);
	pthread_condattr_destroy(&attr);
#endif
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
	enqueue(app);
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
	if (app->outcome == ATL_END_FAILED + 1) // the process ends with the first failure's report and window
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
#if ATL_ONE_PROCESS
	enqueue(app);
#endif
	struct atl_failed_exception described = atl_failure_describe(env, exception);
	hand_over(app, &(struct atl_failure){
		.code = timed_out ? ATL_FAILURE_FINALIZER : described.code, .thread = thread_name(env, thread),
		.summary = described.summary, .details = described.details,
	});
#if !ATL_ONE_PROCESS
	char path[PATH_MAX];
	struct atl_failure failure = report_failure(app, path, sizeof(path));
	host_process_failed(&failure, *path ? path : NULL);
	free_texts(&failure);
	set_reported(app);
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

void atl_app_end(struct atl_app *app, enum atl_end_reason reason, int status)
{
	bool first = win(app, reason, status);
#if ATL_ONE_PROCESS
	if (first)
		enqueue(app);
	else if (app == atl_app_current())
		art_stop_current_thread();
#else
	if (!first)
		return;
	atl_app_services_end(app);
	end_java(get_jni_env(), app);
	atl_device_delivery_end(app);
	quit_loop(app);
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
	art_set_app_hooks(&(struct art_app_hooks){.failed = on_failed});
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

static jthrowable take_exception(JNIEnv *env)
{
	jthrowable exception = (*env)->ExceptionOccurred(env);
	if (exception)
		(*env)->ExceptionClear(env);
	return exception;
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
		(*env)->DeleteLocalRef(env, exception);
		return;
	}
#else
	dispatch(env, exception);
	if (app)
		atl_app_failed(env, app, exception);
#endif
	fflush(stdout);
	_exit(ATL_FAILED_STATUS); // System.exit would wait for the app's shutdown hooks
}

void outside_exception(JNIEnv *env)
{
#if ATL_ONE_PROCESS
	jthrowable exception = take_exception(env);
	if (!exception)
		return;
	dispatch(env, exception);
	(*env)->DeleteLocalRef(env, exception);
#else
	exit_on_exception(env);
#endif
}
