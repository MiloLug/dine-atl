/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_location_LocationManager.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "device_delivery.h"
#include "device_hooks.h"
#include "location_service.h"

_Static_assert(android_location_LocationManager_PASSIVE_MASK == LOCATION_SERVICE_PASSIVE, "LocationManager.PASSIVE_MASK is the service's");
_Static_assert(android_location_LocationManager_TAKE_FIX == LOCATION_TAKE_FIX && android_location_LocationManager_TAKE_CHANGED == LOCATION_TAKE_CHANGED,
               "LocationManager.TAKE_* are the service's");
_Static_assert(android_location_LocationManager_HAS_ALTITUDE == DEVICE_FIX_ALTITUDE && android_location_LocationManager_HAS_SPEED == DEVICE_FIX_SPEED
                   && android_location_LocationManager_HAS_BEARING == DEVICE_FIX_BEARING && android_location_LocationManager_HAS_ACCURACY == DEVICE_FIX_ACCURACY
                   && android_location_LocationManager_HAS_VERTICAL_ACCURACY == DEVICE_FIX_VERTICAL_ACCURACY
                   && android_location_LocationManager_HAS_SPEED_ACCURACY == DEVICE_FIX_SPEED_ACCURACY
                   && android_location_LocationManager_HAS_BEARING_ACCURACY == DEVICE_FIX_BEARING_ACCURACY,
               "LocationManager.HAS_* are the device slot's");

/* A LocationManager Record's request: it signals the delivery thread, which calls the Record's post;
 * its release (a free, or its app's end) calls the Record's released there. */
struct java_record {
	struct atl_device_delivery_job job;
	jobject record;
};

static void post(JNIEnv *env, struct atl_device_delivery_job *job)
{
	jobject record = ((struct java_record *)job)->record;
	jc_LocationManager_Record_post(env, record);
}

static void free_java_record(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app)
{
	struct java_record *java_record = (struct java_record *)job;
	jobject record = java_record->record;
	// after the app's end this does nothing: the request stays until the run's memory is freed (:=multi-app::MA4=:)
	if (in_app)
		jc_LocationManager_Record_released(env, record);
	_UNREF(record);
	free(java_record);
}

static void signal_record(void *owner)
{
	atl_device_delivery_signal(&((struct java_record *)owner)->job);
}

static void release_record(void *owner)
{
	atl_device_delivery_free(&((struct java_record *)owner)->job, free_java_record);
}

static void fix_to_java(JNIEnv *env, int index, const struct device_location_fix *fix, jintArray ints, jdoubleArray doubles,
                        jfloatArray floats, jlongArray longs)
{
	jint i[] = {index, (jint)fix->has};
	jdouble d[] = {fix->latitude, fix->longitude, fix->altitude};
	jfloat f[] = {fix->speed, fix->bearing, fix->accuracy, fix->vertical_accuracy, fix->speed_accuracy, fix->bearing_accuracy};
	jlong l[] = {fix->time_ms, fix->elapsed_ns};
	(*env)->SetIntArrayRegion(env, ints, 0, 2, i);
	(*env)->SetDoubleArrayRegion(env, doubles, 0, 3, d);
	(*env)->SetFloatArrayRegion(env, floats, 0, 6, f);
	(*env)->SetLongArrayRegion(env, longs, 0, 2, l);
}

JNIEXPORT jint JNICALL Java_android_location_LocationManager_nativeProviderCount(JNIEnv *env, jclass class)
{
	const struct device_location_provider *providers;
	return atl_device_location_providers(&providers);
}

JNIEXPORT jstring JNICALL Java_android_location_LocationManager_nativeProvider(JNIEnv *env, jclass class, jint index, jintArray ints, jbooleanArray flags)
{
	const struct device_location_provider *providers;
	if (index < 0 || index >= atl_device_location_providers(&providers))
		return NULL;
	const struct device_location_provider *provider = &providers[index];
	jint i[] = {provider->accuracy, provider->power};
	jboolean b[] = {provider->requires_network, provider->requires_satellite, provider->requires_cell, provider->has_monetary_cost,
	                provider->supports_altitude, provider->supports_speed, provider->supports_bearing};
	(*env)->SetIntArrayRegion(env, ints, 0, 2, i);
	(*env)->SetBooleanArrayRegion(env, flags, 0, 7, b);
	return _JSTRING(provider->name);
}

JNIEXPORT jboolean JNICALL Java_android_location_LocationManager_nativeEnabled(JNIEnv *env, jclass class)
{
	return atl_device_location_enabled();
}

JNIEXPORT jboolean JNICALL Java_android_location_LocationManager_nativeLast(JNIEnv *env, jclass class, jint index, jintArray ints, jdoubleArray doubles,
                                                                           jfloatArray floats, jlongArray longs)
{
	struct device_location_fix fix;
	if (!atl_device_location_last(index, &fix))
		return false;
	fix_to_java(env, index, &fix, ints, doubles, floats, longs);
	return true;
}

JNIEXPORT jlong JNICALL Java_android_location_LocationManager_nativeRequest(JNIEnv *env, jclass class, jobject app, jobject record, jint mask, jlong interval_ms,
                                                                           jfloat distance_m, jboolean single, jboolean withheld)
{
	struct java_record *java_record = calloc(1, sizeof(*java_record));
	if (!java_record)
		abort();
	struct atl_app *native_app = _PTR(jc_get_ATLLoadedApp_native_app(env, app));
	atl_device_delivery_init(&java_record->job, native_app, post);
	java_record->record = _REF(record);
	struct location_request *request = location_service_request(native_app, (uint32_t)mask, interval_ms, distance_m, single, withheld,
	                                                            signal_record, release_record, java_record);
	if (!request) { // no release follows
		_UNREF(java_record->record);
		free(java_record);
	}
	return _INTPTR(request);
}

JNIEXPORT void JNICALL Java_android_location_LocationManager_nativeWithhold(JNIEnv *env, jclass class, jlong request, jboolean withheld)
{
	location_service_withhold(_PTR(request), withheld);
}

JNIEXPORT jint JNICALL Java_android_location_LocationManager_nativeTake(JNIEnv *env, jclass class, jlong request, jintArray ints, jdoubleArray doubles,
                                                                       jfloatArray floats, jlongArray longs)
{
	int index;
	struct device_location_fix fix;
	int got = location_service_take(_PTR(request), &index, &fix);
	if (got & LOCATION_TAKE_FIX)
		fix_to_java(env, index, &fix, ints, doubles, floats, longs);
	return got;
}

JNIEXPORT void JNICALL Java_android_location_LocationManager_nativePostFailed(JNIEnv *env, jclass class, jlong request)
{
	location_service_post_failed(_PTR(request));
}

JNIEXPORT void JNICALL Java_android_location_LocationManager_nativeFree(JNIEnv *env, jclass class, jlong request)
{
	location_service_free(_PTR(request));
}
