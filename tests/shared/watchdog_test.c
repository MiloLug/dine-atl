/* SPDX-License-Identifier: MIT */
/* The watch for hangs (watchdog.c) on a fake loop, host and VM: what counts as unanswered, for how
 * long, what the host hears, and that nothing is called under its lock. Its own thread runs only in
 * test_thread; elsewhere the test makes each look. */

#define _GNU_SOURCE
#include <jni.h>
#include <dirent.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ptrace.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#include <art_embedder.h>

#include "src/api-impl-jni/generated_headers/android_atl_ATLClipboard.h"
#include "src/api-impl-jni/util.h"
#include "src/shared/app.h"
#include "src/shared/app_end.h"
#include "src/shared/clipboard_service.h"
#include "src/shared/failure.h"
#include "src/shared/input.h"
#include "src/shared/nav.h"
#include "src/shared/system_hooks.h"
#include "src/shared/upcall.h"
#include "src/shared/watchdog.h"
#include "src/slots/host.h"

#define TICK 250
#define INPUT_TICKS 4 // to the limits below
#define START_TICKS 12
#define LIMITS "1000,3000"

static atomic_int failures;

static void check_at(int line, bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: line %d: %s\n", line, what);
	}
}
#define CHECK(condition) check_at(__LINE__, condition, #condition)

/* The locks a thread holds. */
static _Thread_local int held;

static void called(const char *what)
{
	if (held) {
		failures++;
		printf("FAIL: %s is called under a lock\n", what);
	}
}

int __real_pthread_mutex_lock(pthread_mutex_t *lock);
int __real_pthread_mutex_unlock(pthread_mutex_t *lock);
int __real_pthread_cond_wait(pthread_cond_t *cond, pthread_mutex_t *lock);
int __real_pthread_cond_signal(pthread_cond_t *cond);
int __real_pthread_create(pthread_t *thread, const pthread_attr_t *attr, void *(*run)(void *), void *data);

int __wrap_pthread_mutex_lock(pthread_mutex_t *lock)
{
	called("pthread_mutex_lock");
	int error = __real_pthread_mutex_lock(lock);
	held++;
	return error;
}

int __wrap_pthread_mutex_unlock(pthread_mutex_t *lock)
{
	held--;
	return __real_pthread_mutex_unlock(lock);
}

static _Thread_local bool is_pulse;
static pthread_cond_t *_Atomic pulse_cond;
static atomic_bool pulse_waits;

int __wrap_pthread_cond_wait(pthread_cond_t *cond, pthread_mutex_t *lock)
{
	if (is_pulse) {
		pulse_cond = cond;
		pulse_waits = true;
	}
	return __real_pthread_cond_wait(cond, lock);
}

int __wrap_pthread_cond_signal(pthread_cond_t *cond)
{
	if (cond == pulse_cond)
		pulse_waits = false;
	return __real_pthread_cond_signal(cond);
}

static bool without_thread; // the watchdog's, the first one made
static int threads_made;

int __wrap_pthread_create(pthread_t *thread, const pthread_attr_t *attr, void *(*run)(void *), void *data)
{
	called("pthread_create");
	return !threads_made++ && without_thread ? 0 : __real_pthread_create(thread, attr, run, data);
}

/* What the host heard, a line each. */
static pthread_mutex_t events_lock = PTHREAD_MUTEX_INITIALIZER;
static char events[4096];

static void event(const char *format, ...)
{
	char line[256];
	va_list args;
	va_start(args, format);
	vsnprintf(line, sizeof(line), format, args);
	va_end(args);
	__real_pthread_mutex_lock(&events_lock);
	snprintf(events + strlen(events), sizeof(events) - strlen(events), "%s\n", line);
	__real_pthread_mutex_unlock(&events_lock);
}

