/* SPDX-License-Identifier: MIT */
/* The end of a run (app_end.c) on a fake VM, built for several apps in the process and for one: who
 * ends an app, what comes of its threads, services and loop and in which order, the report and its
 * texts, the failures of no app. */

#define _GNU_SOURCE
#include <jni.h>
#include <errno.h>
#include <pthread.h>
#include <setjmp.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include <art_embedder.h>

#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/shared/app.h"
#include "src/shared/app_end.h"
#include "src/shared/device_delivery.h"
#include "src/shared/failure_exception.h"
#include "src/shared/input.h"
#include "src/shared/media_focus.h"
#include "src/shared/media_player_service.h"
#include "src/shared/media_service.h"
#include "src/slots/host.h"
#include "src/slots/loop.h"
#include "src/slots/media.h"
#include "src/slots/ui.h"

static atomic_int failures;

static void check_at(int line, bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: line %d: %s\n", line, what);
	}
}
#define RACES 1000
#define CHECK(condition) check_at(__LINE__, condition, #condition)

/* An app is there for the process's life, and the tests keep the rest too: a leak is the module's. */
static void *keep(void *made)
{
	__attribute__((used)) static void *_Atomic kept[8192];
	static atomic_int n;
	return kept[n++] = made;
}

/* What happened, a line each. */
static pthread_mutex_t events_lock = PTHREAD_MUTEX_INITIALIZER;
static char events[16384];

static void event(const char *format, ...)
{
	char line[512];
	va_list args;
	va_start(args, format);
	vsnprintf(line, sizeof(line), format, args);
	va_end(args);
	pthread_mutex_lock(&events_lock);
	snprintf(events + strlen(events), sizeof(events) - strlen(events), "%s\n", line);
	pthread_mutex_unlock(&events_lock);
}

static int count(const char *line)
{
	char wanted[512];
	snprintf(wanted, sizeof(wanted), "%s\n", line);
	int n = 0;
	pthread_mutex_lock(&events_lock);
	for (const char *at = events; (at = strstr(at, wanted)); at += strlen(wanted))
		n += at == events || at[-1] == '\n';
	pthread_mutex_unlock(&events_lock);
	return n;
}

static bool within(const char *line, int ms)
{
	for (int waited = 0; waited < ms; waited += 5) {
		if (count(line))
			return true;
		usleep(5000);
	}
	return count(line);
}

static bool before(const char *first, const char *second)
{
	char a[512], b[512];
	snprintf(a, sizeof(a), "%s\n", first);
	snprintf(b, sizeof(b), "%s\n", second);
	pthread_mutex_lock(&events_lock);
	const char *at_a = strstr(events, a), *at_b = strstr(events, b);
	pthread_mutex_unlock(&events_lock);
	return at_a && at_b && at_a < at_b;
}

static void forget(void)
{
	pthread_mutex_lock(&events_lock);
	*events = '\0';
	pthread_mutex_unlock(&events_lock);
}

#if ATL_ONE_PROCESS
/* What the module printed. */
static int log_fd;

static void take_log(void)
{
	char name[] = "/tmp/app_end_test.XXXXXX";
	log_fd = mkstemp(name);
	unlink(name);
	dup2(log_fd, STDERR_FILENO);
}

static bool logged(const char *text)
{
	static char log[1 << 20];
	ssize_t n = pread(log_fd, log, sizeof(log) - 1, 0);
	log[n < 0 ? 0 : n] = '\0';
	return strstr(log, text);
}

static void print_log(void)
{
	logged("");
	char part[4096];
	ssize_t n;
	for (off_t at = 0; (n = pread(log_fd, part, sizeof(part), at)) > 0; at += n)
		fwrite(part, 1, n, stdout);
}
#endif

/* The calling thread as the VM and ART see it. */
static __thread struct atl_app *current;
static __thread bool stopping;
static __thread jthrowable pending;
static __thread bool no_jni; // the caller promises to call neither the VM nor the host
static __thread sigjmp_buf *stopped; // where art_stop_current_thread goes; NULL: it returns

struct object { // an exception
	char kind;   // 'e', or 'd' for a ThreadDeath
	char *message;
};

static void jni(void)
{
	CHECK(!no_jni);
}

/* The blocks: a named place waits while it is closed. */
static pthread_cond_t gate_changed = PTHREAD_COND_INITIALIZER;
static pthread_mutex_t gate_lock = PTHREAD_MUTEX_INITIALIZER;
static const char *gate;

static void pass(const char *place)
{
	pthread_mutex_lock(&gate_lock);
	while (gate && !strcmp(gate, place))
		pthread_cond_wait(&gate_changed, &gate_lock);
	pthread_mutex_unlock(&gate_lock);
}

static void set_gate(const char *place)
{
	pthread_mutex_lock(&gate_lock);
	gate = place;
	pthread_cond_broadcast(&gate_changed);
	pthread_mutex_unlock(&gate_lock);
}

/* The fake environment. A class, a member and a string are the C strings of their names. */

static jclass find_class(JNIEnv *env, const char *name) { return (jclass)strdup(name); }
static void no_ref(JNIEnv *env, jobject object) {}
static _Atomic(const char *) counted_ref; // an app's record
static atomic_int refs;                   // to it, that app_end.c made
static jobject new_ref(JNIEnv *env, jobject object)
{
	refs += object && object == (jobject)counted_ref;
	return object;
}
static void delete_ref(JNIEnv *env, jobject object) { refs -= object && object == (jobject)counted_ref; }
static jmethodID method_id(JNIEnv *env, jclass class, const char *name, const char *sig)
{
	char *id;
	if (asprintf(&id, "%s.%s", (char *)class, name) < 0)
		abort();
	return (jmethodID)id;
}
static jfieldID field_id(JNIEnv *env, jclass class, const char *name, const char *sig) { return (jfieldID)method_id(env, class, name, sig); }
static jobject static_field(JNIEnv *env, jclass class, jfieldID field) { return (jobject)"main group"; }
static jboolean exception_check(JNIEnv *env) { return pending != NULL; }
static jthrowable exception_occurred(JNIEnv *env) { return pending; }
static void exception_clear(JNIEnv *env) { pending = NULL; }
static void exception_describe(JNIEnv *env) {}
static jboolean is_instance_of(JNIEnv *env, jobject object, jclass class)
{
	return strstr((char *)class, "ThreadDeath") && ((struct object *)object)->kind == 'd';
}

static const char *java_throws; // the call of the app's end that throws

static void java_call(const char *name)
{
	jni();
	CHECK(!pending);
	pass("java");
	pass(name);
	event("java %s", name);
	if (java_throws && !strcmp(java_throws, name))
		pending = (jthrowable)&(struct object){'e', "java"};
}

static jobject call_static_object(JNIEnv *env, jclass class, jmethodID method, ...)
{
	jni();
	if (strstr((char *)class, "ATLFailures")) {
		event("java threads");
		pass("threads");
		return (jobject)"main (RUNNABLE)\n\tat hangs\n";
	}
	return (jobject)"a thread";
}

static void call_static_void(JNIEnv *env, jclass class, jmethodID method, ...)
{
	java_call(strrchr((char *)class, '/') + 1);
}

static jobject call_object(JNIEnv *env, jobject object, jmethodID method, ...)
{
	jni();
	return (jobject)"thread name";
}

static __thread jobject in_run; // the group that "atl-exit-hooks" was attached to

static struct {
	void (*handle)(JNIEnv *env, jthrowable exception);
} handler; // of the app; NULL: the built-in one, which calls the hook

static struct art_app_hooks hooks;

