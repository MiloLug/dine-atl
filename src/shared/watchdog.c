/* SPDX-License-Identifier: MIT */
#define _GNU_SOURCE // asprintf
#include "watchdog.h"

#if ATL_ONE_PROCESS
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#ifdef __APPLE__
#include <sys/sysctl.h>
#endif

#include <art_embedder.h>

#include "src/api-impl-jni/generated_headers/android_atl_ATLLoadedApp.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/host.h"

#include "app.h"
#include "app_end.h"
#include "failure.h"
#include "input.h"
#include "thread_names.h"
#include "timed_wait.h"

#define INPUT_LIMIT_MS 10000 // twice Android's: app code is interpreted
#define START_LIMIT_MS 30000

#define TICK_MS        250
#define LATE_MS        1000 // a tick this much too late: the process was stopped or suspended
#define WATCH_STACK    (512 * 1024)

/* A leaf: no call into the host, a loop, the VM or another part of ATL while it is held. */
static pthread_mutex_t watch_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t watch_changed; // for the watchdog's thread
static pthread_cond_t pulse_asked;
static pthread_once_t once = PTHREAD_ONCE_INIT;
static struct atl_app *watched; // every app that started; none leaves the list
static bool idle;               // the thread waits without a timeout
static int input_limit_ms = INPUT_LIMIT_MS, start_limit_ms = START_LIMIT_MS;

// "atl-pulse"
static bool pulse_there, pulse_open; // it runs; it was asked and hasn't answered
static int pulse_age_ms;
static struct atl_app *stuck_for; // the app whose count found the VM stuck, until the VM answers
static enum { VM_TOLD, VM_TELL_STUCK, VM_TELL_ANSWERED } vm_tell;
static struct atl_app *vm_tell_app;
static int64_t stuck_since_ms;

#ifdef ATL_TEST_HOOKS
static bool logs;
#endif

static void say(const char *format, ...)
{
#if defined(ATL_TEST_HOOKS) || !defined(__APPLE__)
	va_list args;
	va_start(args, format);
	vfprintf(stderr, format, args);
	va_end(args);
#endif
}

static const char *name_of(struct atl_app *app)
{
	const char *package = atl_app_package(app);
	if (package)
		return package;
	pthread_mutex_lock(&app->insets_lock);
	const char *name = app->host_name;
	pthread_mutex_unlock(&app->insets_lock);
	return name ?: "-";
}

bool atl_watch_traced(void)
{
#ifdef __APPLE__
	struct kinfo_proc info = {0};
	size_t size = sizeof(info);
	int name[] = {CTL_KERN, KERN_PROC, KERN_PROC_PID, getpid()};
	return !sysctl(name, sizeof(name) / sizeof(*name), &info, &size, NULL, 0) && (info.kp_proc.p_flag & P_TRACED);
#else
	char status[4096];
	int fd = open("/proc/self/status", O_RDONLY | O_CLOEXEC);
	if (fd < 0)
		return false;
	ssize_t size = read(fd, status, sizeof(status) - 1);
	close(fd);
	status[size > 0 ? size : 0] = '\0';
	const char *tracer = strstr(status, "\nTracerPid:");
	return tracer && atoi(tracer + strlen("\nTracerPid:"));
#endif
}

/* The rest up to atl_watch_tick is under watch_lock where it says nothing else. */

static bool is_shown(const struct atl_watch *watch)
{
	return watch->listed && !watch->over && !watch->hidden && !watch->left;
}

static bool is_counted(const struct atl_watch *watch)
{
	return is_shown(watch) && !watch->asked && !watch->persons && (watch->starting || watch->waiting);
}

static int limit_of(const struct atl_watch *watch)
{
	return watch->starting ? start_limit_ms : input_limit_ms;
}

static void wake(void)
{
	pthread_cond_signal(&watch_changed);
}

static void withdraw(struct atl_watch *watch)
{
	if (!watch->asked)
		return;
	watch->asked = ATL_HANG_NONE;
	watch->tell = watch->tell == ATL_WATCH_TELL_HUNG ? ATL_WATCH_TOLD : ATL_WATCH_TELL_ANSWERED;
	wake();
}

