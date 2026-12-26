/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdio.h>

#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "device_delivery.h"

#define LOCAL_REFS 16 // a frame's capacity; a run may make more

static pthread_mutex_t start_lock = PTHREAD_MUTEX_INITIALIZER;
static bool started;
static jobject group; // ThreadGroup.mainThreadGroup: its embedderTag names no app

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t wake = PTHREAD_COND_INITIALIZER;
static struct atl_device_delivery_job *head, *tail;

// under lock
static void queue(struct atl_device_delivery_job *job)
{
	job->queued = true;
	if (tail)
		tail->next = job;
	else
		head = job;
	tail = job;
	pthread_cond_signal(&wake);
}

static void *deliver(void *data)
{
	// an explicit group: with none, hosts of one app (atl_app_take_attaches) would give it theirs
	JavaVMAttachArgs args = {.version = JNI_VERSION_1_6, .name = "atl-device", .group = group};
	JNIEnv *env;
	// (void *): ART's jni.h takes JNIEnv **, the JDK's void **
	if ((*jvm)->AttachCurrentThreadAsDaemon(jvm, (void *)&env, &args) != JNI_OK) {
		fprintf(stderr, "device: the delivery thread can't attach to the VM\n");
		return NULL;
	}
	pthread_mutex_lock(&lock);
	for (;;) {
		while (!head)
			pthread_cond_wait(&wake, &lock);
		struct atl_device_delivery_job *job = head;
		head = job->next;
		if (!head)
			tail = NULL;
		job->next = NULL;
		job->queued = false;
		void (*free_job)(JNIEnv *env, struct atl_device_delivery_job *job) = job->free_job;
		struct atl_app *app = job->app; // free_job frees the job
		pthread_mutex_unlock(&lock);
		(*env)->PushLocalFrame(env, LOCAL_REFS);
		if (free_job)
			free_job(env, job);
		else
			job->run(env, job);
		exit_on_exception_of(env, app);
		(*env)->PopLocalFrame(env, NULL);
		pthread_mutex_lock(&lock);
	}
	return NULL;
}

void atl_device_delivery_init(JNIEnv *env, struct atl_device_delivery_job *job, struct atl_app *app,
                              void (*run)(JNIEnv *env, struct atl_device_delivery_job *job))
{
	*job = (struct atl_device_delivery_job){.run = run, .app = app};
	pthread_mutex_lock(&start_lock);
	if (!started) {
		started = true;
		jobject main_group = jc_get_ThreadGroup_mainThreadGroup(env);
		group = (*env)->NewGlobalRef(env, main_group);
		(*env)->DeleteLocalRef(env, main_group);
		pthread_t thread;
		if (pthread_create(&thread, NULL, deliver, NULL))
			fprintf(stderr, "device: no delivery thread\n");
		else
			pthread_detach(thread);
	}
	pthread_mutex_unlock(&start_lock);
}

void atl_device_delivery_signal(struct atl_device_delivery_job *job)
{
	pthread_mutex_lock(&lock);
	if (!job->queued)
		queue(job);
	pthread_mutex_unlock(&lock);
}

void atl_device_delivery_free(struct atl_device_delivery_job *job,
                              void (*free_job)(JNIEnv *env, struct atl_device_delivery_job *job))
{
	pthread_mutex_lock(&lock);
	job->free_job = free_job;
	if (!job->queued)
		queue(job);
	pthread_mutex_unlock(&lock);
}