static void call_void(JNIEnv *env, jobject object, jmethodID method, ...)
{
	if (strstr((char *)method, "ATLLoadedApp")) {
		CHECK(object);
		java_call(strrchr((char *)method, '.') + 1);
		return;
	}
	jni();
	if (strstr((char *)method, "runShutdownHooks")) {
		CHECK(in_run);
		java_call("runShutdownHooks");
		return;
	}
	CHECK(strstr((char *)method, "dispatchUncaughtException"));
	va_list args;
	va_start(args, method);
	jthrowable exception = va_arg(args, jthrowable);
	va_end(args);
	event("dispatch %s", ((struct object *)exception)->message);
	if (handler.handle) {
		handler.handle(env, exception);
		return;
	}
	hooks.failed(env, ART_APP_UNCAUGHT, object, exception);
	stopping |= ATL_ONE_PROCESS && current; // T8's
}

static const struct JNINativeInterface_ env_functions = {
	.FindClass = find_class,
	.NewGlobalRef = new_ref,
	.DeleteGlobalRef = delete_ref,
	.DeleteLocalRef = no_ref,
	.GetMethodID = method_id,
	.GetStaticMethodID = method_id,
	.GetFieldID = field_id,
	.GetStaticFieldID = field_id,
	.GetStaticObjectField = static_field,
	.ExceptionCheck = exception_check,
	.ExceptionOccurred = exception_occurred,
	.ExceptionClear = exception_clear,
	.ExceptionDescribe = exception_describe,
	.IsInstanceOf = is_instance_of,
	.CallStaticObjectMethod = call_static_object,
	.CallStaticVoidMethod = call_static_void,
	.CallObjectMethod = call_object,
	.CallVoidMethod = call_void,
};
static JNIEnv fake_env = &env_functions;

static atomic_bool refuse_attaches;
static atomic_int refused;
static atomic_int attached;

static jint attach_as_daemon(JavaVM *vm, void **env, void *data)
{
	JavaVMAttachArgs *args = data;
	bool hooks_thread = !strcmp(args->name, "atl-exit-hooks");
	CHECK(hooks_thread ? args->group && args->group != atl_no_app_group : args->group == atl_no_app_group);
	in_run = hooks_thread ? args->group : NULL;
	pass(args->name);
	if (refuse_attaches) {
		refused++;
		return JNI_ERR;
	}
	attached++;
	*env = &fake_env;
	return JNI_OK;
}

static jint detach(JavaVM *vm)
{
	attached--;
	return JNI_OK;
}

static const struct JNIInvokeInterface_ vm_functions = {.AttachCurrentThreadAsDaemon = attach_as_daemon, .DetachCurrentThread = detach};
static JavaVM fake_vm = &vm_functions;
JavaVM *jvm = &fake_vm;

/* What the module calls. */

JNIEnv *get_jni_env(void) { return &fake_env; }
char *jstring_to_utf8(JNIEnv *env, jstring string) { return strdup((char *)string); }

bool clear_app_exception(JNIEnv *env)
{
	if (!pending)
		return false;
	event("cleared");
	pending = NULL;
	return true;
}

static atomic_llong clock_skew;

int64_t atl_uptime_ms(void)
{
	struct timespec now;
	clock_gettime(CLOCK_MONOTONIC, &now);
	return now.tv_sec * 1000 + now.tv_nsec / 1000000 + clock_skew;
}

struct atl_app *atl_app_current(void) { return current; }

static struct atl_app *only;
struct atl_app *atl_app_only(void) { return only; }

void art_set_app_hooks(const struct art_app_hooks *set) { hooks = *set; }

static art_failure_hook failure_hook;
bool art_set_failure_hook(art_failure_hook hook)
{
	failure_hook = hook;
	return true;
}

bool art_thread_is_stopping(void) { return stopping; }

bool art_stop_app(JNIEnv *env, jobject group)
{
	jni();
	event("stop %s", (char *)group);
	return true;
}

static atomic_int threads_left; // of every ended app

size_t art_app_threads(JNIEnv *env, const void *tag, void (*visit)(const char *name, void *data), void *data)
{
	jni();
	int n = threads_left;
	for (int i = 0; visit && i < n; i++)
		visit("worker", data);
	return n;
}

bool art_stop_current_thread(void)
{
	CHECK(!no_jni);
	stopping = true;
	if (stopped)
		siglongjmp(*stopped, 1);
	return true;
}

static atomic_int describe_ms;
struct atl_failed_exception atl_failure_describe(JNIEnv *env, jthrowable exception)
{
	const char *message = ((struct object *)exception)->message;
	CHECK(!pending);
	event("describe %s", message);
	usleep(describe_ms * 1000);
	pass("describe");
	char *details;
	if (asprintf(&details, "%s\n\tat %s.run\n", message, message) < 0)
		abort();
	return (struct atl_failed_exception){.code = ATL_FAILURE_NO_NATIVE_CODE, .summary = strdup(message), .details = details};
}

void ui_window_close(struct ui_window *window) { event("close %s", (char *)window); }
void ui_window_detach(struct ui_window *window) { event("detach %s", (char *)window); }

static bool report_fails;
static char last_details[256], last_threads[256];

bool atl_failure_report(const struct atl_failure *failure, char *path, size_t size)
{
	event("report %d %s %s %s", failure->code, failure->package ?: "-", failure->thread ?: "-", failure->summary ?: "-");
	snprintf(last_details, sizeof(last_details), "%s", failure->details ?: "-");
	snprintf(last_threads, sizeof(last_threads), "%s", failure->threads ?: "-");
	snprintf(path, size, "a path");
	return !report_fails;
}

void atl_app_services_end(struct atl_app *app)
{
	pass(app->package);
	event("services %s", app->package);
}

void atl_device_delivery_end(struct atl_app *app) { event("delivery %s", app->package); }
static atomic_bool delivery_attaches; // a delivery thread that ART doesn't count yet
bool atl_device_delivery_over(struct atl_app *app) { return !delivery_attaches; }
void atl_app_release(JNIEnv *env, struct atl_app *app)
{
	jni();
	event("release %s", app->package);
	app->record = app->group = NULL;
}
// lock is of the kind that knows its owner
static bool holds(pthread_mutex_t *lock)
{
	if (pthread_mutex_lock(lock) == EDEADLK)
		return true;
	pthread_mutex_unlock(lock);
	return false;
}

#if ATL_ONE_PROCESS
/* watchdog.c's */
static enum atl_hang asked;
enum atl_hang atl_watch_asked(struct atl_app *app, int *limit_ms)
{
	*limit_ms = 1500;
	return asked;
}
static atomic_int watches_over;
void atl_watch_person(struct atl_app *app, bool waits)
{
	CHECK(!holds(&app->end_lock));
	event("person %s %d", app->package, waits);
}
void atl_watch_over(struct atl_app *app)
{
	CHECK(!holds(&app->end_lock));
	watches_over++;
}
#endif

static pthread_mutex_t loop_lock = PTHREAD_MUTEX_INITIALIZER;
static bool loop_quit, loop_drops; // of the app that the test frees nodes of; drops: takes posts and quits before it runs them
/* A main loop as cfrunloop's and poll's: its thread takes all posts at once and runs them to the end, also after a quit,
 * which refuses the later ones and drops those not taken. */
#define BATCH 8
static bool batches;
static struct batch {
	struct {
		void (*fn)(void *data);
		void *data;
	} posts[BATCH];
	int n;
} waiting;

static bool batch_add(void (*fn)(void *data), void *data)
{
	pthread_mutex_lock(&loop_lock);
	bool taken = !loop_quit;
	if (taken) {
		waiting.posts[waiting.n].fn = fn;
		waiting.posts[waiting.n++].data = data;
	}
	pthread_mutex_unlock(&loop_lock);
	return taken;
}

#if ATL_ONE_PROCESS
static void batch_run(void)
{
	pthread_mutex_lock(&loop_lock);
	struct batch taken = waiting;
	waiting.n = 0;
	pthread_mutex_unlock(&loop_lock);
	for (int i = 0; i < taken.n; i++)
		taken.posts[i].fn(taken.posts[i].data);
}
#endif

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	if (batches)
		return batch_add(fn, data);
	pthread_mutex_lock(&loop_lock);
	bool takes = loop && !loop_quit;
	if (takes && !loop_drops)
		fn(data);
	pthread_mutex_unlock(&loop_lock);
	return takes;
}