static void restart(struct atl_watch *watch)
{
	watch->age_ms = 0;
#ifdef ATL_TEST_HOOKS
	watch->since_ms = logs ? atl_uptime_ms() : 0;
#endif
}

// the app went on: the ms for say_longest, 0: none
static int64_t went_on(struct atl_watch *watch)
{
	int64_t longest = 0;
#ifdef ATL_TEST_HOOKS
	int64_t ms = logs && is_shown(watch) && !watch->persons ? atl_uptime_ms() - watch->since_ms : 0;
	if (ms > watch->longest_ms)
		longest = watch->longest_ms = ms;
#endif
	restart(watch);
	withdraw(watch);
	return longest;
}

// without the lock
static void say_longest(struct atl_app *app, const char *what, int64_t longest_ms)
{
	if (longest_ms)
		say("atl: longest %s: %s %lld ms\n", what, name_of(app), (long long)longest_ms);
}

static void restart_all(void)
{
	for (struct atl_app *app = watched; app; app = app->watch.next)
		restart(&app->watch);
	pulse_age_ms = 0;
}

static bool has_to_tell(void)
{
	if (vm_tell || (stuck_for && !pulse_open))
		return true;
	for (struct atl_app *app = watched; app; app = app->watch.next) {
		if (app->watch.tell)
			return true;
	}
	return false;
}

static bool has_to_tick(void)
{
	if (stuck_for)
		return false;
	for (struct atl_app *app = watched; app; app = app->watch.next) {
		if (is_counted(&app->watch) || (is_shown(&app->watch) && app->watch.asked))
			return true;
	}
	return false;
}

static void find_stuck(struct atl_app *app)
{
	stuck_for = vm_tell_app = app;
	vm_tell = VM_TELL_STUCK;
	stuck_since_ms = atl_uptime_ms() - pulse_age_ms;
}

static void look_at_apps(int ms)
{
	bool ask = false, attached_known = false;
	for (struct atl_app *app = watched; app; app = app->watch.next) {
		struct atl_watch *watch = &app->watch;
		bool asked = is_shown(watch) && watch->asked;
		if (!asked && !is_counted(watch)) {
			watch->age_ms = 0;
			continue;
		}
		int limit = asked ? input_limit_ms : limit_of(watch);
		if (!asked)
			watch->age_ms += ms;
		ask = ask || asked || watch->age_ms * 2 >= limit;
		bool stuck = pulse_open && pulse_age_ms * 2 >= limit && (asked || watch->age_ms >= limit);
		bool hung = !asked && !pulse_open && watch->age_ms >= limit;
		if (!stuck && !hung)
			continue;
		if (!attached_known && atl_watch_traced()) {
			restart_all();
			return;
		}
		attached_known = true;
		if (stuck) {
			find_stuck(app);
			return;
		}
		watch->asked = watch->starting ? ATL_HANG_START : ATL_HANG_INPUT;
		watch->tell = ATL_WATCH_TELL_HUNG;
	}
	if (ask && pulse_there && !pulse_open) {
		pulse_open = true;
		pulse_age_ms = 0;
		pthread_cond_signal(&pulse_asked);
	}
}

/* D01 */

static void add(char **text, const char *format, ...)
{
	char *line, *joined;
	va_list args;
	va_start(args, format);
	int length = vasprintf(&line, format, args);
	va_end(args);
	if (length < 0)
		abort();
	if (asprintf(&joined, "%s%s", *text ?: "", line) < 0)
		abort();
	free(line);
	free(*text);
	*text = joined;
}

static void add_thread(const char *name, void *data)
{
	add(data, "%s\n", name);
}

// without the lock, on the watchdog's thread, which is the only one that reads and writes it
static char stuck_report[PATH_MAX];

