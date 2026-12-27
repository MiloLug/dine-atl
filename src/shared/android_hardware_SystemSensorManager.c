/* Portions Copyright (C) 2008 The Android Open Source Project, from
 * core/jni/android_hardware_SensorManager.cpp at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md. */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_hardware_SystemSensorManager.h"
#include "src/api-impl-jni/generated_headers/android_hardware_SystemSensorManager_BaseEventQueue.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "device_delivery.h"
#include "device_hooks.h"
#include "sensor_service.h"

#define TAKE android_hardware_SystemSensorManager_BaseEventQueue_TAKE
_Static_assert(android_hardware_SystemSensorManager_BaseEventQueue_VALUES == SENSOR_SERVICE_VALUES, "BaseEventQueue.VALUES is the service's");

/* Copyright (C) 2008 The Android Open Source Project: SensorManager.cpp's translateNativeSensorToJavaSensor */
JNIEXPORT jboolean JNICALL Java_android_hardware_SystemSensorManager_nativeGetSensorAtIndex(JNIEnv *env, jclass class, jobject java_sensor, jint index)
{
	const struct device_sensor *sensors;
	if (index < 0 || index >= atl_device_sensors_list(&sensors))
		return false;
	const struct device_sensor *sensor = &sensors[index];
	jstring name = _JSTRING(sensor->name ?: "");
	jstring vendor = name ? _JSTRING(sensor->vendor ?: "") : NULL;
	jstring none = vendor ? _JSTRING("") : NULL;
	jstring permission = none ? _JSTRING(sensor_service_permission(sensor)) : NULL;
	if ((*env)->ExceptionCheck(env))
		return false;
	jc_set_Sensor_mName(env, java_sensor, name);
	jc_set_Sensor_mVendor(env, java_sensor, vendor);
	jc_set_Sensor_mVersion(env, java_sensor, sensor->version);
	jc_set_Sensor_mHandle(env, java_sensor, index);
	jc_set_Sensor_mMaxRange(env, java_sensor, sensor->max_range);
	jc_set_Sensor_mResolution(env, java_sensor, sensor->resolution);
	jc_set_Sensor_mPower(env, java_sensor, sensor->power_ma);
	jc_set_Sensor_mMinDelay(env, java_sensor, sensor->min_delay_us);
	jc_set_Sensor_mMaxDelay(env, java_sensor, sensor->max_delay_us);
	jc_set_Sensor_mFlags(env, java_sensor, sensor_service_reporting_mode(sensor) << 1); // sensors_base.h's REPORTING_MODE_SHIFT
	jc_set_Sensor_mRequiredPermission(env, java_sensor, permission);
	if (!jc_Sensor_setType(env, java_sensor, sensor->type) && !(*env)->ExceptionCheck(env))
		jc_set_Sensor_mStringType(env, java_sensor, none);
	(*env)->DeleteLocalRef(env, name);
	(*env)->DeleteLocalRef(env, vendor);
	(*env)->DeleteLocalRef(env, none);
	(*env)->DeleteLocalRef(env, permission);
	return true;
}

/* A Java BaseEventQueue's: its sensor_queue signals the delivery thread, which posts the queue's
 * drain to its Handler. */
struct java_queue {
	struct atl_device_delivery_job job;
	jweak queue;
};

static void post(JNIEnv *env, struct atl_device_delivery_job *job)
{
	struct java_queue *java_queue = (struct java_queue *)job;
	jobject queue = (*env)->NewLocalRef(env, java_queue->queue);
	if (!queue) // collected: its finalizer frees the native queue
		return;
	jc_SystemSensorManager_BaseEventQueue_post(env, queue);
	(*env)->DeleteLocalRef(env, queue);
}

static void free_java_queue(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app)
{
	struct java_queue *java_queue = (struct java_queue *)job;
	_WEAK_UNREF(java_queue->queue);
	free(java_queue);
}

static void signal_queue(void *owner)
{
	atl_device_delivery_signal(&((struct java_queue *)owner)->job);
}

static void release_queue(void *owner)
{
	atl_device_delivery_free(&((struct java_queue *)owner)->job, free_java_queue);
}

JNIEXPORT jlong JNICALL Java_android_hardware_SystemSensorManager_00024BaseEventQueue_nativeInitBaseEventQueue(JNIEnv *env, jclass class, jobject record, jobject queue)
{
	struct java_queue *java_queue = calloc(1, sizeof(*java_queue));
	if (!java_queue)
		abort();
	struct atl_app *app = _PTR(jc_get_ATLLoadedApp_native_app(env, record));
	atl_device_delivery_init(&java_queue->job, app, post);
	java_queue->queue = _WEAK_REF(queue);
	return _INTPTR(sensor_service_queue_new(app, signal_queue, release_queue, java_queue));
}

JNIEXPORT jint JNICALL Java_android_hardware_SystemSensorManager_00024BaseEventQueue_nativeEnableSensor(JNIEnv *env, jclass class, jlong queue, jint handle, jint rate_us, jint max_batch_report_latency_us, jboolean withheld)
{
	return sensor_service_enable(_PTR(queue), handle, rate_us, withheld);
}

JNIEXPORT jint JNICALL Java_android_hardware_SystemSensorManager_00024BaseEventQueue_nativeWithholdSensor(JNIEnv *env, jclass class, jlong queue, jint handle, jboolean withheld)
{
	return sensor_service_withhold(_PTR(queue), handle, withheld);
}

JNIEXPORT jint JNICALL Java_android_hardware_SystemSensorManager_00024BaseEventQueue_nativeDisableSensor(JNIEnv *env, jclass class, jlong queue, jint handle)
{
	return sensor_service_disable(_PTR(queue), handle);
}

JNIEXPORT void JNICALL Java_android_hardware_SystemSensorManager_00024BaseEventQueue_nativeDestroySensorEventQueue(JNIEnv *env, jclass class, jlong queue)
{
	sensor_service_queue_free(_PTR(queue));
}

JNIEXPORT jint JNICALL Java_android_hardware_SystemSensorManager_00024BaseEventQueue_nativeFlushSensor(JNIEnv *env, jclass class, jlong queue)
{
	return sensor_service_flush(_PTR(queue));
}

JNIEXPORT jint JNICALL Java_android_hardware_SystemSensorManager_00024BaseEventQueue_nativeTake(JNIEnv *env, jclass class, jlong queue, jintArray handles, jlongArray timestamps,
                                                                                                jintArray accuracies, jfloatArray values, jbooleanArray flushes)
{
	struct sensor_queue_event events[TAKE];
	int n = sensor_service_take(_PTR(queue), events, TAKE);
	for (int i = 0; i < n; i++) {
		jint handle = events[i].index, accuracy = events[i].accuracy;
		jlong timestamp = events[i].timestamp_ns;
		jboolean flush = events[i].flush_complete;
		(*env)->SetIntArrayRegion(env, handles, i, 1, &handle);
		(*env)->SetLongArrayRegion(env, timestamps, i, 1, &timestamp);
		(*env)->SetIntArrayRegion(env, accuracies, i, 1, &accuracy);
		(*env)->SetFloatArrayRegion(env, values, i * SENSOR_SERVICE_VALUES, SENSOR_SERVICE_VALUES, events[i].values);
		(*env)->SetBooleanArrayRegion(env, flushes, i, 1, &flush);
	}
	return n;
}

JNIEXPORT void JNICALL Java_android_hardware_SystemSensorManager_00024BaseEventQueue_nativePostFailed(JNIEnv *env, jclass class, jlong queue)
{
	sensor_service_post_failed(_PTR(queue));
}