// takes them
static bool heard(const char *wanted)
{
	__real_pthread_mutex_lock(&events_lock);
	bool same = !strcmp(events, wanted);
	if (!same)
		printf("heard \"%s\", not \"%s\"\n", events, wanted);
	*events = '\0';
	__real_pthread_mutex_unlock(&events_lock);
	return same;
}

struct test_app {
	struct atl_app app;
	const char *name;
	bool ended, refuses, throws;
	int messages; // that its main Looper hasn't run
};

static struct test_app *app_new(const char *name)
{
	struct test_app *app = calloc(1, sizeof(*app));
	pthread_mutex_init(&app->app.insets_lock, NULL);
	app->name = name;
	app->app.record = (jobject)app;
	return app;
}

static struct test_app *of(struct atl_app *app)
{
	return (struct test_app *)app;
}

/* The app's loop: the posts of all apps, in order. */
static struct {
	void (*fn)(void *);
	void *data;
} posts[64];
static int n_posts;

struct loop_main *atl_app_loop(struct atl_app *app)
{
	called("atl_app_loop");
	return (struct loop_main *)app;
}

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	called("loop_main_post");
	if (of((struct atl_app *)loop)->refuses)
		return false;
	posts[n_posts].fn = fn;
	posts[n_posts++].data = data;
	return true;
}

static void run_post(void)
{
	void (*fn)(void *) = posts[0].fn;
	void *data = posts[0].data;
	memmove(posts, posts + 1, --n_posts * sizeof(*posts));
	fn(data);
}

static void run_message(struct test_app *app)
{
	CHECK(app->messages > 0);
	app->messages--;
	atl_watch_answered(&app->app);
}

static bool exception_pending;

static jclass find_class(JNIEnv *env, const char *name) { return (jclass)name; }
static jobject same_ref(JNIEnv *env, jobject object) { return object; }
static void no_ref(JNIEnv *env, jobject object) {}
static jmethodID method_id(JNIEnv *env, jclass class, const char *name, const char *sig) { return (jmethodID)name; }
static jboolean exception_check(JNIEnv *env) { return exception_pending; }

static void call_void(JNIEnv *env, jobject object, jmethodID method, ...)
{
	called("CallVoidMethod");
	CHECK(!strcmp((char *)method, "atlInputRan"));
	struct test_app *app = (struct test_app *)object;
	if (app->throws)
		exception_pending = true;
	else
		app->messages++;
}

static const struct JNINativeInterface_ env_functions = {
	.FindClass = find_class,
	.NewGlobalRef = same_ref,
	.DeleteGlobalRef = no_ref,
	.DeleteLocalRef = no_ref,
	.GetMethodID = method_id,
	.ExceptionCheck = exception_check,
	.CallVoidMethod = call_void,
};
static JNIEnv fake_env = &env_functions;

bool clear_app_exception(JNIEnv *env)
{
	called("clear_app_exception");
	bool threw = exception_pending;
	exception_pending = false;
	return threw;
}

/* The VM. */
static JavaVM fake_vm;
JavaVM *jvm = &fake_vm;
jobject atl_no_app_group;
static atomic_bool vm_held;

static jint attach_as_daemon(JavaVM *vm, void **env, void *args)
{
	called("AttachCurrentThreadAsDaemon");
	is_pulse = true;
	pthread_setname_np(pthread_self(), "atl-pulse"); // as ART does
	*env = &fake_env;
	return JNI_OK;
}
static const struct JNIInvokeInterface_ invoke = {.AttachCurrentThreadAsDaemon = attach_as_daemon};

JNIEnv *get_jni_env(void)
{
	return &fake_env;
}

bool art_thread_is_stopping(void)
{
	return false;
}

void art_wait_for_gc(JNIEnv *env)
{
	called("art_wait_for_gc");
	while (vm_held)
		usleep(200);
}

const char *atl_app_package(struct atl_app *app)
{
	called("atl_app_package");
	return of(app)->name;
}

bool atl_app_has_ended(struct atl_app *app)
{
	called("atl_app_has_ended");
	return of(app)->ended;
}

