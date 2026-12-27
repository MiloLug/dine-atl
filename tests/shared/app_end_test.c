/* SPDX-License-Identifier: MIT */
/* The end of a run (app_end.c) on a fake VM, built for several apps in the process and for one: who
 * ends an app, what comes of its threads, services and loop and in which order, the report and its
 * texts, the failures of no app. */

#define _GNU_SOURCE
#include <jni.h>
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
#include "src/slots/media.h"

static atomic_int failures;

static void check_at(int line, bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: line %d: %s\n", line, what);
	}
}
#define CHECK(condition) check_at(__LINE__, condition, #condition)

/* An app is there for the process's life, and the tests keep the rest too: a leak is the module's. */
static void *keep(void *made)
{
	__attribute__((used)) static void *_Atomic kept[1024];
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
static jobject same_ref(JNIEnv *env, jobject object) { return object; }
static void no_ref(JNIEnv *env, jobject object) {}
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

static const char *java_throws; // the static call of the app's end that throws

static jobject call_static_object(JNIEnv *env, jclass class, jmethodID method, ...)
{
	jni();
	return (jobject)"a thread";
}

static void call_static_void(JNIEnv *env, jclass class, jmethodID method, ...)
{
	jni();
	CHECK(!pending);
	const char *name = strrchr((char *)class, '/') + 1;
	pass("java");
	event("java %s", name);
	if (java_throws && !strcmp(java_throws, name))
		pending = (jthrowable)&(struct object){'e', "java"};
}

static jobject call_object(JNIEnv *env, jobject object, jmethodID method, ...)
{
	jni();
	return (jobject)"thread name";
}

static struct {
	void (*handle)(JNIEnv *env, jthrowable exception);
} handler; // of the app; NULL: the built-in one, which calls the hook

static struct art_app_hooks hooks;

static void call_void(JNIEnv *env, jobject object, jmethodID method, ...)
{
	jni();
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
	.NewGlobalRef = same_ref,
	.DeleteGlobalRef = no_ref,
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
static atomic_int attached;

static jint attach_as_daemon(JavaVM *vm, void **env, void *data)
{
	JavaVMAttachArgs *args = data;
	CHECK(args->group == atl_no_app_group);
	pass(args->name);
	if (refuse_attaches)
		return JNI_ERR;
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

bool art_stop_current_thread(void)
{
	CHECK(!no_jni);
	stopping = true;
	if (stopped)
		siglongjmp(*stopped, 1);
	return true;
}

struct atl_failed_exception atl_failure_describe(JNIEnv *env, jthrowable exception)
{
	const char *message = ((struct object *)exception)->message;
	CHECK(!pending);
	event("describe %s", message);
	pass("describe");
	char *details;
	if (asprintf(&details, "%s\n\tat %s.run\n", message, message) < 0)
		abort();
	return (struct atl_failed_exception){.code = ATL_FAILURE_NO_NATIVE_CODE, .summary = strdup(message), .details = details};
}

static bool report_fails;
static char last_details[256];

bool atl_failure_report(const struct atl_failure *failure, char *path, size_t size)
{
	event("report %d %s %s %s", failure->code, failure->package ?: "-", failure->thread ?: "-", failure->summary ?: "-");
	snprintf(last_details, sizeof(last_details), "%s", failure->details ?: "-");
	snprintf(path, size, "a path");
	return !report_fails;
}

void atl_app_services_end(struct atl_app *app)
{
	pass(app->package);
	event("services %s", app->package);
}

void atl_device_delivery_end(struct atl_app *app) { event("delivery %s", app->package); }
void host_app_end(struct atl_app *app)
{
	CHECK(!no_jni && !pthread_mutex_trylock(&app->insets_lock));
	pthread_mutex_unlock(&app->insets_lock);
	event("quit %s", app->package);
}
void host_process_failed(const struct atl_failure *failure, const char *report)
{
	event("window %s %s", failure->summary, report ?: "-");
}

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
	pthread_mutex_init(&app->insets_lock, NULL);
	pthread_mutex_init(&app->end_lock, NULL);
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&app->end_changed, &attr);
	app->record = (jobject)name;
	app->group = (jobject)name;
	app->package = (char *)name;
	app->label = "label";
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

static bool is_over(struct atl_app *app)
{
	bool done = within("java ATLShell", 6000);
	pthread_mutex_lock(&app->insets_lock);
	CHECK(app->loop_over && !app->running);
	pthread_mutex_unlock(&app->insets_lock);
	return done;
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
	CHECK(atl_app_has_ended(app) && within("stop finish", 2000) && app->running);
	CHECK(join(start(app, finish))); // a later one on a thread of the app is stopped
	atl_app_end(app, ATL_END_CLOSED, 3); // on this thread of no app
	CHECK(!stopping && app->end_status == 0 && app->outcome == ATL_END_FINISHED + 1);
	set_gate(NULL);
	CHECK(is_over(app));
	CHECK(!strcmp(events, "stop finish\nservices finish\ndelivery finish\nquit finish\njava AudioTrack\njava MediaCodec\n"
	                      "java Ringtone\njava ATLMediaSource\njava ATLAudioFocus\njava ATLShell\n"));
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
}

static void test_failure_after_finish(void)
{
	struct atl_app *app = new_app("finished");
	set_gate("finished");
	CHECK(!join(start(app, finish)));
	CHECK(join(start(app, throws)));
	set_gate(NULL);
	CHECK(is_over(app) && app->end_status == 0);
	CHECK(!strstr(events, "report") && !strstr(events, "dispatch"));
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
	CHECK(count("report 3 dying worker bad call") == 1 && !strstr(events, "describe"));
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
	usleep(300000);
	clock_skew += 30000; // the process slept: no 30 s of waiting
	usleep(700000);
	CHECK(!count("report 0 silent - -"));
	CHECK(!join(start(other, finish)) && within("stop other", 500)); // a second end doesn't wait
	CHECK(within("report 0 silent - -", 3000) && atl_uptime_ms() - clock_skew - begin >= 1900);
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
	set_gate(NULL);
	CHECK(is_over(app));
}

static void test_no_thread(void)
{
	struct atl_app *two = new_app("two");
	set_gate("java"); // both hold their threads
	finish(new_app("three"));
	CHECK(within("quit three", 2000));
	usleep(200000);
	refuse_attaches = true;
	finish(new_app("four")); // takes the one that was attached ahead
	CHECK(within("quit four", 2000) && before("services four", "quit four"));
	usleep(200000);
	forget();
	art_fails(two);
	CHECK(within("quit two", 3000));
	CHECK(before("stop two", "report 3 two worker bad call") && before("report 3 two worker bad call", "quit two"));
	CHECK(!count("services two"));
	refuse_attaches = false;
	CHECK(within("services two", 3000));
	set_gate(NULL);
	CHECK(within("java ATLShell", 3000));
	CHECK(count("report 3 two worker bad call") == 1 && !count("report 3 two - -") && count("quit two") == 1);
}

static void test_slow_attach(void)
{
	struct atl_app *one = new_app("one"), *two = new_app("two");
	set_gate("atl-end");
	finish(one); // the next thread hangs in its attach
	CHECK(within("quit one", 2000));
	finish(two);
	usleep(100000);
	set_gate(NULL);
	CHECK(within("quit two", 2000) && before("services two", "quit two")); // not the way without a thread
	CHECK(within("java ATLShell", 1000));
	usleep(200000);
}

static void test_java_throws(void)
{
	static const char *const calls[] = {"AudioTrack", "MediaCodec", "Ringtone", "ATLMediaSource", "ATLAudioFocus", "ATLShell"};
	for (size_t i = 0; i < sizeof(calls) / sizeof(*calls); i++) {
		struct atl_app *app = new_app("throwing");
		java_throws = calls[i];
		finish(app);
		CHECK(within("cleared", 2000) && within("java ATLShell", 2000));
		usleep(20000);
		CHECK(count("cleared") == 1);
	}
	java_throws = NULL;
}

static void none_throws(struct atl_app *app)
{
	pending = exception_of('e', "outside: 1");
	outside_exception(&fake_env);
	CHECK(!pending && !stopping);
}

static void test_outside(void)
{
	new_app("none");
	only = NULL;
	for (int i = 0; i < 4; i++)
		CHECK(!join(start(NULL, none_throws)));
	CHECK(count("report 11 - thread name outside: 1") == 1);
	clock_skew += 61000;
	CHECK(!join(start(NULL, none_throws)));
	CHECK(count("report 11 - thread name outside: 1") == 2);
	hooks.failed(&fake_env, ART_APP_SERVICE_LOST, (jobject)"t", exception_of('e', "lost"));
	hooks.failed(&fake_env, ART_APP_SERVICE_LOST, (jobject)"t", exception_of('e', "lost"));
	CHECK(count("report 11 - thread name lost") == 2);
	hooks.failed(&fake_env, ART_APP_TIMED_OUT, (jobject)"t", exception_of('e', "outside: 1"));
	CHECK(count("report 11 - thread name outside: 1") == 3); // another kind

	forget();
	no_jni = true;
	failure_hook(ART_FAILURE_JNI, NULL, "a", "bad: 1", "bad: 1\n  at x\n");
	failure_hook(ART_FAILURE_JNI, NULL, "a", "bad: 1", "bad: 1\n  at x\n"); // the like
	failure_hook(ART_FAILURE_JNI, NULL, "a", "bad: 1", "bad: 1\n  at y\n");
	failure_hook(ART_FAILURE_JNI, NULL, "b", "bad: 1", "bad: 1\n  at x\n");
	failure_hook(ART_FAILURE_JNI, NULL, "a", "bad: 2", "bad: 2\n  at x\n");
	no_jni = false;
	CHECK(within("report 11 - a bad: 2", 2000));
	CHECK(count("report 11 - a bad: 1") == 2 && count("report 11 - b bad: 1") == 1);
}

static void test_timed_out(void)
{
	struct atl_app *app = new_app("finalizing");
	current = app;
	hooks.failed(&fake_env, ART_APP_TIMED_OUT, (jobject)"t", exception_of('e', "late"));
	current = NULL;
	CHECK(is_over(app) && count("report 5 finalizing thread name late") == 1 && !stopping);
}

int main(void)
{
	alarm(60);
	CHECK(!atl_ends_init(&fake_env) && attached == 2);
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
	test_outside();
	test_timed_out();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
#else

static void test_finish(void)
{
	struct atl_app *app = new_app("finish");
	atl_app_end(app, ATL_END_FINISHED, 0);
	atl_app_end(app, ATL_END_FINISHED, 0);
	CHECK(!strcmp(events, "services finish\njava AudioTrack\njava MediaCodec\njava Ringtone\njava ATLMediaSource\njava ATLAudioFocus\n"
	                      "delivery finish\nquit finish\n"));
	CHECK(app->loop_over && !app->running);
}

static void returns(JNIEnv *env, jthrowable exception) {}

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

static void test_other_threads(void)
{
	only = new_app("only"); // one that ART made: every thread serves the process's app
	hooks.failed(&fake_env, ART_APP_TIMED_OUT, (jobject)"t", exception_of('e', "late"));
	CHECK(count("report 5 only thread name late") == 1 && count("window late a path") == 1);
	only = NULL;
	forget();
	hooks.failed(&fake_env, ART_APP_UNCAUGHT, (jobject)"t", exception_of('e', "install")); // no app yet
	CHECK(count("report 11 - thread name install") == 1 && !strstr(events, "window"));
}

int main(void)
{
	alarm(60);
	CHECK(!atl_ends_init(&fake_env) && !attached);
	test_finish();
	test_failure();
	test_other_threads();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
#endif
