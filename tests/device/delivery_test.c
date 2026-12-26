/* SPDX-License-Identifier: MIT */
/* The device slot's delivery thread on a fake VM: one attach, as a daemon in
 * ThreadGroup.mainThreadGroup; every run on that thread, in a local frame, in signal order, and
 * followed by an exception check for the job's own app; one run for the signals before it starts, another for a signal
 * during it; a freed job's free in its place and no run after it. */

#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/device_delivery.h"

#define MAIN_GROUP ((jobject)0x6d61696e)
#define GROUP_FIELD ((jfieldID)0x2)

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int attaches;
static jobject attach_group;
static pthread_t delivery_thread;
static int frames; // local frames pushed and not popped

static jclass find_class(JNIEnv *env, const char *name)
{
	return (jclass)0x1;
}

static jfieldID get_static_field_id(JNIEnv *env, jclass class, const char *name, const char *sig)
{
	return !strcmp(name, "mainThreadGroup") && !strcmp(sig, "Ljava/lang/ThreadGroup;") ? GROUP_FIELD : NULL;
}

static jobject get_static_object_field(JNIEnv *env, jclass class, jfieldID field)
{
	return field == GROUP_FIELD ? MAIN_GROUP : NULL;
}

static jobject new_global_ref(JNIEnv *env, jobject object)
{
	return object;
}

static void delete_local_ref(JNIEnv *env, jobject object) {}

static jint push_local_frame(JNIEnv *env, jint capacity)
{
	frames++;
	return JNI_OK;
}

static jobject pop_local_frame(JNIEnv *env, jobject result)
{
	frames--;
	return NULL;
}

static const struct JNINativeInterface_ env_functions = {
	.FindClass = find_class,
	.GetStaticFieldID = get_static_field_id,
	.GetStaticObjectField = get_static_object_field,
	.NewGlobalRef = new_global_ref,
	.DeleteLocalRef = delete_local_ref,
	.PushLocalFrame = push_local_frame,
	.PopLocalFrame = pop_local_frame,
};
static JNIEnv caller_env = &env_functions, thread_env = &env_functions;

static jint attach_as_daemon(JavaVM *vm, void **env, void *args)
{
	attaches++;
	attach_group = ((JavaVMAttachArgs *)args)->group;
	delivery_thread = pthread_self();
	*env = &thread_env;
	return JNI_OK;
}

static const struct JNIInvokeInterface_ vm_functions = {.AttachCurrentThreadAsDaemon = attach_as_daemon};
static JavaVM vm = &vm_functions;
JavaVM *jvm = &vm;

static int exception_checks; // exit_on_exception_of calls
static struct atl_app *checked_app;

void exit_on_exception_of(JNIEnv *env, struct atl_app *app)
{
	exception_checks++;
	checked_app = app;
}

#if ATL_ONE_PROCESS
bool art_thread_is_stopping(void)
{
	return false;
}
#endif

// never read
#define APP(name) ((struct atl_app *)(uintptr_t)(0x1000 + (name)))

