/* SPDX-License-Identifier: MIT */
/* The delivery threads on a fake VM: one per app, attached once as a daemon in the app's group, and
 * one of no app in atl_no_app_group; every run in a local frame, in signal order, followed by the
 * exception check of its thread; one run for the signals before it starts, another for one during it.
 * An app that hangs holds up no other. After an app's end its runs are skipped, every free still
 * comes once, and its thread goes; also when it never attached. */

#include <jni.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/api-impl-jni/util.h"
#include "src/shared/app.h"
#include "src/shared/device_delivery.h"

static atomic_int failures;

static void check_at(int line, bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: line %d: %s\n", line, what);
	}
}
#define CHECK(condition) check_at(__LINE__, condition, #condition)

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t changed = PTHREAD_COND_INITIALIZER;

static atomic_int attaches, detaches, refusals;
static jobject refused_group; // no thread attaches to it
static __thread JNIEnv thread_env;
static __thread jobject thread_group;
static __thread int frames;
static __thread int unchecked; // runs and frees since the last exception check

static jint push_local_frame(JNIEnv *env, jint capacity)
{
	frames++;
	return JNI_OK;
}

static jobject pop_local_frame(JNIEnv *env, jobject result)
{
	CHECK(!unchecked);
	frames--;
	return NULL;
}

static const struct JNINativeInterface_ env_functions = {.PushLocalFrame = push_local_frame, .PopLocalFrame = pop_local_frame};

static jint attach_as_daemon(JavaVM *vm, void **env, void *data)
{
	JavaVMAttachArgs *args = data;
	CHECK(!strcmp(args->name, "atl-device"));
	pthread_mutex_lock(&lock);
	bool refused = args->group == refused_group;
	refusals += refused;
	pthread_cond_broadcast(&changed);
	pthread_mutex_unlock(&lock);
	if (refused)
		return JNI_ERR;
	attaches++;
	thread_group = args->group;
	thread_env = &env_functions;
	*env = &thread_env;
	return JNI_OK;
}

static jint detach(JavaVM *vm)
{
	CHECK(thread_group && !frames);
	pthread_mutex_lock(&lock);
	detaches++;
	pthread_cond_broadcast(&changed);
	pthread_mutex_unlock(&lock);
	return JNI_OK;
}

static const struct JNIInvokeInterface_ vm_functions = {.AttachCurrentThreadAsDaemon = attach_as_daemon, .DetachCurrentThread = detach};
static JavaVM vm = &vm_functions;
JavaVM *jvm = &vm;
jobject atl_no_app_group = (jobject)"no app";

static struct atl_app *current;

struct atl_app *atl_app_current(void)
{
	return current;
}

bool atl_app_has_ended(struct atl_app *app)
{
	return app->outcome != 0;
}

void exit_on_exception(JNIEnv *env)
{
	unchecked = 0;
}

struct test_job {
	struct atl_device_delivery_job job;
	jobject group; // its thread's
	char name;     // its runs log it, its free the upper case
	int runs, frees;
	bool in_app; // as its free was told
	bool gated;  // its run waits while the gate is closed
};

static char order[64];
static bool gate_closed, gated_running;

static void log_event(char c)
{
	size_t n = strlen(order);
	if (c && n + 1 < sizeof(order))
		order[n] = c;
}

static void run(JNIEnv *env, struct atl_device_delivery_job *job)
{
	struct test_job *t = (struct test_job *)job;
	CHECK(env == &thread_env && thread_group == t->group && frames == 1);
	unchecked++;
	pthread_mutex_lock(&lock);
	CHECK(!t->frees);
	t->runs++;
	log_event(t->name);
	gated_running |= t->gated;
	pthread_cond_broadcast(&changed);
	while (t->gated && gate_closed)
		pthread_cond_wait(&changed, &lock);
	pthread_mutex_unlock(&lock);
}

static void free_job(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app)
{
	struct test_job *t = (struct test_job *)job;
	CHECK(env == &thread_env && thread_group == (in_app ? t->group : atl_no_app_group) && frames == 1);
	unchecked++;
	pthread_mutex_lock(&lock);
	memset(job, 0xff, sizeof(*job)); // as after free()
	t->frees++;
	t->in_app = in_app;
	if (t->name)
		log_event(t->name - 'a' + 'A');
	pthread_cond_broadcast(&changed);
	pthread_mutex_unlock(&lock);
}

