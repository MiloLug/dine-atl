/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>

#include "src/api-impl-jni/util.h"

#include "app.h"
#include "app_end.h"
#include "device_delivery.h"

#define LOCAL_REFS   16 // a frame's capacity; a run may make more
#define THREAD_STACK (2 * 1024 * 1024) // a Java thread's 1 MiB and what ART adds to it

struct device_delivery {
	struct atl_app *app; // NULL: jobs of no app, and the frees of ended ones
	pthread_mutex_t lock;
	pthread_cond_t wake;
	struct atl_device_delivery_job *head, *tail;
	bool ending; // the thread goes once the queue is empty
	bool gone;   // no thread takes a job any more
};

/* Covers app->delivery and the start of the threads; a delivery's lock may be taken under it, not
 * the other way round. Neither is held for a call into the VM or a service. */
static pthread_mutex_t start_lock = PTHREAD_MUTEX_INITIALIZER;
static struct device_delivery no_app = {.lock = PTHREAD_MUTEX_INITIALIZER, .wake = PTHREAD_COND_INITIALIZER};
static bool no_app_started;

// under the delivery's lock
static void queue(struct device_delivery *delivery, struct atl_device_delivery_job *job)
{
	job->queued = true;
	job->next = NULL;
	if (delivery->tail)
		delivery->tail->next = job;
	else
		delivery->head = job;
	delivery->tail = job;
	pthread_cond_signal(&delivery->wake);
}

static void *deliver(void *data);

static bool start_thread(struct device_delivery *delivery)
{
	pthread_attr_t attr;
	pthread_attr_init(&attr);
	pthread_attr_setstacksize(&attr, THREAD_STACK);
	pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
	pthread_t thread;
	int error = pthread_create(&thread, &attr, deliver, delivery);
	pthread_attr_destroy(&attr);
	return !error;
}

static void free_outside(struct atl_device_delivery_job *job)
{
	pthread_mutex_lock(&start_lock);
	if (!no_app_started)
		no_app_started = start_thread(&no_app);
	if (!no_app_started)
		fprintf(stderr, "device: no delivery thread, what an ended app had stays\n");
	pthread_mutex_unlock(&start_lock);
	pthread_mutex_lock(&no_app.lock);
	queue(&no_app, job);
	pthread_mutex_unlock(&no_app.lock);
}

// the app's thread didn't start: runs are dropped, frees go to the thread of no app
static void give_up(struct device_delivery *delivery)
{
	if (!atl_app_has_ended(delivery->app))
		fprintf(stderr, "device: no delivery thread for %s\n", delivery->app->package);
	struct atl_device_delivery_job *frees = NULL, **last = &frees;
	pthread_mutex_lock(&delivery->lock);
	delivery->gone = true;
	for (struct atl_device_delivery_job *job = delivery->head, *next; job; job = next) {
		next = job->next;
		if (job->free_job) {
			*last = job;
			last = &job->next;
		}
	}
	*last = NULL;
	delivery->head = delivery->tail = NULL;
	pthread_mutex_unlock(&delivery->lock);
	for (struct atl_device_delivery_job *next; frees; frees = next) {
		next = frees->next;
		free_outside(frees);
	}
}