static void report_stuck(int64_t since_ms)
{
	char *summary = NULL, *apps = NULL, *threads = NULL;
	add(&summary, "the VM hasn't answered for %lld s", (long long)(atl_uptime_ms() - since_ms + 500) / 1000);
	pthread_mutex_lock(&watch_lock);
	struct atl_app *app = watched; // later ones come before it
	pthread_mutex_unlock(&watch_lock);
	for (; app; app = app->watch.next) {
		if (app->ended_sent)
			continue;
		pthread_mutex_lock(&watch_lock);
		struct atl_watch watch = app->watch;
		pthread_mutex_unlock(&watch_lock);
		add(&apps, "%s: %s, %s%s\n", name_of(app), watch.over ? "ending" : watch.starting ? "starting" : "running",
		    is_shown(&watch) || (watch.over && !watch.hidden && !watch.left) ? "on screen" : "in the back", watch.asked ? ", hung" : "");
	}
	atl_thread_names(add_thread, &threads);
	struct atl_failure failure = {.code = ATL_FAILURE_VM_STUCK, .summary = summary, .apps = apps, .threads = threads};
	if (!atl_failure_report(&failure, stuck_report, sizeof(stuck_report)))
		stuck_report[0] = '\0';
	free(summary);
	free(apps);
	free(threads);
}

static void report_answered(int64_t since_ms)
{
	int fd = stuck_report[0] ? open(stuck_report, O_WRONLY | O_APPEND | O_CLOEXEC) : -1;
	if (fd < 0)
		return;
	dprintf(fd, "\nThe VM answered again after %lld s: the apps went on.\n", (long long)(atl_uptime_ms() - since_ms + 500) / 1000);
	close(fd);
}

// what the last look found, one after the other, each without the lock
static void tell(void)
{
	for (;;) {
		pthread_mutex_lock(&watch_lock);
		int vm = vm_tell;
		struct atl_app *app = vm_tell_app;
		int64_t since_ms = stuck_since_ms;
		vm_tell = VM_TOLD;
		int what = ATL_WATCH_TOLD;
		enum atl_hang asked = ATL_HANG_NONE;
		if (!vm) {
			for (app = watched; app && !app->watch.tell; app = app->watch.next)
				;
			if (app) {
				what = app->watch.tell;
				asked = app->watch.asked;
				app->watch.tell = ATL_WATCH_TOLD;
			}
		}
		pthread_mutex_unlock(&watch_lock);
		if (!app || (!vm && !what))
			return;
		if (vm == VM_TELL_STUCK) {
			report_stuck(since_ms);
			host_vm_stuck(app);
		} else if (vm) {
			report_answered(since_ms);
			say("atl: vm answers\n");
			host_vm_answered(app);
		} else if (atl_app_has_ended(app)) {
			continue;
		} else if (what == ATL_WATCH_TELL_HUNG) {
			say("atl: hung: %s %s\n", name_of(app), asked == ATL_HANG_START ? "start" : "input");
			host_app_hung(app, asked == ATL_HANG_START);
		} else {
			say("atl: answers: %s\n", name_of(app));
			host_app_answered(app);
		}
	}
}

void atl_watch_tick(int ms)
{
	pthread_mutex_lock(&watch_lock);
	if (ms > TICK_MS + LATE_MS) {
		restart_all();
		ms = 0;
	}
	if (stuck_for) {
		if (!pulse_open) {
			vm_tell = VM_TELL_ANSWERED;
			stuck_for = NULL;
			restart_all();
		}
	} else {
		if (pulse_open)
			pulse_age_ms += ms;
		look_at_apps(ms);
	}
	pthread_mutex_unlock(&watch_lock);
	tell();
}

static void *run_watchdog(void *data)
{
#ifdef __APPLE__
	pthread_setname_np("atl-watchdog");
#else
	pthread_setname_np(pthread_self(), "atl-watchdog");
#endif
	pthread_mutex_lock(&watch_lock);
	for (;;) {
		int waited = 0;
		if (!has_to_tell()) {
			if (!has_to_tick()) {
				idle = true;
				pthread_cond_wait(&watch_changed, &watch_lock);
				idle = false;
				continue;
			}
			int64_t before = atl_uptime_ms();
			atl_cond_wait_ms(&watch_changed, &watch_lock, TICK_MS);
			waited = atl_uptime_ms() - before;
		}
		pthread_mutex_unlock(&watch_lock);
		atl_watch_tick(waited);
		pthread_mutex_lock(&watch_lock);
	}
	return NULL;
}