static void wait_for(int *count, int n)
{
	pthread_mutex_lock(&lock);
	while (*count < n)
		pthread_cond_wait(&changed, &lock);
	pthread_mutex_unlock(&lock);
}

static void wait_detaches(int n)
{
	pthread_mutex_lock(&lock);
	while (detaches < n)
		pthread_cond_wait(&changed, &lock);
	pthread_mutex_unlock(&lock);
}

static struct atl_app *new_app(const char *group)
{
	struct atl_app *app = calloc(1, sizeof(*app));
	app->group = (jobject)group;
	app->package = (char *)group;
	return app;
}

static struct test_job *new_job(struct atl_app *app, char name)
{
	struct test_job *t = calloc(1, sizeof(*t));
	t->name = name;
	t->group = app ? app->group : atl_no_app_group;
	atl_device_delivery_init(&t->job, app, run);
	return t;
}

static void close_gate(struct test_job *gated)
{
	pthread_mutex_lock(&lock);
	gate_closed = gated->gated = true;
	gated_running = false;
	pthread_mutex_unlock(&lock);
	atl_device_delivery_signal(&gated->job);
	pthread_mutex_lock(&lock);
	while (!gated_running)
		pthread_cond_wait(&changed, &lock);
	pthread_mutex_unlock(&lock);
}

static void open_gate(void)
{
	pthread_mutex_lock(&lock);
	gate_closed = false;
	pthread_cond_broadcast(&changed);
	pthread_mutex_unlock(&lock);
}

static void end(struct atl_app *app)
{
	app->outcome = 1;
	atl_device_delivery_end(app);
}

static void test_order(void)
{
	struct atl_app *app = new_app("order");
	int attached = attaches;
	CHECK(atl_device_delivery_over(app));
	struct test_job *a = new_job(app, 'a'), *b = new_job(app, 'b'), *c = new_job(app, 'c'), *z = new_job(app, 'z');
	CHECK(!atl_device_delivery_over(app));
	close_gate(a);
	atl_device_delivery_signal(&b->job);
	atl_device_delivery_signal(&c->job);
	atl_device_delivery_signal(&b->job);
	atl_device_delivery_signal(&a->job);
	atl_device_delivery_signal(&z->job);
	open_gate();
	wait_for(&z->runs, 1);
	CHECK(!strcmp(order, "abcaz")); // b once for its two signals, a again for one during its run

	memset(order, 0, sizeof(order));
	close_gate(a);
	atl_device_delivery_signal(&b->job);
	atl_device_delivery_free(&b->job, free_job);
	atl_device_delivery_free(&a->job, free_job);
	atl_device_delivery_free(&c->job, free_job);
	atl_device_delivery_signal(&z->job);
	open_gate();
	wait_for(&z->runs, 2);
	CHECK(!strcmp(order, "aBACz")); // b's free takes its queued run's place
	CHECK(attaches == attached + 1 && a->in_app && b->in_app && c->in_app);
	memset(order, 0, sizeof(order));
	int detached = detaches;
	end(app);
	wait_detaches(detached + 1);
	CHECK(atl_device_delivery_over(app));
}

static void test_apps(void)
{
	struct atl_app *one = new_app("one"), *two = new_app("two");
	int attached = attaches, detached = detaches;
	struct test_job *hangs = new_job(one, 0), *queued = new_job(one, 0), *freed = new_job(one, 0), *late = new_job(one, 0);
	struct test_job *other = new_job(two, 0), *of_none = new_job(NULL, 0);
	current = two;
	struct test_job *of_caller = calloc(1, sizeof(*of_caller));
	of_caller->group = two->group;
	atl_device_delivery_init(&of_caller->job, NULL, run);
	current = NULL;

	close_gate(hangs);
	atl_device_delivery_signal(&other->job);
	atl_device_delivery_signal(&of_caller->job);
	atl_device_delivery_signal(&of_none->job);
	wait_for(&other->runs, 1);
	wait_for(&of_caller->runs, 1);
	wait_for(&of_none->runs, 1);
	CHECK(attaches == attached + 2); // of_none's thread is there since the race

	atl_device_delivery_signal(&queued->job);
	atl_device_delivery_free(&freed->job, free_job);
	end(one);
	CHECK(detaches == detached && !freed->frees); // one still hangs
	open_gate();
	wait_detaches(detached + 1);
	CHECK(!queued->runs && freed->frees == 1 && freed->in_app);

	atl_device_delivery_signal(&late->job);
	atl_device_delivery_free(&late->job, free_job);
	wait_for(&late->frees, 1);
	CHECK(!late->runs && !late->in_app);
	struct test_job *made_late = new_job(one, 0);
	atl_device_delivery_signal(&made_late->job);
	atl_device_delivery_free(&made_late->job, free_job);
	wait_for(&made_late->frees, 1);
	CHECK(!made_late->runs && !made_late->in_app);

	atl_device_delivery_signal(&other->job);
	wait_for(&other->runs, 2);
	struct atl_app *unused = new_app("unused");
	end(unused); // starts no thread
	struct test_job *after = new_job(unused, 0);
	atl_device_delivery_free(&after->job, free_job);
	wait_for(&after->frees, 1);
	CHECK(!after->in_app && attaches == attached + 2 && detaches == detached + 1);
}