void host_app_end(struct atl_app *app)
{
	CHECK(!no_jni && !holds(&app->insets_lock));
	pthread_mutex_lock(&loop_lock);
	loop_quit = true;
	pthread_mutex_unlock(&loop_lock);
	event("quit %s", app->package);
}
static void check_host_call(struct atl_app *app)
{
	CHECK(!no_jni && !holds(&app->insets_lock) && !holds(&app->end_lock));
}

static const char *known_as(const struct atl_app *app) { return app->package ?: app->host_name; }

void ui_app_ending(struct atl_app *app)
{
	check_host_call(app);
	char line[128];
	snprintf(line, sizeof(line), "ending %s", known_as(app));
	CHECK(ATL_ONE_PROCESS && !count(line));
}
void host_app_ending(struct atl_app *app)
{
	check_host_call(app);
	event("ending %s", known_as(app));
}
void host_app_failed(struct atl_app *app, const struct atl_failure *failure, const char *report)
{
	check_host_call(app);
	event("window %s %s", failure->summary ?: "-", report ?: "-");
}
void host_app_ended(struct atl_app *app, const struct atl_failure *failure, const char *report, int status)
{
	check_host_call(app);
	event("ended %s %s %s %d", known_as(app), failure ? failure->summary ?: "?" : "-", report ?: "-", status);
}
void host_failed_outside(const char *report) { event("outside told %s", report ?: "-"); }

/* android_atl_ATLAudioFocus.c's. */
void media_focus_app_end(struct atl_app *app) {}
void media_focus_join(struct atl_app *app) {}
int *media_focus_take(int *n) { return NULL; }
void media_service_app_duck(struct atl_app *app, float factor) {}
void media_player_service_app_duck(struct atl_app *app) {}
void media_session_set(enum media_session_policy policy, bool recording) {}
enum media_session_take media_session_try(enum media_session_policy policy, bool recording) { return 0; }

static struct atl_app *new_app(const char *name)
{
	struct atl_app *app = keep(calloc(1, sizeof(*app)));
	pthread_mutexattr_t knows_owner;
	pthread_mutexattr_init(&knows_owner);
	pthread_mutexattr_settype(&knows_owner, PTHREAD_MUTEX_ERRORCHECK);
	pthread_mutex_init(&app->insets_lock, &knows_owner);
	pthread_mutex_init(&app->end_lock, &knows_owner);
	pthread_mutex_init(&app->free_lock, &knows_owner);
	app->unfreed_tail = &app->unfreed;
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&app->end_changed, &attr);
	app->record = (jobject)name;
	app->group = (jobject)name;
	app->package = (char *)name;
	app->label = "label";
	app->window = (struct ui_window *)name;
	app->main_over = true; // but for the tests of it
	app->loop = (struct loop_main *)1;
	app->running = true;
	forget();
	return app;
}

static jthrowable exception_of(char kind, const char *message)
{
	struct object *object = keep(calloc(1, sizeof(*object)));
	*object = (struct object){kind, (char *)message};
	return (jthrowable)object;
}

/* A thread of app that does something; joined at once unless it blocks. */
struct act {
	struct atl_app *app;
	void (*run)(struct atl_app *app);
	pthread_t thread;
	bool stopped; // at its end
};

static void *run_act(void *data)
{
	struct act *act = data;
	current = act->app;
	sigjmp_buf back;
	stopped = &back;
	if (!sigsetjmp(back, 0))
		act->run(act->app);
	act->stopped = stopping;
	return NULL;
}

static struct act *start(struct atl_app *app, void (*run)(struct atl_app *app))
{
	struct act *act = keep(calloc(1, sizeof(*act)));
	*act = (struct act){.app = app, .run = run};
	pthread_create(&act->thread, NULL, run_act, act);
	return act;
}

static bool join(struct act *act)
{
	pthread_join(act->thread, NULL);
	return act->stopped;
}

static void throws(struct atl_app *app)
{
	pending = exception_of('e', "boom");
	exit_on_exception(&fake_env);
	CHECK(!pending);
}

static int ended; // exit statuses, of the wrapped _exit

void __wrap__exit(int status)
{
	event("exit %d", status);
	ended++;
	pthread_exit(NULL);
}

#if ATL_ONE_PROCESS

static void finish(struct atl_app *app) { atl_app_end(app, ATL_END_FINISHED, 0); }

static bool is_over_within(struct atl_app *app, int ms)
{
	bool done = false;
	for (int waited = 0; !done && waited < ms; waited += 5) {
		usleep(5000);
		done = app->ended_sent && app->end_done;
	}
	usleep(5000); // what would come after it
	pthread_mutex_lock(&app->insets_lock);
	CHECK(app->loop_over && !app->running);
	pthread_mutex_unlock(&app->insets_lock);
	return done;
}

static bool is_over(struct atl_app *app) { return is_over_within(app, 6000); }

static int count_from(const char *start) // lines that begin with it
{
	int n = 0;
	pthread_mutex_lock(&events_lock);
	for (const char *at = events; (at = strstr(at, start)); at += strlen(start))
		n += at == events || at[-1] == '\n';
	pthread_mutex_unlock(&events_lock);
	return n;
}

// ART's hook makes no JNI call and takes no lock that others hold for long
static void art_fails(struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	no_jni = true;
	char thread[] = "worker", summary[] = "bad call", details[] = "bad call\n  at a.b(c)\n";
	failure_hook(ART_FAILURE_JNI, app, thread, summary, details);
	memset(summary, 'x', sizeof(summary) - 1); // it copied them
	no_jni = false;
	pthread_mutex_unlock(&app->insets_lock);
}

static void test_finish(void)
{
	struct atl_app *app = new_app("finish");
	CHECK(!atl_app_has_ended(app));
	set_gate("finish"); // its services
	struct act *first = start(app, finish);
	CHECK(!join(first)); // the first caller goes on, the end still runs
	CHECK(atl_app_has_ended(app) && within("quit finish", 2000) && !count_from("ended"));
	CHECK(join(start(app, finish))); // a later one on a thread of the app is stopped
	atl_app_end(app, ATL_END_CLOSED, 3); // on this thread of no app
	CHECK(!stopping && app->end_status == 0 && app->outcome == ATL_END_FINISHED + 1);
	set_gate(NULL);
	CHECK(is_over(app));
	static const char *const in_order[] = {"ending finish", "stop finish", "quit finish", "java atlCloseServices", "java AudioTrack", "java MediaCodec", "java Ringtone",
	                                       "java SoundPool", "java ATLMediaSource", "java ATLAudioFocus", "java ATLShell", "java atlQuitMainQueue", "ended finish - - 0", "java atlLetGo", "release finish", "java ATLFailures"};
	for (size_t i = 0; i < sizeof(in_order) / sizeof(*in_order); i++)
		CHECK(count(in_order[i]) == 1 && (!i || before(in_order[i - 1], in_order[i])));
	CHECK(before("stop finish", "services finish") && before("services finish", "delivery finish") && before("delivery finish", "java atlLetGo"));
	CHECK(!count_from("report") && !count_from("window") && !count_from("detach"));
}

static void test_failure(void)
{
	struct atl_app *app = new_app("fails");
	set_gate("describe");
	struct act *failing = start(app, throws);
	CHECK(within("describe boom", 2000));
	CHECK(atl_app_has_ended(app) && app->end_status == 10); // recorded before the texts
	CHECK(join(start(app, throws))); // another one, meanwhile
	CHECK(join(start(app, finish)));
	CHECK(count("dispatch boom") == 1); // the handler ran for the first one only
	set_gate(NULL);
	CHECK(join(failing) && is_over(app));
	CHECK(before("report 8 fails thread name boom", "stop fails") && count("report 8 fails thread name boom") == 1);
	CHECK(before("quit fails", "java AudioTrack") && !strcmp(last_details, "boom\n\tat boom.run\n"));
	CHECK(before("ending fails", "describe boom") && before("report 8 fails thread name boom", "window boom a path"));
	CHECK(before("window boom a path", "stop fails") && count("window boom a path") == 1 && count("ended fails boom a path 10") == 1);
	CHECK(count("ending fails") == 1 && count_from("ended") == 1 && !count("java runShutdownHooks"));
}

