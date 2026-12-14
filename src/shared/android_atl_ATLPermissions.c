#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLPermissions.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/device.h"
#include "src/slots/loop.h"

#include "access_service.h"
#include "device_hooks.h"
#include "permissions_reset.h"
#include "upcall.h"

_Static_assert(DEVICE_ACCESS_LOCATION == android_atl_ATLPermissions_KIND_LOCATION && DEVICE_ACCESS_MOTION == android_atl_ATLPermissions_KIND_MOTION &&
                   DEVICE_ACCESS_MICROPHONE == android_atl_ATLPermissions_KIND_MICROPHONE && DEVICE_ACCESS_KINDS == android_atl_ATLPermissions_KINDS,
               "ATLPermissions' KIND_* are the slot's");
_Static_assert(DEVICE_ACCESS_UNDETERMINED == android_atl_ATLPermissions_ACCESS_UNDETERMINED && DEVICE_ACCESS_DENIED == android_atl_ATLPermissions_ACCESS_DENIED &&
                   DEVICE_ACCESS_REDUCED == android_atl_ATLPermissions_ACCESS_REDUCED && DEVICE_ACCESS_GRANTED == android_atl_ATLPermissions_ACCESS_GRANTED,
               "ATLPermissions' ACCESS_* are the slot's");

// no JNI reference: done and release may run on UIKit's thread, which never enters the VM
struct access_wait {
	struct atl_app *app;
	int id;
};

JNIEXPORT jint JNICALL Java_android_atl_ATLPermissions_nativeAccess(JNIEnv *env, jclass class, jint kind)
{
	return atl_device_access_get(kind);
}

static void deliver(void *data)
{
	struct access_wait *wait = data;
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4); // posted callbacks run in the base JNI frame, which never pops
	jclass class = (*env)->FindClass(env, "android/atl/ATLPermissions");
	(*env)->CallStaticVoidMethod(env, class, _STATIC_METHOD(class, "accessDone", "(I)V"), wait->id);
	exit_on_exception(env);
	(*env)->PopLocalFrame(env, NULL);
	free(wait);
}

static void done(void *owner)
{
	struct access_wait *wait = owner;
	if (!loop_main_post(atl_app_loop(wait->app), deliver, wait))
		free(wait);
}

JNIEXPORT void JNICALL Java_android_atl_ATLPermissions_nativeAccessWait(JNIEnv *env, jclass class, jlong app, jint kind, jint id)
{
	struct access_wait *wait = malloc(sizeof(*wait));
	if (!wait)
		abort();
	*wait = (struct access_wait){.app = _PTR(app), .id = id};
	access_service_wait(wait->app, kind, done, free, wait);
}

/* Temporary (:=general-todo::DINE-18=:) */
JNIEXPORT jstring JNICALL Java_android_atl_ATLPermissions_nativeResetMarker(JNIEnv *env, jclass class)
{
	return _JSTRING(ATL_PERMISSIONS_RESET_MARKER);
}