static void refuse(jobject group)
{
	pthread_mutex_lock(&lock);
	refused_group = group;
	pthread_mutex_unlock(&lock);
}

static void test_refused(void)
{
	struct atl_app *app = new_app("refused");
	int refused = refusals;
	refuse(app->group);
	struct test_job *signalled = new_job(app, 0), *freed = new_job(app, 0);
	atl_device_delivery_signal(&signalled->job);
	atl_device_delivery_free(&freed->job, free_job);
	wait_for(&freed->frees, 1);
	atl_device_delivery_signal(&signalled->job); // the refusal cleared the first one's mark or came before it
	atl_device_delivery_free(&signalled->job, free_job);
	wait_for(&signalled->frees, 1);
	CHECK(refusals == refused + 1 && !signalled->runs && !freed->in_app && !signalled->in_app);
}

// the first job of no app: its thread is refused, a later free starts it again
static void test_refused_outside(void)
{
	refuse(atl_no_app_group);
	struct test_job *signalled = new_job(NULL, 0);
	atl_device_delivery_signal(&signalled->job);
	pthread_mutex_lock(&lock);
	while (!refusals)
		pthread_cond_wait(&changed, &lock);
	pthread_mutex_unlock(&lock);
	CHECK(!signalled->runs);
	refuse(NULL);
	for (int runs = 0; !runs; usleep(1000)) { // the refused thread may still be on its way out
		atl_device_delivery_free(&new_job(NULL, 0)->job, free_job);
		pthread_mutex_lock(&lock);
		runs = signalled->runs;
		pthread_mutex_unlock(&lock);
	}
}

#define ROUNDS 2000

static struct {
	pthread_barrier_t start, stop;
	struct atl_app *app;
	struct test_job *jobs[3];
} race;

static void *race_thread(void *data)
{
	int n = (int)(long)data;
	for (int i = 0; i < ROUNDS; i++) {
		pthread_barrier_wait(&race.start);
		if (n == 2) {
			end(race.app);
		} else {
			struct test_job *t = race.jobs[n];
			atl_device_delivery_init(&t->job, race.app, run);
			atl_device_delivery_signal(&t->job);
			atl_device_delivery_free(&t->job, free_job);
		}
		pthread_barrier_wait(&race.stop);
	}
	return NULL;
}

// first, so that the thread of no app starts in it
static void test_race(void)
{
	pthread_t threads[3];
	pthread_barrier_init(&race.start, NULL, 4);
	pthread_barrier_init(&race.stop, NULL, 4);
	for (long i = 0; i < 3; i++)
		pthread_create(&threads[i], NULL, race_thread, (void *)i);
	static char groups[ROUNDS];
	for (int i = 0; i < ROUNDS; i++) {
		race.app = new_app(&groups[i]);
		race.app->package = "race";
		for (int j = 0; j < 2; j++) {
			race.jobs[j] = calloc(1, sizeof(struct test_job));
			race.jobs[j]->group = race.app->group;
		}
		refuse(i % 3 ? NULL : race.app->group);
		pthread_barrier_wait(&race.start);
		pthread_barrier_wait(&race.stop);
		for (int j = 0; j < 2; j++) {
			wait_for(&race.jobs[j]->frees, 1);
			CHECK(race.jobs[j]->frees == 1);
		}
	}
	for (int i = 0; i < 3; i++)
		pthread_join(threads[i], NULL);
	wait_detaches(attaches - 1); // all but the thread of no app
	CHECK(refusals);
}

int main(void)
{
	alarm(60);
	test_refused_outside();
	test_race();
	test_order();
	test_apps();
	test_refused();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