static bool start_thread(void *(*run)(void *data), void *data)
{
	pthread_attr_t attr;
	pthread_attr_init(&attr);
	pthread_attr_setstacksize(&attr, WATCH_STACK);
	pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
	pthread_t thread;
	int error = pthread_create(&thread, &attr, run, data);
	pthread_attr_destroy(&attr);
	if (error)
		fprintf(stderr, "error: no thread to watch the apps: %s\n", strerror(error));
	return !error;
}

static void begin(void)
{
	atl_cond_init(&watch_changed);
	atl_cond_init(&pulse_asked);
#ifdef ATL_TEST_HOOKS
	const char *limits = getenv("ATL_WATCH_LIMITS");
	if (limits && sscanf(limits, "%d,%d", &input_limit_ms, &start_limit_ms) != 2)
		fprintf(stderr, "error: ATL_WATCH_LIMITS is <input ms>,<start ms>, not \"%s\"\n", limits);
	logs = getenv("ATL_WATCH_LOG");
#endif
	start_thread(run_watchdog, NULL);
}

void atl_watch_start(struct atl_app *app)
{
	pthread_once(&once, begin);
	pthread_mutex_lock(&watch_lock);
	struct atl_watch *watch = &app->watch;
	if (!watch->over && !watch->listed) {
		watch->listed = watch->starting = true;
		restart(watch);
		watch->next = watched;
		watched = app;
		if (idle)
			wake();
	}
	pthread_mutex_unlock(&watch_lock);
}

void atl_watch_started(struct atl_app *app)
{
	pthread_mutex_lock(&watch_lock);
	int64_t longest = 0;
	if (app->watch.starting) {
		longest = went_on(&app->watch);
		app->watch.starting = false;
#ifdef ATL_TEST_HOOKS
		app->watch.longest_ms = 0; // the start's; from now on the answers'
#endif
	}
	pthread_mutex_unlock(&watch_lock);
	say_longest(app, "start", longest);
}

void atl_watch_over(struct atl_app *app)
{
	pthread_mutex_lock(&watch_lock);
	app->watch.over = true;
	app->watch.asked = ATL_HANG_NONE;
	app->watch.tell = ATL_WATCH_TOLD;
	pthread_mutex_unlock(&watch_lock);
}

static void show(struct atl_watch *watch, bool *flag, bool value)
{
	bool was_shown = is_shown(watch);
	*flag = value;
	if (is_shown(watch) == was_shown)
		return;
	restart(watch);
	if (was_shown)
		withdraw(watch);
	else if (idle)
		wake();
}

void atl_watch_shown(struct atl_app *app, bool shown)
{
	pthread_mutex_lock(&watch_lock);
	if (shown)
		show(&app->watch, &app->watch.left, false);
	show(&app->watch, &app->watch.hidden, !shown);
	pthread_mutex_unlock(&watch_lock);
}

void atl_watch_left(struct atl_app *app, bool left)
{
	pthread_mutex_lock(&watch_lock);
	show(&app->watch, &app->watch.left, left);
	pthread_mutex_unlock(&watch_lock);
}

void atl_app_on_screen(struct atl_app *app, bool on_screen)
{
	pthread_mutex_lock(&watch_lock);
	show(&app->watch, &app->watch.hidden, !on_screen);
	pthread_mutex_unlock(&watch_lock);
}

void atl_watch_person(struct atl_app *app, bool waits)
{
	pthread_mutex_lock(&watch_lock);
	app->watch.persons += waits ? 1 : -1;
	restart(&app->watch);
	withdraw(&app->watch); // its main thread went on
	if (idle)
		wake();
	pthread_mutex_unlock(&watch_lock);
}

void atl_app_wait(struct atl_app *app)
{
	pthread_mutex_lock(&watch_lock);
	if (app->watch.asked) {
		app->watch.asked = ATL_HANG_NONE;
		app->watch.tell = ATL_WATCH_TOLD;
		restart(&app->watch);
		if (idle)
			wake();
	}
	pthread_mutex_unlock(&watch_lock);
}

