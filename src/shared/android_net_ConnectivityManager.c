/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_net_ConnectivityManager.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "connectivity_service.h"
#include "device_delivery.h"
#include "device_hooks.h"

JNIEXPORT void JNICALL Java_android_net_ConnectivityManager_nativeGetNetwork(JNIEnv *env, jclass class, jobject out)
{
	struct device_network network;
	atl_device_connectivity_get(&network);
	network.interface[sizeof(network.interface) - 1] = '\0';
	jstring iface = _JSTRING(network.interface);
	if (!iface)
		return;
	jc_set_ConnectivityManager_DeviceNetwork_connected(env, out, network.connected);
	jc_set_ConnectivityManager_DeviceNetwork_validated(env, out, network.validated);
	jc_set_ConnectivityManager_DeviceNetwork_metered(env, out, network.metered);
	jc_set_ConnectivityManager_DeviceNetwork_restricted(env, out, network.restricted);
	jc_set_ConnectivityManager_DeviceNetwork_transports(env, out, network.transports);
	jc_set_ConnectivityManager_DeviceNetwork_iface(env, out, iface);
	jc_set_ConnectivityManager_DeviceNetwork_id(env, out, network.id);
	(*env)->DeleteLocalRef(env, iface);
}

/* An app's ConnectivityManager's watch: each network change runs its networkChanged on the delivery
 * thread, and its app's end its appEnded. */
struct java_watch {
	struct atl_device_delivery_job job;
	jobject manager;
};

static void network_changed(JNIEnv *env, struct atl_device_delivery_job *job)
{
	jobject manager = ((struct java_watch *)job)->manager;
	jc_ConnectivityManager_networkChanged(env, manager);
}

static void free_java_watch(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app)
{
	struct java_watch *java_watch = (struct java_watch *)job;
	jobject manager = java_watch->manager;
	if (in_app)
		jc_ConnectivityManager_appEnded(env, manager);
	_UNREF(manager);
	free(java_watch);
}

static void signal_watch(void *owner)
{
	atl_device_delivery_signal(&((struct java_watch *)owner)->job);
}

static void release_watch(void *owner)
{
	atl_device_delivery_free(&((struct java_watch *)owner)->job, free_java_watch);
}

JNIEXPORT jboolean JNICALL Java_android_net_ConnectivityManager_nativeWatch(JNIEnv *env, jclass class, jobject record, jobject manager)
{
	struct java_watch *java_watch = calloc(1, sizeof(*java_watch));
	if (!java_watch)
		abort();
	struct atl_app *app = _PTR(jc_get_ATLLoadedApp_native_app(env, record));
	atl_device_delivery_init(&java_watch->job, app, network_changed);
	java_watch->manager = _REF(manager);
	bool watched = connectivity_service_watch(app, signal_watch, release_watch, java_watch);
	if (!watched)
		release_watch(java_watch);
	return watched;
}