// what ART does on the thread that exits
static void exits_as(int status, bool run_hooks, jthrowable handled, bool may_wait)
{
	hooks.exit(&fake_env, status, run_hooks, handled, may_wait);
	event("exit %d returned", status);
	stopping = true;
}
static void exits(struct atl_app *app) { exits_as(3, true, NULL, true); }
static void exits_later(struct atl_app *app) { exits_as(4, true, NULL, true); }
static void exits_locked(struct atl_app *app) { exits_as(5, true, NULL, false); }
static void halts(struct atl_app *app) { exits_as(6, false, NULL, true); }
static void handled_exits(struct atl_app *app) { exits_as(7, true, exception_of('e', "boom"), true); }
static void handled_halts(struct atl_app *app) { exits_as(8, false, exception_of('e', "boom"), true); }
static void handled_exits_locked(struct atl_app *app) { exits_as(9, true, exception_of('e', "boom"), false); }

static void test_exit(void)
{
	struct atl_app *app = new_app("exits"), *other = new_app("other");
	set_gate("runShutdownHooks");
	struct act *first = start(app, exits);
	CHECK(within("ending exits", 1000));
	usleep(50000);
	CHECK(!count("exit 3 returned") && !count_from("stop"));
	CHECK(join(start(app, exits_later)) && count("exit 4 returned") == 1 && logged("another exit of exits, after its end"));
	CHECK(join(start(app, throws)) && logged("another failure of exits, after its end"));
	finish(other);
	CHECK(is_over(other) && !count("stop exits"));
	set_gate(NULL);
	CHECK(join(first) && is_over(app));
	CHECK(before("ending exits", "java runShutdownHooks") && before("java runShutdownHooks", "stop exits"));
	CHECK(count("ended exits - - 3") == 1 && !count_from("report") && !count_from("dispatch") && count("java runShutdownHooks") == 1);
	CHECK(!logged("an exit hook hangs"));

	app = new_app("locked"); // others may need what the caller holds
	set_gate("runShutdownHooks");
	CHECK(join(start(app, exits_locked)));
	CHECK(!count("stop locked"));
	CHECK(within("stop locked", 900) && logged("the end of locked: an exit hook hangs"));
	CHECK(within("ended locked - - 5", GONE_MS + 500)); // the hook's thread is one of its own, left over
	set_gate(NULL);
	CHECK(is_over(app));

	app = new_app("halts");
	CHECK(join(start(app, halts)) && is_over(app));
	CHECK(count("ended halts - - 6") == 1 && !count("java runShutdownHooks"));

	java_throws = "runShutdownHooks";
	app = new_app("bad hook");
	CHECK(join(start(app, exits)) && is_over(app) && count("cleared") == 1 && count("ended bad hook - - 3") == 1);
	java_throws = NULL;
}

static void test_own_handler_exits(void)
{
	struct atl_app *app = new_app("handles");
	CHECK(join(start(app, handled_exits)) && is_over(app));
	CHECK(count("report 2 handles thread name boom") == 1 && before("describe boom", "java runShutdownHooks"));
	CHECK(before("window boom a path", "stop handles") && before("java runShutdownHooks", "stop handles") && count("ended handles boom a path 7") == 1);

	app = new_app("handled");
	CHECK(join(start(app, handled_halts)) && is_over(app));
	CHECK(count("report 2 handled thread name boom") == 1 && !count("java runShutdownHooks") && count("ended handled boom a path 8") == 1);

	app = new_app("hangs");
	set_gate("describe"); // on a thread of its own: the caller may hold what others need
	CHECK(join(start(app, handled_exits_locked)) && !count_from("report"));
	CHECK(within("report 2 hangs thread name -", 2500) && within("stop hangs", 200));
	CHECK(logged("the end of hangs: the exception's texts hang, its exit hooks don't run"));
	CHECK(within("ended hangs ? a path 9", GONE_MS + 500));
	set_gate(NULL);
	CHECK(is_over(app));
}

static void test_exit_without_a_thread(void)
{
	struct atl_app *app = new_app("bare");
	set_gate("atl-exit-hooks");
	struct act *first = start(app, exits);
	CHECK(within("ending bare", 500));
	refuse_attaches = true;
	set_gate(NULL);
	CHECK(join(first) && within("ended bare - - 3", 1000) && !count("java runShutdownHooks"));
	CHECK(logged("no thread for the exit hooks of bare"));
	refuse_attaches = false;
	CHECK(is_over(app));
}

static void test_failure_after_finish(void)
{
	struct atl_app *app = new_app("finished");
	set_gate("finished");
	CHECK(!join(start(app, finish)));
	CHECK(join(start(app, throws)));
	set_gate(NULL);
	CHECK(is_over(app) && app->end_status == 0);
	CHECK(!count_from("report") && !count_from("dispatch") && count("ended finished - - 0") == 1);
}

static void dies(struct atl_app *app)
{
	pending = exception_of('d', "death");
	exit_on_exception(&fake_env);
}

static void test_thread_death(void)
{
	struct atl_app *app = new_app("dying");
	set_gate("dying");
	art_fails(app);
	CHECK(join(start(app, dies)) && !count("dispatch death"));
	set_gate(NULL);
	CHECK(is_over(app));
	CHECK(count("report 3 dying worker bad call") == 1 && !strstr(events, "describe") && count("ending dying") == 1);
	art_fails(app); // the loser too touches nothing
	CHECK(count("stop dying") == 1);
}

static void returns(JNIEnv *env, jthrowable exception) {}
static void handler_throws(JNIEnv *env, jthrowable exception) { pending = exception_of('e', "in the handler"); }
static void stopped_in_handler(JNIEnv *env, jthrowable exception)
{
	atl_app_end(current, ATL_END_FINISHED, 0);
	stopping = true;
}

static void test_handlers(void)
{
	void (*handlers[])(JNIEnv *env, jthrowable exception) = {returns, handler_throws};
	for (int i = 0; i < 2; i++) {
		struct atl_app *app = new_app("handled");
		handler.handle = handlers[i];
		CHECK(join(start(app, throws)) && is_over(app));
		CHECK(count("report 8 handled thread name boom") == 1);
	}
	struct atl_app *app = new_app("handled");
	handler.handle = stopped_in_handler;
	CHECK(join(start(app, throws)) && is_over(app) && !strstr(events, "report"));
	handler.handle = NULL;
}

static void test_no_texts(void)
{
	struct atl_app *app = new_app("silent"), *other = new_app("other");
	set_gate("describe");
	clock_skew = 0;
	int64_t begin = atl_uptime_ms();
	struct act *failing = start(app, throws);
	CHECK(within("describe boom", 1000));
	usleep(TEXTS_MS * 1000 / 8);
	clock_skew += 30000; // the process slept: no 30 s of waiting
	usleep(TEXTS_MS * 1000 / 4);
	CHECK(!count("report 0 silent - -"));
	CHECK(!join(start(other, finish)) && within("stop other", 500)); // a second end doesn't wait
	CHECK(within("report 0 silent - -", 3000) && atl_uptime_ms() - clock_skew - begin >= TEXTS_MS - 100);
	CHECK(is_over(app));
	set_gate(NULL); // the texts come late: address sanitizer sees their free
	CHECK(join(failing));
	CHECK(count("stop silent") == 1 && !app->failure.summary);
}

static void test_blocked_end(void)
{
	struct atl_app *app = new_app("blocks"), *other = new_app("goes on");
	set_gate("java");
	finish(app);
	CHECK(within("quit blocks", 2000)); // the loop doesn't wait for Java's locks
	finish(other);
	CHECK(within("quit goes on", 2000));
	CHECK(within("ended blocks - - 0", 3000) && !count("java atlLetGo"));
	set_gate(NULL);
	CHECK(is_over(app));
}

