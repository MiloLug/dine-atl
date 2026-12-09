/*
 * Portions Copyright (C) 2010 The Android Open Source Project, from frameworks/native
 * libs/sensor/Sensor.cpp at android-security-10.0.0_r75, Apache License 2.0; see doc/AOSP.md.
 */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_hardware_SystemSensorManager.h"
#include "src/api-impl-jni/generated_headers/android_hardware_SystemSensorManager_BaseEventQueue.h"
#include "src/api-impl-jni/util.h"

#include "device_delivery.h"
#include "device_hooks.h"
#include "sensor_service.h"

#define TAKE android_hardware_SystemSensorManager_BaseEventQueue_TAKE
_Static_assert(android_hardware_SystemSensorManager_BaseEventQueue_VALUES == SENSOR_SERVICE_VALUES, "BaseEventQueue.VALUES is the service's");

// sensors_base.h's flags: the reporting modes in Sensor.mFlags
#define CONTINUOUS 0
#define ON_CHANGE  2
#define ONE_SHOT   4
#define SPECIAL    6

/* Copyright (C) 2010 The Android Open Source Project: Sensor's constructor's reporting mode per
 * type; no wake-up flags, as a HAL that sets none. */
static int flags_of(const struct device_sensor *sensor)
{
	switch (sensor->type) {
		case 5:  // TYPE_LIGHT
		case 8:  // TYPE_PROXIMITY
		case 7:  // TYPE_TEMPERATURE
		case 12: // TYPE_RELATIVE_HUMIDITY
		case 13: // TYPE_AMBIENT_TEMPERATURE
		case 19: // TYPE_STEP_COUNTER
		case 21: // TYPE_HEART_RATE
		case 34: // TYPE_LOW_LATENCY_OFFBODY_DETECT
			return ON_CHANGE;
		case 17: // TYPE_SIGNIFICANT_MOTION
		case 23: // TYPE_WAKE_GESTURE
		case 24: // TYPE_GLANCE_GESTURE
		case 25: // TYPE_PICK_UP_GESTURE
		case 29: // TYPE_STATIONARY_DETECT
		case 30: // TYPE_MOTION_DETECT
			return ONE_SHOT;
		case 18: // TYPE_STEP_DETECTOR
		case 22: // TYPE_TILT_DETECTOR
		case 26: // TYPE_WRIST_TILT_GESTURE
		case 31: // TYPE_HEART_BEAT
		case 32: // TYPE_DYNAMIC_SENSOR_META
			return SPECIAL;
		case 1:  // TYPE_ACCELEROMETER
		case 2:  // TYPE_MAGNETIC_FIELD
		case 3:  // TYPE_ORIENTATION
		case 4:  // TYPE_GYROSCOPE
		case 6:  // TYPE_PRESSURE
		case 9:  // TYPE_GRAVITY
		case 10: // TYPE_LINEAR_ACCELERATION
		case 11: // TYPE_ROTATION_VECTOR
		case 14: // TYPE_MAGNETIC_FIELD_UNCALIBRATED
		case 15: // TYPE_GAME_ROTATION_VECTOR
		case 16: // TYPE_GYROSCOPE_UNCALIBRATED
		case 20: // TYPE_GEOMAGNETIC_ROTATION_VECTOR
		case 28: // TYPE_POSE_6DOF
		case 35: // TYPE_ACCELEROMETER_UNCALIBRATED
			return CONTINUOUS;
		default: // an OEM sensor of an older HAL: by its minimum delay
			if (sensor->min_delay_us > 0)
				return CONTINUOUS;
			return sensor->min_delay_us == 0 ? ON_CHANGE : ONE_SHOT;
	}
}

/* Copyright (C) 2010 The Android Open Source Project: Sensor's constructor's required permission
 * of the step sensors; TYPE_HEART_RATE's BODY_SENSORS is left out */
static const char *permission_of(const struct device_sensor *sensor)
{
	switch (sensor->type) {
		case 18: // TYPE_STEP_DETECTOR
		case 19: // TYPE_STEP_COUNTER
			return "android.permission.ACTIVITY_RECOGNITION";
		default:
			return "";
	}
}

JNIEXPORT jboolean JNICALL Java_android_hardware_SystemSensorManager_nativeGetSensorAtIndex(JNIEnv *env, jclass class, jobject java_sensor, jint index)
{
	const struct device_sensor *sensors;
	if (index < 0 || index >= atl_device_sensors_list(&sensors))
		return false;
	const struct device_sensor *sensor = &sensors[index];
	jstring name = _JSTRING(sensor->name ?: "");
	jstring vendor = _JSTRING(sensor->vendor ?: "");
	jstring none = _JSTRING("");
	jstring permission = _JSTRING(permission_of(sensor));
	_SET_OBJ_FIELD(java_sensor, "mName", "Ljava/lang/String;", name);
	_SET_OBJ_FIELD(java_sensor, "mVendor", "Ljava/lang/String;", vendor);
	_SET_INT_FIELD(java_sensor, "mVersion", sensor->version);
	_SET_INT_FIELD(java_sensor, "mHandle", index);
	_SET_FLOAT_FIELD(java_sensor, "mMaxRange", sensor->max_range);
	_SET_FLOAT_FIELD(java_sensor, "mResolution", sensor->resolution);
	_SET_FLOAT_FIELD(java_sensor, "mPower", sensor->power_ma);
	_SET_INT_FIELD(java_sensor, "mMinDelay", sensor->min_delay_us);
	_SET_INT_FIELD(java_sensor, "mMaxDelay", sensor->max_delay_us);
	_SET_INT_FIELD(java_sensor, "mFlags", flags_of(sensor));
	_SET_OBJ_FIELD(java_sensor, "mRequiredPermission", "Ljava/lang/String;", permission);
	if (!(*env)->CallBooleanMethod(env, java_sensor, _METHOD_OF(java_sensor, "setType", "(I)Z"), sensor->type))
		_SET_OBJ_FIELD(java_sensor, "mStringType", "Ljava/lang/String;", none);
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
	(*env)->CallVoidMethod(env, queue, _METHOD_OF(queue, "post", "()V"));
	(*env)->DeleteLocalRef(env, queue);
}

static void free_java_queue(JNIEnv *env, struct atl_device_delivery_job *job)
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
	atl_device_delivery_init(env, &java_queue->job, post);
	java_queue->queue = _WEAK_REF(queue);
	struct atl_app *app = _PTR(_GET_LONG_FIELD(record, "native_app"));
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
