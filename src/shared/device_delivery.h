/* SPDX-License-Identifier: MIT */
#ifndef SHARED_DEVICE_DELIVERY_H
#define SHARED_DEVICE_DELIVERY_H

#include <jni.h>
#include <stdbool.h>

struct atl_app;
struct device_delivery;

/* The device slot's delivery threads: one per app that uses devices takes device events to its Java,
 * attached to the VM in the app's thread group. Backend threads never touch JNI: they fill shared
 * code's buffers, and shared code signals a job, which the app's delivery thread runs. */

struct atl_device_delivery_job {
	void (*run)(JNIEnv *env, struct atl_device_delivery_job *job);
	// the delivery's, under its lock
	struct device_delivery *delivery;
	struct atl_device_delivery_job *next;
	bool queued;
	void (*free_job)(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app);
};

/* Readies job: after a signal, run(env, job) runs on the delivery thread of app (NULL: the calling
 * thread's), in a JNI local frame of its own; an exception it leaves ends the app. No run comes once
 * the app has ended. The app's first job starts the thread. Any thread. */
void atl_device_delivery_init(struct atl_device_delivery_job *job, struct atl_app *app,
                              void (*run)(JNIEnv *env, struct atl_device_delivery_job *job));
/* A run of job comes; one run serves every signal before it starts. Any thread; never waits on
 * Java. */
void atl_device_delivery_signal(struct atl_device_delivery_job *job);
/* job runs no more: free_job(env, job, in_app) runs on the delivery thread once a run in progress
 * ended, to delete the job's global refs and the job. in_app false: the app's thread is gone, and
 * this is one of no app, where a call into the app's objects could wait for a left-over thread's lock
 * for good. With several apps in the process neither thread enters Java once the app has ended. No
 * signal may follow this call. Any thread. */
void atl_device_delivery_free(struct atl_device_delivery_job *job,
                              void (*free_job)(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app));
/* The app has ended: its thread goes once the jobs freed so far are. Waits for nothing. Any thread. */
void atl_device_delivery_end(struct atl_app *app);
/* No delivery thread of the app runs, or is still to attach. Any thread. */
bool atl_device_delivery_over(struct atl_app *app);

#endif