static void test_no_thread(void)
{
	struct atl_app *two = new_app("two");
	usleep(100000); // a spare is there again
	refuse_attaches = true;
	finish(new_app("four")); // takes the one that was attached ahead
	CHECK(within("quit four", 2000));
	CHECK(within("ended four - - 0", 3000) && count("java ATLShell") == 1); // its parts had no threads: after it
	CHECK(before("ended four - - 0", "java atlCloseServices") || before("ended four - - 0", "services four"));
	set_gate("java"); // the next one takes the spare for good
	finish(new_app("five"));
	CHECK(within("quit five", 2000));
	usleep(200000);
	forget();
	art_fails(two);
	CHECK(within("quit two", 3000));
	CHECK(before("stop two", "report 3 two worker bad call") && before("report 3 two worker bad call", "quit two"));
	CHECK(!count("services two") && count("window bad call a path") == 1 && !count_from("ended two"));
	struct atl_app *six = new_app("six"), *seven = new_app("seven");
	finish(six); // served meanwhile
	CHECK(within("quit six", 1500));
	CHECK(join(start(seven, exits))); // nor does the caller
	CHECK(within("ended two bad call a path 10", 3000)); // the host waits for no thread
	CHECK(within("ended seven - - 3", 3000));
	CHECK(within("ended six - - 0", 3000));
	refuse_attaches = false;
	set_gate(NULL);
	CHECK(is_over(two) && is_over(six) && is_over(seven));
	CHECK(!count("java runShutdownHooks") && !count("quit two") && count("quit seven") == 1);
	CHECK(!count_from("report") && !count_from("window")); // two's were before
	CHECK(count_from("ended two") == 1 && count_from("ended six") == 1 && count_from("ended seven") == 1);
	CHECK(count("services two") == 1 && count("java atlLetGo") >= 2);
}

static void test_slow_attach(void)
{
	struct atl_app *one = new_app("one"), *two = new_app("two");
	usleep(100000);
	set_gate("atl-end");
	finish(one); // the next thread hangs in its attach
	CHECK(within("quit one", 2000));
	finish(two);
	usleep(100000);
	set_gate(NULL);
	CHECK(is_over(one) && is_over(two) && !two->unthreaded_ms); // not the way without a thread
}

static void test_java_throws(void)
{
	static const char *const calls[] = {"AudioTrack", "MediaCodec", "Ringtone", "SoundPool", "ATLMediaSource", "ATLAudioFocus", "ATLShell",
	                                    "atlCloseServices", "atlQuitMainQueue", "atlLetGo", "ATLFailures"};
	for (size_t i = 0; i < sizeof(calls) / sizeof(*calls); i++) {
		struct atl_app *app = new_app("throwing");
		java_throws = calls[i];
		finish(app);
		CHECK(is_over(app));
		usleep(5000);
		CHECK(count("cleared") == 1 && count("java ATLShell") == 1 && count("java ATLFailures") == 1);
	}
	java_throws = NULL;
}

static void test_hung(void)
{
	struct atl_app *app = new_app("hung");
	asked = ATL_HANG_INPUT;
	watches_over = 0;
	set_gate("atl-stacks");
	atl_app_close(app);
	CHECK(count("ending hung") == 1 && watches_over == 1); // before it returns
	set_gate(NULL);
	atl_app_close(app); // a second one
	CHECK(watches_over == 1);
	CHECK(is_over(app));
	CHECK(count("report 6 hung main no answer to an input for 1.5 s") == 1 && count("ending hung") == 1);
	CHECK(count("ended hung no answer to an input for 1.5 s a path 10") == 1 && before("java threads", "stop hung"));
	CHECK(!strcmp(last_threads, "main (RUNNABLE)\n\tat hangs\n") && !strcmp(last_details, "-"));

	app = new_app("starts");
	asked = ATL_HANG_START;
	atl_app_close(app);
	CHECK(is_over(app) && count("report 7 starts main the start didn't finish in 1.5 s") == 1);

	app = new_app("busy"); // a thread that can't be paused holds up its stack
	threads_left = 1;
	set_gate("threads");
	atl_app_close(app);
	CHECK(within("report 7 busy main the start didn't finish in 1.5 s", TEXTS_MS + 500));
	CHECK(!strcmp(last_threads, "(no stacks: they didn't come in time)\nworker\n"));
	threads_left = 0;
	set_gate(NULL); // the text comes late: address sanitizer sees its free
	CHECK(is_over(app));

	usleep(100000);
	app = new_app("bare");
	counted_ref = app->package;
	set_gate("atl-stacks");
	atl_app_close(app);
	usleep(50000);
	refuse_attaches = true;
	set_gate(NULL);
	CHECK(within("report 7 bare main the start didn't finish in 1.5 s", 1000) && !strcmp(last_threads, "-"));
	refuse_attaches = false;
	CHECK(is_over(app) && !refs);

	usleep(100000);
	app = new_app("late"); // the attach fails after the end's other parts
	counted_ref = app->package;
	set_gate("atl-stacks");
	atl_app_close(app);
	CHECK(within("ended late the start didn't finish in 1.5 s a path 10", TEXTS_MS + 2000));
	usleep(50000);
	CHECK(refs == 1 && !app->end_done);
	refuse_attaches = true;
	set_gate(NULL);
	usleep(50000);
	refuse_attaches = false;
	CHECK(is_over(app) && !refs);

	app = new_app("counted");
	counted_ref = app->package;
	atl_app_close(app);
	CHECK(is_over(app) && !refs);
	counted_ref = NULL;

	asked = ATL_HANG_NONE;
	app = new_app("closed");
	atl_app_close(app);
	CHECK(is_over(app) && count("ended closed - - 0") == 1 && !count_from("report") && !count("java threads"));

	app = new_app("throws");
	CHECK(join(start(app, throws)) && is_over(app));
	CHECK(count_from("report") == 1 && !strcmp(last_threads, "-") && !count("java threads"));
}

static void none_throws(struct atl_app *app)
{
	pending = exception_of('e', "outside: 1");
	exit_on_exception(&fake_env);
	CHECK(!pending && !stopping);
}

static void test_outside(void)
{
	new_app("none");
	only = NULL;
	for (int i = 0; i < 4; i++)
		CHECK(!join(start(NULL, none_throws)));
	CHECK(count("report 12 - thread name outside: 1") == 1);
	clock_skew += 61000;
	CHECK(!join(start(NULL, none_throws)));
	CHECK(count("report 12 - thread name outside: 1") == 2);
	hooks.failed(&fake_env, ART_APP_SERVICE_LOST, (jobject)"t", exception_of('e', "lost"));
	hooks.failed(&fake_env, ART_APP_SERVICE_LOST, (jobject)"t", exception_of('e', "lost"));
	CHECK(count("report 12 - thread name lost") == 2);
	hooks.failed(&fake_env, ART_APP_TIMED_OUT, (jobject)"t", exception_of('e', "outside: 1"));
	CHECK(count("report 12 - thread name outside: 1") == 3); // another kind
	CHECK(count_from("report 12 ") == 5 && count("outside told a path") == 5);
	report_fails = true;
	hooks.failed(&fake_env, ART_APP_TIMED_OUT, (jobject)"t", exception_of('e', "unwritten"));
	CHECK(count("outside told -") == 1);
	report_fails = false;

	forget();
	no_jni = true;
	failure_hook(ART_FAILURE_JNI, NULL, "a", "bad: 1", "bad: 1\n  at x\n");
	failure_hook(ART_FAILURE_JNI, NULL, "a", "bad: 1", "bad: 1\n  at x\n"); // the like
	failure_hook(ART_FAILURE_JNI, NULL, "a", "bad: 1", "bad: 1\n  at y\n");
	failure_hook(ART_FAILURE_JNI, NULL, "b", "bad: 1", "bad: 1\n  at x\n");
	failure_hook(ART_FAILURE_JNI, NULL, "a", "bad: 2", "bad: 2\n  at x\n");
	no_jni = false;
	CHECK(within("report 12 - a bad: 2", 2000));
	CHECK(count("report 12 - a bad: 1") == 2 && count("report 12 - b bad: 1") == 1);
	CHECK(within("outside told a path", 2000));
}