static void *deliver(void *data)
{
	struct device_delivery *delivery = data;
	struct atl_app *app = delivery->app;
	JavaVMAttachArgs args = {.version = JNI_VERSION_1_6, .name = "atl-device", .group = app ? app->group : atl_no_app_group};
	JNIEnv *env;
	// (void *): ART's jni.h takes JNIEnv **, the JDK's void **
	if ((*jvm)->AttachCurrentThreadAsDaemon(jvm, (void *)&env, &args) != JNI_OK) {
		if (app) {
			give_up(delivery);
		} else {
			fprintf(stderr, "device: the delivery thread can't attach to the VM\n");
			pthread_mutex_lock(&start_lock);
			no_app_started = false; // the next free tries again
			pthread_mutex_unlock(&start_lock);
		}
		return NULL;
	}
	pthread_mutex_lock(&delivery->lock);
	for (;;) {
		while (!delivery->head && !delivery->ending)
			pthread_cond_wait(&delivery->wake, &delivery->lock);
		struct atl_device_delivery_job *job = delivery->head;
		if (!job)
			break;
		delivery->head = job->next;
		if (!delivery->head)
			delivery->tail = NULL;
		job->next = NULL;
		job->queued = false;
		void (*free_job)(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app) = job->free_job;
		bool in_app = job->delivery == delivery;
		pthread_mutex_unlock(&delivery->lock);
		(*env)->PushLocalFrame(env, LOCAL_REFS);
		if (free_job)
			free_job(env, job, in_app);
		else if (!app || !atl_app_has_ended(app))
			job->run(env, job);
		exit_on_exception(env);
		(*env)->PopLocalFrame(env, NULL);
		pthread_mutex_lock(&delivery->lock);
	}
	delivery->gone = true;
	pthread_mutex_unlock(&delivery->lock);
	(*jvm)->DetachCurrentThread(jvm);
	return NULL;
}

// under start_lock
static struct device_delivery *new_delivery(struct atl_app *app)
{
	struct device_delivery *delivery = calloc(1, sizeof(*delivery));
	if (!delivery)
		abort();
	delivery->app = app;
	pthread_mutex_init(&delivery->lock, NULL);
	pthread_cond_init(&delivery->wake, NULL);
	return delivery;
}

static struct device_delivery *delivery_of(struct atl_app *app)
{
	bool failed = false;
	pthread_mutex_lock(&start_lock);
	struct device_delivery *delivery = app ? app->delivery : &no_app;
	if (!app && !no_app_started) {
		no_app_started = start_thread(&no_app);
		if (!no_app_started)
			fprintf(stderr, "device: no delivery thread\n");
	} else if (!delivery) {
		delivery = app->delivery = new_delivery(app);
		failed = !start_thread(delivery);
	}
	pthread_mutex_unlock(&start_lock);
	if (failed)
		give_up(delivery);
	return delivery;
}

void atl_device_delivery_init(struct atl_device_delivery_job *job, struct atl_app *app,
                              void (*run)(JNIEnv *env, struct atl_device_delivery_job *job))
{
	*job = (struct atl_device_delivery_job){.run = run, .delivery = delivery_of(app ?: atl_app_current())};
}

void atl_device_delivery_signal(struct atl_device_delivery_job *job)
{
	struct device_delivery *delivery = job->delivery;
	pthread_mutex_lock(&delivery->lock);
	if (!job->queued && !delivery->gone)
		queue(delivery, job);
	pthread_mutex_unlock(&delivery->lock);
}

void atl_device_delivery_free(struct atl_device_delivery_job *job,
                              void (*free_job)(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app))
{
	struct device_delivery *delivery = job->delivery;
	pthread_mutex_lock(&delivery->lock);
	job->free_job = free_job;
	bool gone = delivery->gone;
	if (!gone && !job->queued)
		queue(delivery, job);
	pthread_mutex_unlock(&delivery->lock);
	if (gone)
		free_outside(job);
}

void atl_device_delivery_end(struct atl_app *app)
{
	pthread_mutex_lock(&start_lock);
	bool started = app->delivery;
	if (!started)
		app->delivery = new_delivery(app); // for a job that is made after this
	struct device_delivery *delivery = app->delivery;
	pthread_mutex_lock(&delivery->lock);
	delivery->ending = true;
	delivery->gone |= !started;
	pthread_cond_signal(&delivery->wake);
	pthread_mutex_unlock(&delivery->lock);
	pthread_mutex_unlock(&start_lock);
}

bool atl_device_delivery_over(struct atl_app *app)
{
	pthread_mutex_lock(&start_lock);
	struct device_delivery *delivery = app->delivery;
	pthread_mutex_unlock(&start_lock);
	if (!delivery)
		return true;
	pthread_mutex_lock(&delivery->lock);
	bool over = delivery->gone;
	pthread_mutex_unlock(&delivery->lock);
	return over;
}
