/* SPDX-License-Identifier: MIT */
#include <limits.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"
#include "src/api-impl-jni/util.h"
#include "test_ends.h"
#include "jni_calls.h"
#include "src/shared/app.h"
#include "src/shared/app_end.h"
#include "src/shared/nav.h"
#include "src/shared/permissions_reset.h"
#include "src/shared/bitmap.h"
#include "src/shared/device_delivery.h"
#include "src/shared/device_hooks.h"
#include "src/shared/failure_exception.h"
#include "src/shared/media_hooks.h"
#include "src/shared/speech_service.h"
#include "src/shared/sensor_service.h"
#include "src/shared/upcall.h"
#ifdef ATL_LIBANDROID
#include <android/asset_manager_jni.h>
#include <android/configuration.h>
#include <android/sensor.h>

#include "src/libandroid/bitmap.h"
#endif

static struct gfx_bitmap *bitmap_of(JNIEnv *env, jobject bitmap)
{
	return _PTR(jc_get_Bitmap_native_bitmap(env, bitmap));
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
	if (array)
		(*env)->SetByteArrayRegion(env, array, 0, size, pixels);
#ifndef ATL_LIBANDROID
	free(pixels);
#endif
	return array;
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_unlockPixels(JNIEnv *env, jclass class, jobject bitmap_object, jbyteArray pixels)
{
#ifdef ATL_LIBANDROID
	uint8_t *buffer = _PTR(jc_get_Bitmap_bytes(env, bitmap_object));
	if (buffer) // sized by the lock, not the bitmap, which may be recycled since
		(*env)->GetByteArrayRegion(env, pixels, 0, (*env)->GetArrayLength(env, pixels), (jbyte *)buffer);
	AndroidBitmap_unlockPixels(env, bitmap_object);
#else
	struct gfx_bitmap *bitmap = bitmap_of(env, bitmap_object);
	jbyte *bytes = (*env)->GetByteArrayElements(env, pixels, NULL);
	if (!bytes)
		return;
	bitmap_unpack(bitmap, (const uint8_t *)bytes, row_bytes(bitmap));
	(*env)->ReleaseByteArrayElements(env, pixels, bytes, JNI_ABORT);
#endif
}

static __thread JNIEnv real_functions; // this thread's; NULL: no failGet yet
static __thread int gets_to_failure;

static bool get_fails(JNIEnv *env)
{
	if (!gets_to_failure || --gets_to_failure)
		return false;
	(*env)->ThrowNew(env, jc_class(env, JC_CLASS_OutOfMemoryError), "failGet");
	return true;
}

#define FAILING(type, name, object) \
	static type name(JNIEnv *env, object from, jboolean *copy) \
	{ \
		return get_fails(env) ? NULL : real_functions->name(env, from, copy); \
	}
FAILING(const jchar *, GetStringChars, jstring)
FAILING(const char *, GetStringUTFChars, jstring)
FAILING(const jchar *, GetStringCritical, jstring)
FAILING(jboolean *, GetBooleanArrayElements, jbooleanArray)
FAILING(jbyte *, GetByteArrayElements, jbyteArray)
FAILING(jchar *, GetCharArrayElements, jcharArray)
FAILING(jshort *, GetShortArrayElements, jshortArray)
FAILING(jint *, GetIntArrayElements, jintArray)
FAILING(jlong *, GetLongArrayElements, jlongArray)
FAILING(jfloat *, GetFloatArrayElements, jfloatArray)
FAILING(jdouble *, GetDoubleArrayElements, jdoubleArray)
FAILING(void *, GetPrimitiveArrayCritical, jarray)

JNIEXPORT jboolean JNICALL Java_android_atl_ATLTestHooks_failGet(JNIEnv *env, jclass class, jint n)
{
	static __thread __typeof_unqual__(**env) functions; // each jni.h names the struct otherwise
	bool failed = real_functions && !gets_to_failure;
	if (!real_functions && n) {
		real_functions = *env;
		functions = **env;
		functions.GetStringChars = GetStringChars;
		functions.GetStringUTFChars = GetStringUTFChars;
		functions.GetStringCritical = GetStringCritical;
		functions.GetBooleanArrayElements = GetBooleanArrayElements;
		functions.GetByteArrayElements = GetByteArrayElements;
		functions.GetCharArrayElements = GetCharArrayElements;
		functions.GetShortArrayElements = GetShortArrayElements;
		functions.GetIntArrayElements = GetIntArrayElements;
		functions.GetLongArrayElements = GetLongArrayElements;
		functions.GetFloatArrayElements = GetFloatArrayElements;
		functions.GetDoubleArrayElements = GetDoubleArrayElements;
		functions.GetPrimitiveArrayCritical = GetPrimitiveArrayCritical;
		*env = &functions;
	} else if (real_functions && !n) {
		*env = real_functions;
		real_functions = NULL;
	}
	gets_to_failure = n;
	return failed;
}

#ifdef ATL_LIBANDROID
JNIEXPORT jstring JNICALL Java_android_atl_ATLTestHooks_ndkConfiguration(JNIEnv *env, jclass class, jobject assets)
{
	AConfiguration *config = AConfiguration_new();
	AConfiguration_fromAssetManager(config, AAssetManager_fromJava(env, assets));
	char language[2], country[2], text[512];
	AConfiguration_getLanguage(config, language);
	AConfiguration_getCountry(config, country);
	snprintf(text, sizeof(text), "mcc=%d mnc=%d language=%.2s country=%.2s orientation=%d touchscreen=%d density=%d keyboard=%d"
	                             " navigation=%d keysHidden=%d sdkVersion=%d screenSize=%d screenLong=%d layoutDirection=%d"
	                             " uiModeType=%d uiModeNight=%d screenWidthDp=%d screenHeightDp=%d smallestScreenWidthDp=%d",
	         AConfiguration_getMcc(config), AConfiguration_getMnc(config), language, country, AConfiguration_getOrientation(config),
	         AConfiguration_getTouchscreen(config), AConfiguration_getDensity(config), AConfiguration_getKeyboard(config),
	         AConfiguration_getNavigation(config), AConfiguration_getKeysHidden(config), AConfiguration_getSdkVersion(config),
	         AConfiguration_getScreenSize(config), AConfiguration_getScreenLong(config), AConfiguration_getLayoutDirection(config),
	         AConfiguration_getUiModeType(config), AConfiguration_getUiModeNight(config), AConfiguration_getScreenWidthDp(config),
	         AConfiguration_getScreenHeightDp(config), AConfiguration_getSmallestScreenWidthDp(config));
	AConfiguration_delete(config);
	return _JSTRING(text);
}

JNIEXPORT jobjectArray JNICALL Java_android_atl_ATLTestHooks_ndkSensorEvents(JNIEnv *env, jclass class, jint index, jint period_us, jint count, jint timeout_ms)
{
	ASensorManager *manager = ASensorManager_getInstanceForPackage(NULL);
	ASensorList sensors;
	ASensorRef sensor = NULL;
	int n_sensors = ASensorManager_getSensorList(manager, &sensors);
	for (int i = 0; i < n_sensors; i++) {
		if (ASensor_getHandle(sensors[i]) == index)
			sensor = sensors[i];
	}
	if (!sensor)
		return NULL;

	const int ident = 1;
	ASensorEventQueue *queue = ASensorManager_createEventQueue(manager, ALooper_prepare(ALOOPER_PREPARE_ALLOW_NON_CALLBACKS), ident, NULL, NULL);
	ASensorEventQueue_registerSensor(queue, sensor, period_us, 0);
	jobjectArray lines = (*env)->NewObjectArray(env, count, jc_class(env, JC_CLASS_String), NULL);
	for (int n = 0; lines && n < count && ALooper_pollOnce(timeout_ms, NULL, NULL, NULL) == ident;) {
		ASensorEvent events[8];
		int wanted = count - n < 8 ? count - n : 8;
		int got = ASensorEventQueue_getEvents(queue, events, wanted);
		for (int i = 0; i < got; i++) {
			char text[128];
			snprintf(text, sizeof(text), "%lld %d %d %g %g %g", (long long)events[i].timestamp, events[i].type,
			         events[i].acceleration.status, events[i].data[0], events[i].data[1], events[i].data[2]);
			jstring line = _JSTRING(text);
			if (!line)
				goto done;
			(*env)->SetObjectArrayElement(env, lines, n++, line);
			(*env)->DeleteLocalRef(env, line);
		}
	}
done:
	ASensorEventQueue_disableSensor(queue, sensor);
	ASensorManager_destroyEventQueue(manager, queue);
	return lines;
}
#endif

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
	if (array)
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

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_frameText(JNIEnv *env, jclass class, jobject context)
{
	struct atl_app *app = atl_app_of(env, context);
	return app && app->frame_sent ? (jint)app->frame.text : 0;
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_addSensor(JNIEnv *env, jclass class, jint type, jstring name, jstring vendor,
                                                               jint version, jfloat max_range, jfloat resolution, jfloat power_ma,
                                                               jint min_delay_us, jint max_delay_us)
{
	char *name_utf8 = jstring_to_utf8(env, name), *vendor_utf8 = jstring_to_utf8(env, vendor);
	if ((*env)->ExceptionCheck(env)) {
		free(name_utf8);
		free(vendor_utf8);
		return -1;
	}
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

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_addLocationProvider(JNIEnv *env, jclass class, jstring name, jint accuracy, jint power, jint flags)
{
	char *name_utf8 = jstring_to_utf8(env, name);
	if (!name_utf8 && (*env)->ExceptionCheck(env))
		return -1;
	struct device_location_provider provider = {
		.name = name_utf8,
		.accuracy = accuracy,
		.power = power,
		.requires_network = flags & android_atl_ATLTestHooks_PROVIDER_REQUIRES_NETWORK,
		.requires_satellite = flags & android_atl_ATLTestHooks_PROVIDER_REQUIRES_SATELLITE,
		.requires_cell = flags & android_atl_ATLTestHooks_PROVIDER_REQUIRES_CELL,
		.has_monetary_cost = flags & android_atl_ATLTestHooks_PROVIDER_HAS_MONETARY_COST,
		.supports_altitude = flags & android_atl_ATLTestHooks_PROVIDER_SUPPORTS_ALTITUDE,
		.supports_speed = flags & android_atl_ATLTestHooks_PROVIDER_SUPPORTS_SPEED,
		.supports_bearing = flags & android_atl_ATLTestHooks_PROVIDER_SUPPORTS_BEARING,
	};
	int index = atl_test_device_add_location_provider(&provider);
	free(name_utf8);
	return index;
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_locationFix(JNIEnv *env, jclass class, jint index, jdouble latitude, jdouble longitude,
                                                                 jdouble altitude, jfloat speed, jfloat bearing, jfloat accuracy,
                                                                 jfloat vertical_accuracy, jfloat speed_accuracy, jfloat bearing_accuracy,
                                                                 jint has, jlong time_ms, jlong elapsed_ns)
{
	return atl_test_device_location_fix(index, &(struct device_location_fix){
	                                                .latitude = latitude,
	                                                .longitude = longitude,
	                                                .altitude = altitude,
	                                                .speed = speed,
	                                                .bearing = bearing,
	                                                .accuracy = accuracy,
	                                                .vertical_accuracy = vertical_accuracy,
	                                                .speed_accuracy = speed_accuracy,
	                                                .bearing_accuracy = bearing_accuracy,
	                                                .has = has,
	                                                .time_ms = time_ms,
	                                                .elapsed_ns = elapsed_ns,
	                                            });
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setLocationEnabled(JNIEnv *env, jclass class, jint enabled)
{
	atl_test_device_set_location_enabled(enabled);
}

JNIEXPORT jstring JNICALL Java_android_atl_ATLTestHooks_locationLog(JNIEnv *env, jclass class)
{
	char log[2048];
	atl_test_device_take_location_log(log, sizeof(log));
	return _JSTRING(log);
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
	if (!interface_utf8 && (*env)->ExceptionCheck(env))
		return;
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

struct test_job {
	struct atl_device_delivery_job job;
	jobject runnable;
	int left;
};

static void free_test_job(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app)
{
	struct test_job *test = (struct test_job *)job;
	_UNREF(test->runnable);
	free(test);
}

static void run_test_job(JNIEnv *env, struct atl_device_delivery_job *job)
{
	struct test_job *test = (struct test_job *)job;
	jc_Runnable_run(env, test->runnable);
	if (--test->left)
		atl_device_delivery_signal(job);
	else
		atl_device_delivery_free(job, free_test_job);
}

static void *deliver_outside(void *data)
{
	JNIEnv *env;
	JavaVMAttachArgs args = {JNI_VERSION_1_6, "deliver", atl_no_app_group};
	if ((*jvm)->AttachCurrentThreadAsDaemon(jvm, (void *)&env, &args) != JNI_OK)
		abort();
	atl_device_delivery_init(data, NULL, run_test_job);
	atl_device_delivery_signal(data);
	(*jvm)->DetachCurrentThread(jvm);
	return NULL;
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_deliver(JNIEnv *env, jclass class, jobject runnable, jint times, jboolean of_app)
{
	struct test_job *test = calloc(1, sizeof(*test));
	pthread_t thread;
	if (!test)
		abort();
	test->runnable = _REF(runnable);
	test->left = times;
	if (of_app) {
		atl_device_delivery_init(&test->job, NULL, run_test_job);
		atl_device_delivery_signal(&test->job);
	} else if (pthread_create(&thread, NULL, deliver_outside, test) || pthread_join(thread, NULL)) {
		abort();
	}
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLTestHooks_appHasEnded(JNIEnv *env, jclass class)
{
	return atl_app_has_ended(atl_app_current());
}

#if ATL_ONE_PROCESS
JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_hangCleanUp(JNIEnv *env, jclass class)
{
	atl_test_hang_clean_up(atl_app_current());
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_holdEnd(JNIEnv *env, jclass class)
{
	atl_test_hold_end(atl_app_current());
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_holdVm(JNIEnv *env, jclass class, jint ms)
{
	usleep(ms * 1000);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_block(JNIEnv *env, jclass class)
{
	printf("atl: blocked\n"); // in native code already: a stop can't take the thread any more
	fflush(stdout);
	atl_test_block();
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_unblock(JNIEnv *env, jclass class)
{
	atl_test_unblock();
}
#endif

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_leakGlobals(JNIEnv *env, jclass class, jint n)
{
	while (n-- && (*env)->NewGlobalRef(env, class))
		;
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

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_takeMediaSinkNative(JNIEnv *env, jclass class)
{
	atl_test_media_take_sink();
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_releaseMediaSinkNative(JNIEnv *env, jclass class)
{
	atl_test_media_release_sink();
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_stepMediaClock(JNIEnv *env, jclass class, jint frames)
{
	atl_test_media_step(frames);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_feedMicrophone(JNIEnv *env, jclass class, jshortArray samples)
{
	jsize count = (*env)->GetArrayLength(env, samples);
	jshort *copy = malloc((count ? count : 1) * sizeof(*copy));
	if (!copy)
		abort();
	(*env)->GetShortArrayRegion(env, samples, 0, count, copy);
	atl_test_media_microphone(copy, count);
	free(copy);
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_openMediaStreams(JNIEnv *env, jclass class)
{
	return atl_test_media_open_streams();
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_playingMediaVoices(JNIEnv *env, jclass class)
{
	return atl_test_media_playing_voices();
}

JNIEXPORT jfloatArray JNICALL Java_android_atl_ATLTestHooks_mediaPlayerGain(JNIEnv *env, jclass class)
{
	float gain[2];
	if (!atl_test_media_player_gain(&gain[0], &gain[1]))
		return NULL;
	jfloatArray array = (*env)->NewFloatArray(env, 2);
	if (array)
		(*env)->SetFloatArrayRegion(env, array, 0, 2, gain);
	return array;
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_playingMediaPlayers(JNIEnv *env, jclass class)
{
	return atl_test_media_playing_players();
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setMediaSinkLatency(JNIEnv *env, jclass class, jint frames)
{
	atl_test_media_latency(frames);
}

JNIEXPORT jlong JNICALL Java_android_atl_ATLTestHooks_renderedFrames(JNIEnv *env, jclass class)
{
	return (jlong)atl_test_media_rendered_frames();
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLTestHooks_endSpeech(JNIEnv *env, jclass class, jboolean ok)
{
	return atl_test_media_speech_end(*atl_app_speech(atl_app_current()), ok);
}

JNIEXPORT jstring JNICALL Java_android_atl_ATLTestHooks_lastSpeech(JNIEnv *env, jclass class)
{
	char *last = atl_test_media_speech_last(*atl_app_speech(atl_app_current()));
	jstring string = last ? utf8_to_jstring(env, last) : NULL;
	free(last);
	return string;
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_setMediaDevicePass(JNIEnv *env, jclass class, jint frames)
{
	return atl_test_media_device_pass(frames);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_requireHooks(JNIEnv *env, jclass class)
{
}

/* Temporary (:=general-todo::DINE-18=:) */
JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_writePermissionsReset(JNIEnv *env, jclass class)
{
	if (atl_permissions_reset(get_prefix_dir()))
		perror("permissions reset");
}

JNIEXPORT jobjectArray JNICALL Java_android_atl_ATLTestHooks_describeFailure(JNIEnv *env, jclass class, jthrowable exception)
{
	struct atl_failed_exception failed = atl_failure_describe(env, exception);
	const char *utf8[] = {atl_failure_id(failed.code), failed.summary, failed.details};
	jobjectArray texts = (*env)->NewObjectArray(env, 3, jc_class(env, JC_CLASS_String), NULL);
	for (int i = 0; texts && i < 3 && !(*env)->ExceptionCheck(env); i++) {
		jstring text = utf8_to_jstring(env, utf8[i]);
		if (text)
			(*env)->SetObjectArrayElement(env, texts, i, text);
	}
	atl_failed_exception_free(&failed);
	return texts;
}

static char last_failure_report[PATH_MAX];

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_reportFailure(JNIEnv *env, jclass class, jthrowable exception)
{
	struct atl_app *app = atl_app_current();
	struct atl_failed_exception failed = atl_failure_describe(env, exception);
	struct atl_failure failure = {
		.code = failed.code, .app = app->label, .package = app->package, .version = app->version, .thread = "main",
		.summary = failed.summary, .details = failed.details,
	};
	if (!atl_failure_report(&failure, last_failure_report, sizeof(last_failure_report)))
		*last_failure_report = '\0';
	atl_failed_exception_free(&failed);
}

JNIEXPORT jstring JNICALL Java_android_atl_ATLTestHooks_lastFailureReport(JNIEnv *env, jclass class)
{
	return *last_failure_report ? utf8_to_jstring(env, last_failure_report) : NULL;
}