static struct atl_app *current;

struct atl_app *atl_app_current(void)
{
	return current;
}

struct loop_main *loop_main_current(void)
{
	return (struct loop_main *)current;
}

int64_t atl_uptime_ms(void)
{
	struct timespec time;
	clock_gettime(CLOCK_MONOTONIC, &time);
	return time.tv_sec * 1000 + time.tv_nsec / 1000000;
}

static char report_path[] = "/tmp/watchdog_test.XXXXXX";
static char report_apps[1024], report_threads[8192], report_summary[128];

bool atl_failure_report(const struct atl_failure *failure, char *path, size_t size)
{
	called("atl_failure_report");
	event("report %d", failure->code == ATL_FAILURE_VM_STUCK);
	snprintf(report_apps, sizeof(report_apps), "%s", failure->apps);
	snprintf(report_threads, sizeof(report_threads), "%s", failure->threads);
	snprintf(report_summary, sizeof(report_summary), "%s", failure->summary);
	snprintf(path, size, "%s", report_path);
	return true;
}

void host_app_hung(struct atl_app *app, bool start)
{
	called("host_app_hung");
	event("hung %s %s", of(app)->name, start ? "start" : "input");
}

void host_app_answered(struct atl_app *app)
{
	called("host_app_answered");
	event("answered %s", of(app)->name);
}

void host_vm_stuck(struct atl_app *app)
{
	called("host_vm_stuck");
	event("stuck %s", of(app)->name);
}

void host_vm_answered(struct atl_app *app)
{
	called("host_vm_answered");
	event("vm answered %s", of(app)->name);
}

static void tick(int n)
{
	while (n--) {
		atl_watch_tick(TICK);
		while (pulse_cond && !pulse_waits && !vm_held)
			usleep(100);
	}
}

static void hold_vm(void)
{
	vm_held = true;
}

static void release_vm(void)
{
	vm_held = false;
	while (!pulse_waits)
		usleep(100);
}

static int inputs_run;

static void input(void *data)
{
	called("the input's function");
	inputs_run++;
}

static struct test_app *started(const char *name)
{
	struct test_app *app = app_new(name);
	atl_watch_start(&app->app);
	atl_watch_started(&app->app);
	return app;
}

static void post(struct test_app *app)
{
	CHECK(atl_input_post(&app->app, input, NULL));
}

static void answer(struct test_app *app)
{
	run_post();
	run_message(app);
}

static void finish(struct test_app *app)
{
	atl_watch_over(&app->app);
	app->ended = app->app.ended_sent = true;
	n_posts = 0;
	tick(1);
	CHECK(heard(""));
}