static void test_timed_out(void)
{
	struct atl_app *app = new_app("finalizing");
	current = app;
	hooks.failed(&fake_env, ART_APP_TIMED_OUT, (jobject)"t", exception_of('e', "late"));
	current = NULL;
	CHECK(is_over(app) && count("report 5 finalizing thread name late") == 1 && !stopping);

	// the threads don't get a limit of their own after a slow text
	app = current = new_app("slow");
	threads_left = 1;
	describe_ms = TEXTS_MS / 2;
	set_gate("threads");
	int64_t begin = atl_uptime_ms();
	hooks.failed(&fake_env, ART_APP_TIMED_OUT, (jobject)"t", exception_of('e', "late"));
	current = NULL;
	CHECK(within("report 5 slow thread name late", TEXTS_MS * 2) && atl_uptime_ms() - begin < TEXTS_MS * 1.4);
	threads_left = describe_ms = 0;
	set_gate(NULL);
	CHECK(is_over(app));
}

/* The start: what fails in it, and an end that comes meanwhile. */

static struct atl_app *unbound_app(const char *name)
{
	struct atl_app *app = new_app(name);
	app->host_name = (char *)name;
	app->label = app->package = NULL;
	app->record = app->group = NULL;
	app->window = NULL;
	app->loop = NULL;
	app->running = app->main_over = false;
	return app;
}

static void bind(struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	app->record = app->group = (jobject)app->host_name;
	app->package = app->host_name;
	pthread_mutex_unlock(&app->insets_lock);
}

static void test_start_fails(void)
{
	struct atl_app *app = unbound_app("a.apk");
	pending = exception_of('e', "no APK");
	atl_app_start_failed(&fake_env, app, NULL);
	CHECK(!pending && within("quit a.apk", 100) == false); // there is no loop
	CHECK(within("window no APK a path", 1000) && !count_from("ended"));
	atl_app_main_over(app);
	CHECK(within("ended a.apk no APK a path 1", 1000) && is_over(app));
	CHECK(count("report 9 a.apk - no APK") == 1 && !count_from("stop") && !count_from("java AudioTrack") && !count_from("java ATLShell") && !count_from("java atl"));

	app = unbound_app("b.apk");
	atl_app_start_failed(NULL, app, "no thread");
	atl_app_main_over(app);
	CHECK(within("ended b.apk no thread a path 1", 1000));

	app = unbound_app("closed"); // before its start, which then fails too
	atl_app_close(app);
	pending = exception_of('e', "late");
	atl_app_start_failed(&fake_env, app, NULL);
	CHECK(!pending);
	atl_app_main_over(app);
	CHECK(within("ended closed - - 0", 1000) && !count_from("report") && count("ending closed") == 1);
}

static void test_group_comes_late(void)
{
	struct atl_app *app = unbound_app("binds");
	atl_app_close(app);
	usleep(100000);
	CHECK(!count_from("stop"));
	bind(app);
	CHECK(within("stop binds", 500) && !count_from("ended"));
	atl_app_main_over(app);
	CHECK(is_over(app) && count("java atlLetGo") == 1 && count("stop binds") == 1);

	app = unbound_app("binds late");
	atl_app_close(app);
	CHECK(within("ended binds late - - 0", 1500) && !count_from("stop") && !count_from("java"));
	CHECK(logged("the start of binds late goes on after its end"));
	bind(app);
	CHECK(within("stop binds late", 1500) && !count("java atlLetGo"));
	CHECK(within("java atlCloseServices", 500) && before("stop binds late", "java atlCloseServices"));
	atl_app_main_over(app);
	CHECK(is_over(app) && count("java atlLetGo") == 1 && count_from("ended") == 1);
}

/* One thing never comes back: the host hears in time, and another app's end isn't later. */
static void test_hangs(void)
{
	static const struct {
		const char *gate, *line;
		bool main_over, blocks_other;
	} cases[] = {
		{"hangs", "the end of hangs: atl-services hangs", true, false},
		{"atlCloseServices", "the end of hangs: pools hangs", true, true},
		{"MediaCodec", "the end of hangs: MediaCodec hangs", true, true},
		{"", "the thread \"worker\" of hangs is left over", false, false},
	};
	for (size_t i = 0; i < sizeof(cases) / sizeof(*cases); i++) {
		struct atl_app *app = new_app("hangs"), *other = new_app("other");
		app->main_over = cases[i].main_over;
		threads_left = !cases[i].main_over;
		set_gate(cases[i].gate);
		int64_t begin = atl_uptime_ms();
		finish(app);
		CHECK(within("quit hangs", 500));
		finish(other);
		CHECK(within("ended hangs - - 0", 2000));
		CHECK(atl_uptime_ms() - begin < 700 + 300 + 400);
		CHECK(within("ended other - - 0", threads_left || cases[i].blocks_other ? 1000 : 50));
		CHECK(logged(cases[i].line) && !app->end_done);
		CHECK(count("detach hangs") == !cases[i].main_over && !count("detach other"));
		set_gate(NULL);
		if (threads_left) {
			usleep(300000); // looks find it
			CHECK(!count("java atlLetGo"));
			threads_left = 0;
			CHECK(within("java atlLetGo", 1000)); // the other's
			atl_app_main_over(app);
			CHECK(count("close hangs") == 1);
		}
		CHECK(is_over(app) && is_over(other) && count("java atlLetGo") == 2 && count_from("ended") == 2);
	}
}

static void test_no_thread_for_the_rest(void)
{
	struct atl_app *app = new_app("rest");
	threads_left = 1;
	finish(app);
	CHECK(within("ended rest - - 0", 2000));
	usleep(100000);
	refuse_attaches = true;
	finish(new_app("spare")); // takes the thread that was attached ahead
	CHECK(within("ended spare - - 0", 2000));
	refused = 0;
	threads_left = 0;
	usleep(2000000);
	CHECK(refused >= 2 && refused <= 12); // of two apps, each look later than the one before
	refuse_attaches = false;
	CHECK(is_over(app));
}

static void test_sleep_while_waiting(void)
{
	struct atl_app *app = new_app("sleeps");
	threads_left = 1;
	finish(app);
	CHECK(within("quit sleeps", 500));
	clock_skew += 30000;
	usleep(400000);
	CHECK(!count_from("ended")); // of 700 ms
	threads_left = 0;
	CHECK(is_over(app));
}

/* The next run of a package that is still ending. */
static struct atl_app *last_run;

static void starts_again(struct atl_app *app)
{
	bool goes_on = atl_app_await_over(&fake_env, last_run, app);
	CHECK(goes_on == !atl_app_has_ended(app));
	event(goes_on ? "begins %s" : "gives up %s", known_as(app));
}

static struct act *start_again(const char *name)
{
	struct atl_app *next = new_app(name);
	next->running = next->main_over = false;
	return start(next, starts_again);
}

static void test_next_run(void)
{
	last_run = new_app("last");
	threads_left = 1;
	finish(last_run);
	struct act *next = start_again("next");
	CHECK(within("person next 1", 2000) && !atl_app_is_over(last_run));
	set_gate("atlLetGo"); // the host has heard of the end before
	threads_left = 0;
	CHECK(within("ended last - - 0", 3000));
	usleep(100000);
	CHECK(!atl_app_is_over(last_run) && !count("begins next"));
	set_gate(NULL);
	join(next);
	CHECK(before("java atlLetGo", "person next 0") && before("person next 0", "begins next"));
	CHECK(atl_app_is_over(last_run));

	// a thread that is left over holds up nothing
	last_run = new_app("leaves one");
	threads_left = 1;
	finish(last_run);
	next = start_again("beside");
	join(next);
	CHECK(before("ended leaves one - - 0", "begins beside") && !count("java atlLetGo"));
	threads_left = 0;
	CHECK(is_over(last_run));

	// its main thread is where it loads the package
	last_run = new_app("loads");
	atl_app_set_preparing(last_run, true);
	finish(last_run);
	next = start_again("after a load");
	CHECK(is_over(last_run) && !atl_app_is_over(last_run) && !count("begins after a load"));
	atl_app_set_preparing(last_run, false);
	join(next);
	CHECK(count("begins after a load") == 1);
}

