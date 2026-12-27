/* SPDX-License-Identifier: MIT */
#include <art_embedder.h>
#include <stdlib.h>

#include "src/slots/loop.h"
#include "jni_calls.h"

#include "defines.h"
#include "util.h"
#include "generated_headers/android_os_MessageQueue.h"

/* One of the two is set. The platform owns a main loop. */
struct message_queue {
	struct loop_main *main;
	struct loop_worker *worker;
};

JNIEXPORT jlong JNICALL Java_android_os_MessageQueue_nativeInit(JNIEnv *env, jclass class)
{
	struct message_queue *queue = calloc(1, sizeof(*queue));
	if (!queue) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_OutOfMemoryError), NULL);
		return 0;
	}
	queue->main = loop_main_current();
	if (!queue->main)
		queue->worker = loop_worker_new();
	return _INTPTR(queue);
}

JNIEXPORT void JNICALL Java_android_os_MessageQueue_nativeDestroy(JNIEnv *env, jclass class, jlong ptr)
{
	struct message_queue *queue = _PTR(ptr);
	if (queue->worker)
		loop_worker_free(queue->worker);
	free(queue);
}

JNIEXPORT jboolean JNICALL Java_android_os_MessageQueue_nativePollOnce(JNIEnv *env, jclass class, jlong ptr, jint timeout_ms,
                                                                       jboolean may_give_way)
{
	struct message_queue *queue = _PTR(ptr);
	if (queue->worker) {
		// before the wait too: a wake for the wait before this one may have been the only one
		if (ATL_ONE_PROCESS && art_thread_is_stopping())
			return JNI_TRUE;
		loop_worker_poll(queue->worker, timeout_ms);
		return ATL_ONE_PROCESS && art_thread_is_stopping();
	}
	if (timeout_ms == 0)
		return may_give_way && loop_main_yield(queue->main);
	if (timeout_ms > 0)
		loop_main_schedule(queue->main, timeout_ms);
	return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_android_os_MessageQueue_nativeWake(JNIEnv *env, jclass class, jlong ptr)
{
	struct message_queue *queue = _PTR(ptr);
	if (queue->main)
		loop_main_wake(queue->main);
	else
		loop_worker_wake(queue->worker);
}

JNIEXPORT jboolean JNICALL Java_android_os_MessageQueue_nativeIsPolling(JNIEnv *env, jclass class, jlong ptr)
{
	struct message_queue *queue = _PTR(ptr);
	return queue->worker && loop_worker_is_idling(queue->worker);
}

struct loop_main *prepare_main_looper(JNIEnv *env)
{
	struct loop_main *loop = loop_main_prepare();
	jc_Looper_prepareMainLooper(env);
	exit_on_exception(env);
	return loop;
}
