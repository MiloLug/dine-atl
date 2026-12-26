/* SPDX-License-Identifier: MIT */
#ifndef SHARED_DEVICE_DELIVERY_H
#define SHARED_DEVICE_DELIVERY_H

#include <jni.h>
#include <stdbool.h>

struct atl_app;

/* The device slot's delivery thread: the one thread that takes device events to Java, attached to
 * the VM in no app's thread group. Backend threads never touch JNI: they fill shared code's
 * buffers, and shared code signals a job, which this thread runs. */

struct atl_device_delivery_job {
	void (*run)(JNIEnv *env, struct atl_device_delivery_job *job);
	struct atl_app *app;
	// the delivery's, under its lock
	struct atl_device_delivery_job *next;
	bool queued;
	void (*free_job)(JNIEnv *env, struct atl_device_delivery_job *job);
};

/* Readies job: after a signal, run(env, job) runs on the delivery thread, in a JNI local frame of
 * its own; an exception it leaves is app's (exit_on_exception_of). The first call starts the thread. On
 * a thread attached to the VM. */
void atl_device_delivery_init(JNIEnv *env, struct atl_device_delivery_job *job, struct atl_app *app,
                              void (*run)(JNIEnv *env, struct atl_device_delivery_job *job));
/* A run of job comes; one run serves every signal before it starts. Any thread; never waits on
 * Java. */
void atl_device_delivery_signal(struct atl_device_delivery_job *job);
/* job runs no more: free_job(env, job) runs on the delivery thread once a run in progress ended,
 * to delete the job's global refs and the job. No signal may follow this call. Any thread. */
void atl_device_delivery_free(struct atl_device_delivery_job *job,
                              void (*free_job)(JNIEnv *env, struct atl_device_delivery_job *job));

#endif