static void test_next_run_gives_up(void)
{
	last_run = new_app("never");
	atl_app_set_preparing(last_run, true);
	finish(last_run);
	CHECK(is_over(last_run));
	struct act *closed = start_again("closed");
	CHECK(within("person closed 1", 2000));
	int64_t begin = atl_uptime_ms();
	atl_app_close(closed->app);
	join(closed);
	CHECK(count("gives up closed") == 1 && atl_uptime_ms() - begin < 1000 && !count_from("report"));

	begin = atl_uptime_ms();
	struct act *late = start_again("late");
	usleep(200000);
	clock_skew += 60000; // the process was suspended
	join(late);
	int64_t waited = atl_uptime_ms() - begin - 60000;
	CHECK(within("report 10 late - its last run hasn't finished ending", 1000) && count("gives up late") == 1);
	int limit = TEXTS_MS + HOOKS_MS + GONE_MS + CLEAN_UP_MS + OVER_SPARE_MS;
	CHECK(waited >= limit && waited < limit + 1500);
	atl_app_set_preparing(last_run, false);
	CHECK(atl_app_is_over(last_run));
}

/* Ends of all kinds at once: one ending, one ended, with what the first one said. */
static struct atl_app *raced;
static pthread_barrier_t race;

static void *close_it(void *data)
{
	pthread_barrier_wait(&race);
	atl_app_close(raced);
	return NULL;
}
static void *exit_it(void *data)
{
	pthread_barrier_wait(&race);
	current = raced;
	exits(raced);
	return NULL;
}
static void *handled_it(void *data)
{
	pthread_barrier_wait(&race);
	current = raced;
	handled_exits(raced);
	return NULL;
}
static void *record_it(void *data)
{
	pthread_barrier_wait(&race);
	no_jni = true;
	atl_app_end_recorded(raced, &(struct atl_failure){.code = ATL_FAILURE_REFERENCES, .summary = "many"});
	no_jni = false;
	return NULL;
}
static void *fail_it(void *data)
{
	pthread_barrier_wait(&race);
	current = raced;
	throws(raced);
	return NULL;
}
static void *leave_it(void *data)
{
	pthread_barrier_wait(&race);
	atl_app_main_over(raced);
	return NULL;
}

static void test_races(void)
{
	void *(*const ways[])(void *data) = {close_it, exit_it, record_it, fail_it, leave_it, handled_it};
	static const char *const ends[] = {[ATL_END_FINISHED] = "ended raced - - 0", [ATL_END_EXITED] = "ended raced - - 3", [ATL_END_CLOSED] = "ended raced - - 0"};
	enum { WAYS = sizeof(ways) / sizeof(*ways) };
	pthread_barrier_init(&race, NULL, 3);
	for (int i = 0; i < RACES; i++) {
		raced = new_app("raced");
		raced->main_over = false;
		pthread_t threads[3];
		for (int t = 0; t < 2; t++)
			pthread_create(&threads[t], NULL, ways[(i / (t ? WAYS : 1)) % WAYS], NULL);
		pthread_create(&threads[2], NULL, leave_it, NULL);
		for (int t = 0; t < 3; t++)
			pthread_join(threads[t], NULL);
		bool over = false;
		for (int waited = 0; !over && waited < 4000; waited++) {
			over = raced->ended_sent && raced->end_done;
			if (!over)
				usleep(1000);
		}
		int reason = raced->outcome - 1;
		bool right = over && count("ending raced") == 1 && count_from("ended") == 1 && count("java atlLetGo") == 1 && count("stop raced") == 1 &&
		             count_from("window") == (reason == ATL_END_FAILED) && before("ending raced", "stop raced");
		right = right && (reason == ATL_END_FAILED ? (raced->end_status == 10 || raced->end_status == 7) && count_from("report") == 1 : count(ends[reason]) == 1);
		const char *window = strstr(events, "\nwindow ");
		right = right && (!window || strstr(events, "ending raced") < window);
		CHECK(right);
		if (!right) {
			printf("race %d: %s", i, events);
			break;
		}
	}
}

/* Finalizers of the ended run free its nodes before, between and after the loop's quit and the main
 * thread's last act; "free_node" is not a thread of the app. */
#define NODES 20000
static atomic_int freed, gave;
static atomic_bool main_was_over, freed_early;

static void free_node(void *node)
{
	CHECK(!*(bool *)node);
	*(bool *)node = true;
	freed_early |= loop_drops && !main_was_over;
	freed++;
}

static void *free_nodes(void *data)
{
	static bool nodes[2][NODES];
	static atomic_int thread;
	bool *mine = nodes[thread++ % 2];
	memset(mine, 0, sizeof(*nodes));
	for (int i = 0; i < NODES; i++, gave++) {
		atl_app_free_on_main(data, free_node, &mine[i]);
		while (i == NODES / 8 && !loop_drops)
			usleep(100);
		while (i == NODES / 4 && !count("quit frees"))
			usleep(100);
		while (i == NODES / 2 && !main_was_over)
			usleep(100);
	}
	return NULL;
}

static void test_late_delivery(void)
{
	struct atl_app *app = new_app("delivers");
	delivery_attaches = true;
	finish(app);
	CHECK(within("ended delivers - - 0", 2000) && !count("release delivers"));
	delivery_attaches = false;
	CHECK(within("release delivers", 1000) && is_over(app));
}

static void test_nodes(void)
{
	struct atl_app *app = new_app("frees");
	app->main_over = false;
	loop_quit = false;
	pthread_t threads[2];
	for (int i = 0; i < 2; i++)
		pthread_create(&threads[i], NULL, free_nodes, app);
	while (freed < NODES / 4 + 2) // the loop runs what it gets
		usleep(100);
	pthread_mutex_lock(&loop_lock);
	loop_drops = true;
	pthread_mutex_unlock(&loop_lock);
	while (gave < NODES / 2)
		usleep(100);
	atl_app_end(app, ATL_END_FINISHED, 0);
	while (gave < NODES)
		usleep(100);
	CHECK(freed == NODES / 4 + 2 && !freed_early);
	main_was_over = true;
	atl_app_main_over(app);
	for (int i = 0; i < 2; i++)
		pthread_join(threads[i], NULL);
	CHECK(freed == 2 * NODES && !app->unfreed && is_over(app));
	loop_drops = loop_quit = false;
}

/* UIKit's thread frees records that a report in the main thread's batch still reads. */
static atomic_int read_records, freed_records;

static void read_record(void *record)
{
	read_records += *(int *)record;
}
static void free_record(void *record)
{
	free(record);
	freed_records++;
}
static void wait_in_batch(void *data)
{
	event("in the batch");
	pass("batch");
}
static int *new_record(void)
{
	int *record = malloc(sizeof(*record));
	*record = 1;
	return record;
}
static void main_with_batches(struct atl_app *app)
{
	batch_run();
	event("batch over");
	pass("last act");
	atl_app_main_over(app);
}