struct test_job {
	struct atl_device_delivery_job job;
	char name; // its runs log it, its free the upper case
	int runs;
	bool freed;
	bool of_no_app;
	bool gated; // its run waits while the gate is closed
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t changed = PTHREAD_COND_INITIALIZER;
static char order[64];
static bool gate_closed, gated_running;

static void log_event(char c)
{
	size_t n = strlen(order);
	if (n + 1 == sizeof(order)) {
		printf("FAIL: runs past the expected ones: %s\n", order);
		exit(1);
	}
	order[n] = c;
}

// at each run's and free's start: the ones before it each got their exception check
static void on_thread(JNIEnv *env, const struct test_job *job)
{
	static int calls;
	static struct atl_app *last_app;
	check(exception_checks == calls++, "an exception check after each run and free");
	check(checked_app == last_app, "an exception is the app's whose job ran, also after a free");
	last_app = job->of_no_app ? NULL : APP(job->name);
	check(env == &thread_env, "a run gets the delivery thread's env");
	check(pthread_equal(pthread_self(), delivery_thread), "a run is on the delivery thread");
	check(frames == 1, "a run has a local frame of its own");
}

static void run(JNIEnv *env, struct atl_device_delivery_job *job)
{
	struct test_job *t = (struct test_job *)job;
	on_thread(env, t);
	pthread_mutex_lock(&lock);
	check(!t->freed, "no run after the free");
	t->runs++;
	log_event(t->name);
	if (t->gated) {
		gated_running = true;
		pthread_cond_broadcast(&changed);
		while (gate_closed)
			pthread_cond_wait(&changed, &lock);
		gated_running = false;
	}
	pthread_cond_broadcast(&changed);
	pthread_mutex_unlock(&lock);
}

static void free_job(JNIEnv *env, struct atl_device_delivery_job *job)
{
	struct test_job *t = (struct test_job *)job;
	on_thread(env, t);
	pthread_mutex_lock(&lock);
	t->freed = true;
	memset(job, 0xff, sizeof(*job)); // as after free()
	log_event(t->name - 'a' + 'A');
	pthread_cond_broadcast(&changed);
	pthread_mutex_unlock(&lock);
}

static struct test_job a = {.name = 'a', .gated = true}, b = {.name = 'b'}, c = {.name = 'c', .of_no_app = true},
                       d = {.name = 'd'}, e = {.name = 'e'}, z = {.name = 'z'};

// with the gate closed: the gated job a runs, and the delivery thread waits inside it
static void hold(void)
{
	pthread_mutex_lock(&lock);
	gate_closed = true;
	pthread_mutex_unlock(&lock);
	atl_device_delivery_signal(&a.job);
	pthread_mutex_lock(&lock);
	while (!gated_running)
		pthread_cond_wait(&changed, &lock);
	pthread_mutex_unlock(&lock);
}

// opens the gate and waits for z's next run, after everything signalled before it
static void release_and_fence(void)
{
	pthread_mutex_lock(&lock);
	int runs = z.runs;
	gate_closed = false;
	pthread_cond_broadcast(&changed);
	pthread_mutex_unlock(&lock);
	atl_device_delivery_signal(&z.job);
	pthread_mutex_lock(&lock);
	while (z.runs == runs)
		pthread_cond_wait(&changed, &lock);
	pthread_mutex_unlock(&lock);
}

int main(void)
{
	alarm(30);
	struct test_job *jobs[] = {&a, &b, &c, &d, &e, &z};
	for (size_t i = 0; i < sizeof(jobs) / sizeof(*jobs); i++)
		atl_device_delivery_init(&caller_env, &jobs[i]->job, jobs[i]->of_no_app ? NULL : APP(jobs[i]->name), run);

	hold();
	atl_device_delivery_signal(&b.job);
	atl_device_delivery_signal(&c.job);
	atl_device_delivery_signal(&b.job);
	atl_device_delivery_signal(&b.job);
	atl_device_delivery_signal(&a.job);
	release_and_fence();
	check(!strcmp(order, "abcaz"), "runs in signal order: b once for three signals, a again for one during its run");
	check(b.runs == 1, "one run for the signals before it starts");

	memset(order, 0, sizeof(order));
	hold();
	atl_device_delivery_signal(&d.job);
	atl_device_delivery_free(&d.job, free_job);
	atl_device_delivery_free(&a.job, free_job);
	atl_device_delivery_free(&e.job, free_job);
	release_and_fence();
	check(!strcmp(order, "aDAEz"), "a free takes a queued run's place and follows a run in progress");
	check(d.runs == 0 && d.freed && a.freed && e.freed && e.runs == 0, "freed jobs: no run after the free");

	check(attaches == 1, "one attach");
	check(attach_group == MAIN_GROUP, "attached in ThreadGroup.mainThreadGroup, no app's");
	if (failures)
		printf("order: %s\n", order);
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