enum atl_hang atl_watch_asked(struct atl_app *app, int *limit_ms)
{
	pthread_mutex_lock(&watch_lock);
	enum atl_hang asked = app->watch.asked;
	*limit_ms = asked == ATL_HANG_START ? start_limit_ms : input_limit_ms;
	pthread_mutex_unlock(&watch_lock);
	return asked;
}

/* Inputs */

struct input {
	struct atl_app *app;
	void (*fn)(void *data);
	void *data;
};

static void posted(struct atl_app *app)
{
	pthread_mutex_lock(&watch_lock);
	struct atl_watch *watch = &app->watch;
	if (!watch->waiting++ && !watch->starting)
		restart(watch);
	if (idle && is_counted(watch))
		wake();
	pthread_mutex_unlock(&watch_lock);
}

static void refused(struct atl_app *app)
{
	pthread_mutex_lock(&watch_lock);
	app->watch.waiting--;
	pthread_mutex_unlock(&watch_lock);
}

static void input_went_on(struct atl_app *app, bool answered)
{
	pthread_mutex_lock(&watch_lock);
	int64_t longest = app->watch.starting ? 0 : went_on(&app->watch);
	if (answered)
		app->watch.waiting--;
	pthread_mutex_unlock(&watch_lock);
	say_longest(app, "input", longest);
}

void atl_watch_answered(struct atl_app *app)
{
	input_went_on(app, true);
}

static void run_input(void *data)
{
	struct input input = *(struct input *)data;
	free(data);
	input.fn(input.data);
	if (atl_app_has_ended(input.app))
		return;
	input_went_on(input.app, false); // it isn't stuck in fn
	JNIEnv *env = get_jni_env();
	jc_ATLLoadedApp_atlInputRan(env, input.app->record);
	if (atl_app_has_ended(input.app))
		(*env)->ExceptionClear(env);
	else if (clear_app_exception(env))
		atl_watch_answered(input.app); // no message was sent
}

bool atl_input_post(struct atl_app *app, void (*fn)(void *data), void *data)
{
	if (!app)
		return false;
	struct input *input = malloc(sizeof(*input));
	if (!input)
		abort();
	*input = (struct input){app, fn, data};
	posted(app); // first: it may run at once
	if (loop_main_post(atl_app_loop(app), run_input, input))
		return true;
	refused(app);
	free(input);
	return false;
}

JNIEXPORT void JNICALL Java_android_atl_ATLLoadedApp_nativeInputAnswered(JNIEnv *env, jclass class)
{
	atl_watch_answered(atl_app_current());
}

/* The VM's sign of life */

struct pulse_start {
	bool done, attached;
	pthread_cond_t changed;
};

static void *run_pulse(void *data)
{
	JavaVMAttachArgs args = {.version = JNI_VERSION_1_6, .name = "atl-pulse", .group = atl_no_app_group};
	JNIEnv *env;
	bool attached = (*jvm)->AttachCurrentThreadAsDaemon(jvm, (void *)&env, &args) == JNI_OK;
	struct pulse_start *start = data;
	pthread_mutex_lock(&watch_lock);
	start->attached = pulse_there = attached;
	start->done = true;
	pthread_cond_signal(&start->changed);
	while (attached) {
		while (!pulse_open)
			pthread_cond_wait(&pulse_asked, &watch_lock);
		pthread_mutex_unlock(&watch_lock);
		art_wait_for_gc(env);
		pthread_mutex_lock(&watch_lock);
		pulse_open = false;
		if (stuck_for)
			wake();
	}
	pthread_mutex_unlock(&watch_lock);
	return NULL;
}

int atl_watch_vm_init(void)
{
	pthread_once(&once, begin);
	struct pulse_start start = {.changed = PTHREAD_COND_INITIALIZER};
	if (!start_thread(run_pulse, &start))
		return -1;
	pthread_mutex_lock(&watch_lock);
	while (!start.done)
		pthread_cond_wait(&start.changed, &watch_lock);
	pthread_mutex_unlock(&watch_lock);
	if (!start.attached)
		fprintf(stderr, "error: the thread that answers for the VM can't attach\n");
	return start.attached ? 0 : -1;
}
#endif