static void test_free_after_posts(void)
{
	batches = true;
	loop_quit = false;
	struct atl_app *app = new_app("reports");
	app->main_over = false;
	loop_main_post(app->loop, read_record, new_record());
	atl_app_free_after_posts(app, free_record, waiting.posts[0].data);
	batch_run();
	CHECK(read_records == 1 && freed_records == 1 && !app->free_after); // in the order of the posts

	int *records[3] = {new_record(), new_record(), new_record()};
	set_gate("batch");
	loop_main_post(app->loop, wait_in_batch, NULL);
	atl_app_free_on_main(app, free_record, new_record()); // its one look at its list comes before the reports
	for (int i = 0; i < 3; i++)
		loop_main_post(app->loop, read_record, records[i]);
	struct act *main_thread = start(app, main_with_batches);
	CHECK(within("in the batch", 2000));
	atl_app_free_after_posts(app, free_record, records[0]); // the quit drops it
	atl_app_end(app, ATL_END_CLOSED, 0);
	CHECK(within("quit reports", 2000));
	atl_app_free_after_posts(app, free_record, records[1]); // refused
	atl_app_free_after_posts(app, free_record, records[2]);
	CHECK(freed_records == 1);
	set_gate("last act");
	CHECK(within("batch over", 2000) && read_records == 4 && freed_records == 2);
	set_gate(NULL);
	join(main_thread);
	CHECK(freed_records == 5 && !app->free_after);
	atl_app_free_after_posts(app, free_record, new_record());
	CHECK(freed_records == 6 && is_over(app));
	waiting.n = 0;
	batches = loop_quit = false;
}

static void test_no_vm(void)
{
	atl_ends_no_vm();
	struct atl_app *app = unbound_app("never");
	atl_app_start_failed(NULL, app, "no VM");
	atl_app_main_over(app);
	CHECK(!strcmp(events, "ending never\nreport 9 never - no VM\nwindow no VM a path\nended never no VM a path 1\n"));
	app = unbound_app("closed");
	atl_app_close(app);
	atl_app_start_failed(NULL, app, "no VM");
	atl_app_main_over(app);
	CHECK(!strcmp(events, "ending closed\nended closed - - 0\n"));
}

int main(void)
{
	alarm(100);
	take_log();
	if (getenv("NO_VM")) { // before "atl-ends" runs
		struct atl_app *app = unbound_app("early");
		atl_app_close(app);
		atl_app_end_recorded(app, &(struct atl_failure){.summary = "late"});
		CHECK(!strcmp(events, "ending early\n"));
		atl_ends_no_vm();
		CHECK(!strcmp(events, "ending early\nended early - - 0\n"));
		test_no_vm();
		if (failures)
			print_log();
		printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
		return failures ? 1 : 0;
	}
	CHECK(!atl_ends_init(&fake_env) && attached == 2);
	test_start_fails();
	test_group_comes_late();
	test_hangs();
	test_no_thread_for_the_rest();
	test_sleep_while_waiting();
	test_next_run();
	test_next_run_gives_up();
	test_nodes();
	test_free_after_posts();
	test_late_delivery();
	test_races();
	test_exit();
	test_own_handler_exits();
	test_exit_without_a_thread();
	test_finish();
	test_failure();
	test_failure_after_finish();
	test_thread_death();
	test_handlers();
	test_no_texts();
	test_blocked_end();
	test_no_thread();
	test_slow_attach();
	test_java_throws();
	test_hung();
	test_outside();
	test_timed_out();
	test_no_vm();
	if (failures)
		print_log();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
#else

static void test_finish(void)
{
	struct atl_app *app = new_app("finish");
	atl_app_end(app, ATL_END_FINISHED, 0);
	atl_app_end(app, ATL_END_FINISHED, 0);
	CHECK(!strcmp(events, "ending finish\nservices finish\njava AudioTrack\njava MediaCodec\njava Ringtone\njava SoundPool\njava ATLMediaSource\njava ATLAudioFocus\n"
	                      "java ATLShell\ndelivery finish\nquit finish\n"));
	forget();
	atl_app_main_over(app);
	CHECK(!strcmp(events, "close finish\nended finish - - 0\n"));
	CHECK(app->loop_over && !app->running);
}

static void returns(JNIEnv *env, jthrowable exception) {}

static void finish_it(struct atl_app *app) { atl_app_end(app, ATL_END_FINISHED, 0); }

static void test_failure(void)
{
	struct atl_app *app = new_app("fails");
	set_gate("describe");
	struct act *failing = start(app, throws);
	CHECK(within("describe boom", 2000));
	struct act *second = start(app, throws);
	usleep(300000);
	CHECK(!count("exit 10")); // it waits for the first one's report and window
	set_gate(NULL);
	int64_t begin = atl_uptime_ms();
	join(failing);
	join(second);
	CHECK(atl_uptime_ms() - begin < 2000 && before("report 8 fails thread name boom", "window boom a path"));
	CHECK(count("report 8 fails thread name boom") == 1 && count("window boom a path") == 1);
	CHECK(before("window boom a path", "exit 10") && count("exit 10") == 2);

	app = new_app("unwritten");
	report_fails = true;
	handler.handle = returns; // the app's own
	join(start(app, throws));
	CHECK(count("report 8 unwritten thread name boom") == 1 && count("window boom -") == 1 && count("exit 10") == 1);
	report_fails = false;
	handler.handle = NULL;

	app = new_app("over");
	atl_app_end(app, ATL_END_FINISHED, 0);
	begin = atl_uptime_ms();
	join(start(app, throws));
	CHECK(atl_uptime_ms() - begin < 1000 && !strstr(events, "report") && count("exit 10") == 1);
}

static void main_over(struct atl_app *app) { atl_app_main_over(app); }

// the main thread's start sees the end of another thread's doing and is over before that is
static void test_main_over_first(void)
{
	struct atl_app *app = new_app("early");
	set_gate("describe");
	struct act *failing = start(app, throws);
	CHECK(within("describe boom", 2000));
	struct act *main_thread = start(app, main_over);
	usleep(300000);
	CHECK(!count("close early"));
	set_gate(NULL);
	join(failing);
	join(main_thread);
	CHECK(before("window boom a path", "close early") && count("ended early boom a path 10") == 1);

	app = new_app("silent");
	set_gate("describe");
	failing = start(app, throws);
	CHECK(within("describe boom", 2000));
	join(start(app, main_over)); // its texts never come
	CHECK(count("report 0 silent - -") == 1 && count("ended silent ? a path 10") == 1);
	set_gate(NULL);
	join(failing);
	CHECK(count("report 0 silent - -") == 1 && !count("report 8 silent thread name boom") && count("exit 10") == 1);

	app = new_app("finishes");
	set_gate("java");
	struct act *finishing = start(app, finish_it);
	CHECK(within("services finishes", 2000));
	main_thread = start(app, main_over);
	usleep(300000);
	CHECK(!count("close finishes"));
	set_gate(NULL);
	join(finishing);
	join(main_thread);
	CHECK(before("quit finishes", "close finishes") && count("ended finishes - - 0") == 1);
}

static void test_other_threads(void)
{
	only = new_app("only"); // one that ART made: every thread serves the process's app
	hooks.failed(&fake_env, ART_APP_TIMED_OUT, (jobject)"t", exception_of('e', "late"));
	CHECK(count("report 5 only thread name late") == 1 && count("window late a path") == 1);
	only = NULL;
	forget();
	hooks.failed(&fake_env, ART_APP_UNCAUGHT, (jobject)"t", exception_of('e', "install")); // no app yet
	CHECK(count("report 12 - thread name install") == 1 && !strstr(events, "window"));
}

static void test_exit_alone(void)
{
	struct atl_app *app = new_app("exits");
	only = app;
	hooks.exit(&fake_env, 3, true, NULL, true); // the process ends as ever
	CHECK(!strcmp(events, "") && !atl_app_has_ended(app));
	hooks.exit(&fake_env, 4, true, exception_of('e', "boom"), true);
	CHECK(!strcmp(events, "ending exits\ndescribe boom\nreport 2 exits thread name boom\nwindow boom a path\n") && app->end_status == 4);
	hooks.exit(&fake_env, 5, true, exception_of('e', "again"), true);
	CHECK(!count("describe again") && app->end_status == 4);
	only = NULL;
}

int main(void)
{
	alarm(60);
	CHECK(!atl_ends_init(&fake_env) && !attached);
	test_finish();
	test_failure();
	test_main_over_first();
	test_other_threads();
	test_exit_alone();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
#endif