static void test_start(void)
{
	struct test_app *app = app_new("a");
	atl_watch_start(&app->app);
	post(app); // while it starts only the start counts
	run_post();
	run_message(app);
	tick(START_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a start\n"));
	int limit;
	CHECK(atl_watch_asked(&app->app, &limit) == ATL_HANG_START && limit == 3000);
	tick(START_TICKS + 1);
	CHECK(heard(""));
	atl_app_wait(&app->app);
	tick(START_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a start\n"));
	atl_watch_started(&app->app);
	tick(1);
	CHECK(heard("answered a\n"));
	CHECK(atl_watch_asked(&app->app, &limit) == ATL_HANG_NONE);
	tick(START_TICKS + 1); // nothing unanswered
	CHECK(heard(""));
	finish(app);

	app = app_new("closed"); // before its thread's first line
	atl_watch_over(&app->app);
	app->app.ended_sent = true;
	atl_watch_start(&app->app);
	tick(START_TICKS + 1);
	CHECK(heard(""));
}

static void test_input(void)
{
	struct test_app *app = started("a");
	post(app);
	tick(INPUT_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a input\n"));
	int limit;
	CHECK(atl_watch_asked(&app->app, &limit) == ATL_HANG_INPUT && limit == 1000);
	tick(INPUT_TICKS + 1); // asked once
	CHECK(heard(""));
	answer(app);
	tick(1);
	CHECK(heard("answered a\n"));
	tick(INPUT_TICKS + 1);
	CHECK(heard(""));

	post(app); // a click handler hangs: in a message, before the answer's
	run_post();
	tick(INPUT_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a input\n"));
	run_message(app);
	tick(1);
	CHECK(heard("answered a\n"));

	for (int i = 0; i < 4; i++) // a queue of slow ones: none is answered before the last one has run
		post(app);
	for (int i = 0; i < 4; i++) {
		tick(INPUT_TICKS - 1);
		run_post();
	}
	for (int i = 0; i < 4; i++) {
		tick(INPUT_TICKS - 1);
		run_message(app);
	}
	tick(INPUT_TICKS + 1);
	CHECK(heard(""));

	post(app);
	app->throws = true; // no message was sent
	run_post();
	app->throws = false;
	tick(INPUT_TICKS + 1);
	CHECK(heard(""));

	app->refuses = true;
	CHECK(!atl_input_post(&app->app, input, NULL));
	CHECK(!atl_input_post(NULL, input, NULL));
	app->refuses = false;
	tick(INPUT_TICKS + 1);
	CHECK(heard(""));

	post(app);
	app->ended = true; // in the input's function
	run_post();
	CHECK(!app->messages);
	app->ended = false;
	finish(app);
}

static void test_wait(void)
{
	struct test_app *app = started("a");
	post(app);
	tick(2);
	atl_app_wait(&app->app); // no question: nothing
	tick(2);
	CHECK(heard("hung a input\n"));
	atl_app_wait(&app->app);
	tick(INPUT_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a input\n"));
	atl_app_wait(&app->app);
	answer(app);
	tick(1);
	CHECK(heard("")); // the question was over already
	finish(app);
}

static void test_screen(void)
{
	struct test_app *app = started("a");
	struct atl_app *a = &app->app;
	post(app);
	tick(INPUT_TICKS);
	CHECK(heard("hung a input\n"));
	atl_watch_shown(a, false);
	tick(1);
	CHECK(heard("answered a\n"));
	tick(INPUT_TICKS + 1);
	CHECK(heard(""));
	atl_watch_shown(a, true);
	tick(INPUT_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a input\n"));

	atl_watch_left(a, true); // the app's own move
	tick(INPUT_TICKS + 1);
	CHECK(heard("answered a\n"));
	atl_watch_shown(a, true); // the host's call counts from then on, before its move has run
	tick(INPUT_TICKS);
	CHECK(heard("hung a input\n"));
	atl_watch_shown(a, false);
	atl_watch_shown(a, true); // Home and Front before the app's move runs
	atl_watch_left(a, true);
	tick(INPUT_TICKS + 1);
	CHECK(heard("answered a\n"));
	atl_watch_left(a, false);
	tick(INPUT_TICKS);
	CHECK(heard("hung a input\n"));

	atl_app_on_screen(a, false);
	tick(INPUT_TICKS + 1);
	CHECK(heard("answered a\n"));
	atl_app_on_screen(a, true);
	tick(INPUT_TICKS - 1);
	atl_app_on_screen(a, true); // no change: the age stays
	tick(1);
	CHECK(heard("hung a input\n"));
	finish(app);

	app = app_new("back"); // started in the back
	atl_watch_shown(&app->app, false);
	atl_watch_start(&app->app);
	tick(START_TICKS + 1);
	CHECK(heard(""));
	atl_watch_shown(&app->app, true);
	tick(START_TICKS);
	CHECK(heard("hung back start\n"));
	finish(app);
}

static void test_person(void)
{
	struct test_app *app = started("a");
	post(app);
	tick(INPUT_TICKS - 1);
	atl_watch_person(&app->app, true);
	tick(INPUT_TICKS * 3);
	CHECK(heard(""));
	atl_watch_person(&app->app, false);
	tick(INPUT_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a input\n"));
	atl_watch_person(&app->app, true); // it went on, up to the prompt
	tick(INPUT_TICKS * 3);
	CHECK(heard("answered a\n"));
	finish(app);
}

/* The clipboard's read, which waits for a person; the rest of what its natives call isn't used. */

bool atl_system_clipboard_read(struct system_clip *out)
{
	called("atl_system_clipboard_read");
	tick(INPUT_TICKS * 3);
	return false;
}

uint64_t atl_system_clipboard_count(void) { abort(); }
void atl_system_clipboard_kinds(bool *text, bool *html, bool *uri) { abort(); }
uint64_t atl_system_clipboard_write(const struct system_clip *clip) { abort(); }
void atl_test_system_set_clipboard(bool test) { abort(); }
void atl_test_system_host_copy(const struct system_clip *clip) { abort(); }
bool atl_test_system_host_item(struct system_clip *out) { abort(); }
void atl_upcall_clipboard_changed(void) { abort(); }
void clipboard_service_watch(struct atl_app *app, bool watch) { abort(); }
void exit_on_exception(JNIEnv *env) { abort(); }
char *jstring_to_utf8(JNIEnv *env, jstring string) { abort(); }
jstring utf8_to_jstring(JNIEnv *env, const char *text) { abort(); }

static void test_clipboard(void)
{
	struct test_app *app = started("a");
	post(app);
	current = &app->app;
	CHECK(!Java_android_atl_ATLClipboard_nativeRead(&fake_env, NULL));
	current = NULL;
	CHECK(heard(""));
	tick(INPUT_TICKS);
	CHECK(heard("hung a input\n"));
	Java_android_atl_ATLClipboard_nativeRead(&fake_env, NULL); // on another thread
	CHECK(heard(""));
	finish(app);
}

static void test_end(void)
{
	struct test_app *app = started("a");
	post(app);
	post(app);
	tick(INPUT_TICKS);
	CHECK(heard("hung a input\n"));
	atl_watch_over(&app->app);
	int limit;
	CHECK(atl_watch_asked(&app->app, &limit) == ATL_HANG_NONE);
	post(app);
	tick(INPUT_TICKS + 1);
	CHECK(heard(""));
	n_posts = 0;
	app->app.ended_sent = true;

	app = started("b");
	post(app);
	tick(INPUT_TICKS - 1);
	app->ended = true; // just now: the watch hasn't heard of it
	tick(1);
	CHECK(heard(""));
	finish(app);
}

static void test_late(void)
{
	struct test_app *app = started("a");
	post(app);
	tick(INPUT_TICKS - 1);
	atl_watch_tick(60000); // the process was stopped
	CHECK(heard(""));
	tick(INPUT_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a input\n"));
	atl_app_wait(&app->app);

	hold_vm(); // the same with a question to the VM open
	tick(3);
	atl_watch_tick(60000);
	tick(1);
	CHECK(heard(""));
	release_vm();
	finish(app);
}

static void test_vm(void)
{
	struct test_app *app = started("a"), *other = app_new("b"), *back = started("c");
	atl_watch_start(&other->app);
	atl_watch_shown(&other->app, false);
	atl_watch_shown(&back->app, false);
	hold_vm();
	post(app);
	tick(INPUT_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("report 1\nstuck a\n"));
	CHECK(!strcmp(report_apps, "b: starting, in the back\nc: running, in the back\na: running, on screen\n"));
	CHECK(strstr(report_threads, "atl-pulse"));
	CHECK(!strncmp(report_summary, "the VM hasn't answered for ", 27));
	tick(INPUT_TICKS + 1);
	CHECK(heard("")); // no app is to blame
	release_vm();
	tick(1);
	CHECK(heard("vm answered a\n"));
	FILE *report = fopen(report_path, "r");
	char line[128] = "";
	while (fgets(line, sizeof(line), report))
		;
	fclose(report);
	CHECK(!strncmp(line, "The VM answered again after ", 28));
	tick(INPUT_TICKS - 1);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("hung a input\n"));

	hold_vm(); // while the app's window is open
	tick(2);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("report 1\nstuck a\n"));
	CHECK(strstr(report_apps, "a: running, on screen, hung\n"));
	atl_watch_over(&app->app); // its Close
	app->ended = true;
	tick(1);
	release_vm();
	tick(1);
	CHECK(heard("vm answered a\n"));
	n_posts = 0;

	atl_watch_shown(&back->app, true);
	post(back);
	tick(INPUT_TICKS - 2);
	hold_vm(); // late: the decision waits until the VM has had half the limit
	tick(2);
	CHECK(heard(""));
	tick(1);
	CHECK(heard("report 1\nstuck c\n"));
	release_vm();
	tick(1);
	CHECK(heard("vm answered c\n"));
	finish(back);
	finish(other);
}

// how often the thread of that name gave up the processor
static long switches(const char *wanted)
{
	long n = -1;
	DIR *threads = opendir("/proc/self/task");
	for (struct dirent *thread; (thread = readdir(threads));) {
		char path[300], line[128], name[32] = "";
		long found = 0;
		snprintf(path, sizeof(path), "/proc/self/task/%s/status", thread->d_name);
		FILE *status = thread->d_name[0] == '.' ? NULL : fopen(path, "r");
		while (status && fgets(line, sizeof(line), status)) {
			sscanf(line, "Name: %31s", name);
			sscanf(line, "voluntary_ctxt_switches: %ld", &found);
		}
		if (status)
			fclose(status);
		if (!strcmp(name, wanted))
			n = found;
	}
	closedir(threads);
	return n;
}

static void test_thread(void)
{
	CHECK(!atl_watch_vm_init());
	struct test_app *app = started("a");
	usleep(300000);
	long before = switches("atl-watchdog");
	usleep(2000000);
	CHECK(before >= 0 && switches("atl-watchdog") == before); // nothing to count: no wake
	int64_t start = atl_uptime_ms();
	post(app);
	while (!*events && atl_uptime_ms() - start < 10000)
		usleep(5000);
	int64_t ms = atl_uptime_ms() - start;
	CHECK(ms >= 700); // the first look may be early by one tick
	CHECK(heard("hung a input\n"));
	CHECK(switches("atl-watchdog") > before);
	answer(app);
	usleep(700000);
	CHECK(heard("answered a\n"));
}

static void test_traced(void)
{
	without_thread = true;
	CHECK(!atl_watch_traced());
	CHECK(!ptrace(PTRACE_TRACEME, 0, NULL, NULL));
	CHECK(atl_watch_traced());
	struct test_app *app = started("a");
	post(app);
	tick(INPUT_TICKS * 3);
	CHECK(heard(""));
}

static void in_child(void (*test)(void))
{
	fflush(stdout);
	pid_t child = fork();
	if (!child) {
		test();
		fflush(stdout);
		_exit(failures != 0);
	}
	int status;
	waitpid(child, &status, 0);
	CHECK(WIFEXITED(status) && !WEXITSTATUS(status));
}

int main(void)
{
	alarm(120);
	setenv("ATL_WATCH_LIMITS", LIMITS, 1);
	fake_vm = &invoke;
	close(mkstemp(report_path));
	in_child(test_thread);
	in_child(test_traced);

	without_thread = true;
	test_start(); // while there is no VM
	CHECK(!atl_watch_vm_init());
	test_start();
	test_input();
	test_wait();
	test_screen();
	test_person();
	test_clipboard();
	test_end();
	test_late();
	test_vm();
	CHECK(inputs_run > 0);
	unlink(report_path);
	printf("%s\n", failures ? "FAILED" : "OK");
	return failures != 0;
}
