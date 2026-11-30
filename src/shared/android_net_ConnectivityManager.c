#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_net_ConnectivityManager.h"
#include "src/api-impl-jni/util.h"

#include "connectivity_service.h"
#include "device_delivery.h"
#include "device_hooks.h"

JNIEXPORT void JNICALL Java_android_net_ConnectivityManager_nativeGetNetwork(JNIEnv *env, jclass class, jobject out)
{
	struct device_network network;
	atl_device_connectivity_get(&network);
	network.interface[sizeof(network.interface) - 1] = '\0';
	jstring iface = _JSTRING(network.interface);
	_SET_BOOL_FIELD(out, "connected", network.connected);
	_SET_BOOL_FIELD(out, "validated", network.validated);
	_SET_BOOL_FIELD(out, "metered", network.metered);
	_SET_BOOL_FIELD(out, "restricted", network.restricted);
	_SET_INT_FIELD(out, "transports", network.transports);
	_SET_OBJ_FIELD(out, "iface", "Ljava/lang/String;", iface);
	_SET_INT_FIELD(out, "id", network.id);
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
	(*env)->CallVoidMethod(env, manager, _METHOD_OF(manager, "networkChanged", "()V"));
}

static void free_java_watch(JNIEnv *env, struct atl_device_delivery_job *job)
{
	struct java_watch *java_watch = (struct java_watch *)job;
	jobject manager = java_watch->manager;
	(*env)->CallVoidMethod(env, manager, _METHOD_OF(manager, "appEnded", "()V"));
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

JNIEXPORT void JNICALL Java_android_net_ConnectivityManager_nativeWatch(JNIEnv *env, jclass class, jobject record, jobject manager)
{
	struct java_watch *java_watch = calloc(1, sizeof(*java_watch));
	if (!java_watch)
		abort();
	atl_device_delivery_init(env, &java_watch->job, network_changed);
	java_watch->manager = _REF(manager);
	struct atl_app *app = _PTR(_GET_LONG_FIELD(record, "native_app"));
	connectivity_service_watch(app, signal_watch, release_watch, java_watch);
}
