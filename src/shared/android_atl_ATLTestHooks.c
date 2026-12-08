#include <stdio.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"
#include "src/api-impl-jni/util.h"
#include "src/shared/app.h"
#include "src/shared/nav.h"
#include "src/shared/permissions_reset.h"
#include "src/shared/bitmap.h"
#include "src/shared/device_hooks.h"
#include "src/shared/sensor_service.h"
#include "src/shared/upcall.h"
#ifdef ATL_LIBANDROID
#include "src/libandroid/bitmap.h"
#endif

static struct gfx_bitmap *bitmap_of(JNIEnv *env, jobject bitmap)
{
	return _PTR(_GET_LONG_FIELD(bitmap, "native_bitmap"));
}

static int row_bytes(const struct gfx_bitmap *bitmap)
{
	return bitmap->width * bitmap_bytes_per_pixel(bitmap->config);
}

// a lock stays held until unlockPixels
JNIEXPORT jbyteArray JNICALL Java_android_atl_ATLTestHooks_lockPixels(JNIEnv *env, jclass class, jobject bitmap_object)
{
	void *pixels;
#ifdef ATL_LIBANDROID
	if (AndroidBitmap_lockPixels(env, bitmap_object, &pixels))
		return NULL;
	struct gfx_bitmap *bitmap = bitmap_of(env, bitmap_object);
#else
	struct gfx_bitmap *bitmap = bitmap_of(env, bitmap_object);
	if (!bitmap)
		return NULL;
	pixels = malloc((size_t)row_bytes(bitmap) * bitmap->height ?: 1);
	bitmap_pack(bitmap, pixels, row_bytes(bitmap));
#endif
	size_t size = (size_t)row_bytes(bitmap) * bitmap->height;
	jbyteArray array = (*env)->NewByteArray(env, size);
	(*env)->SetByteArrayRegion(env, array, 0, size, pixels);
#ifndef ATL_LIBANDROID
	free(pixels);
#endif
	return array;
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_unlockPixels(JNIEnv *env, jclass class, jobject bitmap_object, jbyteArray pixels)
{
#ifdef ATL_LIBANDROID
	uint8_t *buffer = _PTR(_GET_LONG_FIELD(bitmap_object, "bytes"));
	if (buffer) // sized by the lock, not the bitmap, which may be recycled since
		(*env)->GetByteArrayRegion(env, pixels, 0, (*env)->GetArrayLength(env, pixels), (jbyte *)buffer);
	AndroidBitmap_unlockPixels(env, bitmap_object);
#else
	struct gfx_bitmap *bitmap = bitmap_of(env, bitmap_object);
	jbyte *bytes = (*env)->GetByteArrayElements(env, pixels, NULL);
	bitmap_unpack(bitmap, (const uint8_t *)bytes, row_bytes(bitmap));
	(*env)->ReleaseByteArrayElements(env, pixels, bytes, JNI_ABORT);
#endif
}

JNIEXPORT jlong JNICALL Java_android_atl_ATLTestHooks_nativeNewViewCanvas(JNIEnv *env, jclass class)
{
	return _INTPTR(gfx_canvas_new());
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLTestHooks_nativeDrawViewCanvas(JNIEnv *env, jclass class, jlong canvas, jobject target, jfloat scale)
{
	return gfx_test_render_view(_PTR(canvas), bitmap_of(env, target), scale);
}

JNIEXPORT jbooleanArray JNICALL Java_android_atl_ATLTestHooks_frame(JNIEnv *env, jclass class, jobject context)
{
	struct atl_app *app = atl_app_of(env, context);
	if (!app || !app->frame_sent)
		return NULL;
	jboolean flags[] = {app->frame.fullscreen, app->frame.cover_top, app->frame.hide_navigation, app->frame.immersive};
	jbooleanArray array = (*env)->NewBooleanArray(env, 4);
	(*env)->SetBooleanArrayRegion(env, array, 0, 4, flags);
	return array;
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setNight(JNIEnv *env, jclass class, jobject context, jint night)
{
	atl_nav_set_night(atl_app_of(env, context), night);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_taskToFront(JNIEnv *env, jclass class, jobject context)
{
	atl_nav_front(atl_app_of(env, context));
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_frameBackground(JNIEnv *env, jclass class, jobject context)
{
	struct atl_app *app = atl_app_of(env, context);
	return app && app->frame_sent ? (jint)app->frame.background : 0;
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_addSensor(JNIEnv *env, jclass class, jint type, jstring name, jstring vendor,
                                                               jint version, jfloat max_range, jfloat resolution, jfloat power_ma,
                                                               jint min_delay_us, jint max_delay_us)
{
	char *name_utf8 = jstring_to_utf8(env, name), *vendor_utf8 = jstring_to_utf8(env, vendor);
	struct device_sensor sensor = {
		.type = type,
		.name = name_utf8,
		.vendor = vendor_utf8,
		.version = version,
		.max_range = max_range,
		.resolution = resolution,
		.power_ma = power_ma,
		.min_delay_us = min_delay_us,
		.max_delay_us = max_delay_us,
	};
	int index = atl_test_device_add_sensor(&sensor);
	free(name_utf8);
	free(vendor_utf8);
	return index;
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_sensorEvent(JNIEnv *env, jclass class, jint index, jlong timestamp_ns, jint accuracy, jfloatArray values)
{
	float copy[SENSOR_SERVICE_VALUES];
	int n = (*env)->GetArrayLength(env, values);
	if (n > SENSOR_SERVICE_VALUES)
		n = SENSOR_SERVICE_VALUES;
	(*env)->GetFloatArrayRegion(env, values, 0, n, copy);
	atl_upcall_sensor_event(index, timestamp_ns, accuracy, copy, n);
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_sensorQueues(JNIEnv *env, jclass class, jint index)
{
	return sensor_service_queues(index);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setNetwork(JNIEnv *env, jclass class, jboolean connected, jboolean validated,
                                                                jboolean metered, jboolean restricted, jint transports,
                                                                jstring interface, jint id)
{
	struct device_network network = {
		.connected = connected,
		.validated = validated,
		.metered = metered,
		.restricted = restricted,
		.transports = transports,
		.id = id,
	};
	char *interface_utf8 = jstring_to_utf8(env, interface);
	if (interface_utf8)
		snprintf(network.interface, sizeof(network.interface), "%s", interface_utf8);
	free(interface_utf8);
	atl_test_device_set_network(&network);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_clearNetwork(JNIEnv *env, jclass class)
{
	atl_test_device_set_network(NULL);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_networkChanged(JNIEnv *env, jclass class)
{
	atl_upcall_network_changed();
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setVibrator(JNIEnv *env, jclass class, jboolean amplitude_control, jint perform_ms)
{
	atl_test_device_set_vibrator(&(struct atl_test_vibrator){.amplitude_control = amplitude_control, .perform_ms = perform_ms});
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_clearVibrator(JNIEnv *env, jclass class)
{
	atl_test_device_set_vibrator(NULL);
}

JNIEXPORT jstring JNICALL Java_android_atl_ATLTestHooks_vibratorLog(JNIEnv *env, jclass class)
{
	char *log = malloc(ATL_TEST_VIBRATOR_LOG + sizeof("overflow\n"));
	if (!log)
		abort();
	atl_test_device_take_vibrator_log(log, ATL_TEST_VIBRATOR_LOG + sizeof("overflow\n"));
	jstring string = _JSTRING(log);
	free(log);
	return string;
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setAccess(JNIEnv *env, jclass class, jint kind, jint access)
{
	atl_test_device_set_access(kind, access);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_clearAccess(JNIEnv *env, jclass class, jint kind)
{
	atl_test_device_clear_access(kind);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setForeground(JNIEnv *env, jclass class, jboolean foreground)
{
	atl_test_device_set_foreground(foreground);
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_accessRequests(JNIEnv *env, jclass class, jint kind)
{
	return atl_test_device_take_access_requests(kind);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_requireHooks(JNIEnv *env, jclass class)
{
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_writePermissionsReset(JNIEnv *env, jclass class)
{
	if (atl_permissions_reset(get_prefix_dir()))
		perror("permissions reset");
}
